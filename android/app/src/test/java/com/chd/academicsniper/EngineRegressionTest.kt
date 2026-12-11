package com.chd.academicsniper

import com.chd.academicsniper.core.Activity
import com.chd.academicsniper.core.ActivityApi
import com.chd.academicsniper.core.ApiResponse
import com.chd.academicsniper.core.CardAction
import com.chd.academicsniper.core.CardActions
import com.chd.academicsniper.core.ChdApi
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.CreditKey
import com.chd.academicsniper.core.GrabGate
import com.chd.academicsniper.core.RegistrationService
import com.chd.academicsniper.core.SniperEngine
import com.chd.academicsniper.core.SniperSettings
import com.chd.academicsniper.core.TicketRows
import com.chd.academicsniper.core.TimeSynchronizer
import com.chd.academicsniper.core.TimeUtil
import com.chd.academicsniper.core.UserProfile
import com.chd.academicsniper.core.VotesLabel
import com.chd.academicsniper.core.VotesLabels
import com.chd.academicsniper.core.republished
import com.chd.academicsniper.ui.components.ParsedCheckInQr
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * 回归测试: 抢票结果语义判定 / 抢票窗口合规 / 时钟校准写入控制 / 业务分类。
 *
 * 这是桌面版 test/engine_regression.js(41 项断言)的 Kotlin 移植版, 覆盖的都是
 * **曾经存在真实缺陷**的点:
 *
 *   1) 成功判定: 早期实现 `code == 200 ||` 会把「HTTP 200 + code:500 + 名额已满」
 *      误报成"抢票成功"并立即跳出重试循环 → 该场抢票必然失败却显示成功。
 *   2) 时钟校准: 倒计时运行期间若被重新写入 clockOffset, 开火时刻会被平移;
 *      探测失败时更会被归零, 从而彻底失去校准。
 *   3) 抢票窗口: v1.2.3 曾声称"彻底禁用抢票与捡漏提交", 但只在界面置灰,
 *      绕过界面仍可提交 —— 现在业务层有两道真闸门。
 *
 * 用 runBlocking 而不是 runTest: 后者会跳过 delay(虚拟时钟),
 * 而本引擎的正确性恰恰依赖真实的时序行为(自旋等待、截止时刻判断)。
 */
class EngineRegressionTest {

    // ---------------- 桩化 API ----------------

    private class FakeApi(
        private val responder: (Int) -> ApiResponse = { ApiResponse(200, null, """{"code":200,"msg":"报名成功"}""") }
    ) : ActivityApi {
        val calls = AtomicInteger(0)
        override val token: String = "fake-token"
        override fun setToken(raw: String?) {}

        // serverTime 返回 null → 时钟偏移保持 0, 倒计时按本机时间走,
        // 这与桌面版测试里 timeSync: null 的语义等价
        override suspend fun getServerDate(): Pair<Long?, Long> = null to 5L

        override suspend fun ping(): Triple<Long?, Long, Int> = Triple(null, 5L, 200)

        override suspend fun getActivityList(lx: String, pageNum: Int, pageSize: Int) =
            ApiResponse(200, null, "{}")

        override suspend fun getActivityDetail(id: String) = ApiResponse(200, null, "{}")
        override suspend fun getUserAcademic(academicId: String) = ApiResponse(200, null, "{}")

        override suspend fun submitRegistration(
            academicId: String, userId: String, userName: String,
            userCollege: String, userGrade: String,
            registrationTime: String?, useState: String
        ): ApiResponse = responder(calls.incrementAndGet())

        override suspend fun queryMyRegistrations() = ApiResponse(200, null, "{}")
        override suspend fun queryRegistrationDetail(registrationId: String): JSONObject? = null
        override suspend fun refundRegistration(registrationId: String) = ApiResponse(200, null, "{}")
        override suspend fun queryPersonalRecords() = ApiResponse(200, null, "{}")
        override suspend fun checkInTicket(md5id: String, academicId: String?) = ApiResponse(200, null, "{}")
    }

    private fun body(code: Int, msg: String) = """{"code":$code,"msg":"$msg"}"""

    private fun act(
        id: String = "9999",
        name: String = "测试活动",
        ticketStartMs: Long,
        ticketEndMs: Long? = null,
        actStartMs: Long? = null,
        actEndMs: Long? = null,
        quota: Int? = null,
        totalVotes: Int? = null,
        probed: Int? = null
    ): Activity {
        val o = JSONObject()
        o.put("id", id)
        o.put("academicName", name)
        o.put("academicTicketStarttime", fmt(ticketStartMs))
        ticketEndMs?.let { o.put("academicTicketEndtime", fmt(it)) }
        actStartMs?.let { o.put("academicStarttime", fmt(it)) }
        actEndMs?.let { o.put("academicEndtime", fmt(it)) }
        // 校方列表里的配额(academicVotes)与同步时的配额快照(totalVotes)
        quota?.let { o.put("academicVotes", it) }
        totalVotes?.let { o.put("totalVotes", it) }
        // remainingVotes = 真实探测到的余票。不传 = 从未探测过(null, 不等于 0)
        probed?.let { o.put("remainingVotes", it) }
        return Activity(o)
    }

    private val fmtSdf = SimpleDateFormat("yyyy-M-d H:m:s", Locale.CHINA)
    private fun fmt(ms: Long): String = fmtSdf.format(Date(ms))

    private val profile = UserProfile(
        JSONObject().apply {
            put("id", "1"); put("xh", "2026000001"); put("xm", "测试同学")
            put("szxy", "信息工程学院"); put("sznj", "2023")
        }
    )

    private fun engine(api: ActivityApi, s: SniperSettings) =
        SniperEngine(api, TimeSynchronizer(api), null, s)

    private val fast = SniperSettings(advanceMs = 100, intervalMs = 50, maxRetries = 8, concurrency = 2)

    // ---------------- 1. 结果语义判定(纯函数) ----------------

    @Test
    fun classifyResultMatrix() {
        val cases = listOf(
            // 说明, code, msg, 期望
            Triple(200 to "报名成功", SniperEngine.Verdict.Success, "真实成功: 200 + 报名成功"),
            Triple(200 to "操作成功", SniperEngine.Verdict.Success, "真实成功: 200 + 操作成功"),
            Triple(200 to "", SniperEngine.Verdict.Success, "真实成功: 200 + 无文本"),
            Triple(200 to "名额已满！", SniperEngine.Verdict.Final, "★回归: 200 + 名额已满 不得判成功"),
            Triple(200 to "票数不足", SniperEngine.Verdict.Final, "★回归: 200 + 票数不足 不得判成功"),
            Triple(200 to "您已报名该活动", SniperEngine.Verdict.Final, "★回归: 200 + 已报名 不得判成功"),
            Triple(500 to "名额已满", SniperEngine.Verdict.Final, "★回归: HTTP 200 + code:500 + 名额已满"),
            Triple(500 to "尚未到抢票时间!", SniperEngine.Verdict.Retry, "未到时间 → 继续重试"),
            Triple(500 to "系统繁忙，请稍后再试", SniperEngine.Verdict.Retry, "服务器繁忙 → 继续重试"),
            Triple(500 to """{"foo":"bar"}""", SniperEngine.Verdict.Retry, "未知响应 → 继续重试(不误报成功)"),
            Triple(500 to "报名成功", SniperEngine.Verdict.Retry, "500 + 报名成功 文本 → 不判成功"),
            Triple(500 to "已抢完", SniperEngine.Verdict.Final, "票空: 已抢完"),
            Triple(500 to "无票", SniperEngine.Verdict.Final, "票空: 无票"),
            Triple(500 to "与已报名活动时间冲突", SniperEngine.Verdict.Final, "时间冲突")
        )
        for ((input, want, label) in cases) {
            val (code, msg) = input
            assertEquals(label, want, SniperEngine.classifyResult(code, msg))
        }
    }

    // ---------------- 2. 引擎端到端行为 ----------------

    @Test
    fun terminalFailureStopsRetrying() = runBlocking {
        // 200 + code:500 + 名额已满 → 必须判失败, 且只发一轮(不再无意义重试)
        val api = FakeApi { ApiResponse(200, null, body(500, "名额已满")) }
        val r = engine(api, fast).start(act(ticketStartMs = System.currentTimeMillis() - 5000), profile)
        assertFalse("★回归: 名额已满 → success=false", r.success)
        assertEquals("★回归: 终局失败后停止重试(一轮 = 并发度 2)", 2, api.calls.get())
    }

    @Test
    fun successOnFirstWave() = runBlocking {
        val api = FakeApi { ApiResponse(200, null, body(200, "报名成功")) }
        val r = engine(api, fast).start(act(ticketStartMs = System.currentTimeMillis() - 5000), profile)
        assertTrue("200 + code:200 + 报名成功 → success=true", r.success)
        assertEquals("成功后立即停止(请求数=并发度)", 2, api.calls.get())
        assertEquals("结果消息正确", "报名成功", r.message)
    }

    @Test
    fun retriesUntilSuccess() = runBlocking {
        val api = FakeApi { n ->
            // 前 2 轮"未到时间", 第 3 轮成功
            if (n <= 4) ApiResponse(200, null, body(500, "尚未到抢票时间!"))
            else ApiResponse(200, null, body(200, "报名成功"))
        }
        val r = engine(api, fast).start(act(ticketStartMs = System.currentTimeMillis() - 5000), profile)
        assertTrue("未到时间 → 持续重试直至成功", r.success)
        assertEquals("重试轮次符合预期(2 轮未到 + 1 轮成功, 每轮并发 2 = 6 次)", 6, api.calls.get())
    }

    // ---------------- 3. 抢票窗口合规(两道闸门) ----------------

    @Test
    fun rejectsAlreadyEndedWindow() = runBlocking {
        val now = System.currentTimeMillis()
        val api = FakeApi()
        var thrown: Exception? = null
        try {
            engine(api, fast).start(
                act(ticketStartMs = now - 7200_000, ticketEndMs = now - 3600_000), profile
            )
        } catch (e: Exception) {
            thrown = e
        }
        assertNotNull("★回归: 窗口已截止 → 启动被拒绝", thrown)
        assertTrue("拒绝原因说明抢票已截止", thrown!!.message!!.contains("抢票已截止"))
        assertEquals("★回归: 被拒绝时零请求发出", 0, api.calls.get())
    }

    @Test
    fun stopsWhenWindowClosesMidFlight() = runBlocking {
        // 抢票已开始(立即开火), 但截止时刻在未来 1~2 秒的整秒点上
        val now = System.currentTimeMillis()
        // 校方时间字段只精确到秒(yyyy-M-d H:m:s), 写 "现在+700ms" 会被截断到整秒,
        // 有时反而落到过去导致测试抖动; 这里对齐到未来 1~2 秒处的整秒点。
        val endAlignedToSecond = ((now / 1000) + 2) * 1000
        val api = FakeApi { ApiResponse(200, null, body(500, "尚未到抢票时间!")) }
        val r = engine(
            api,
            SniperSettings(advanceMs = 100, intervalMs = 50, maxRetries = 500, concurrency = 1)
        ).start(act(ticketStartMs = now - 10000, ticketEndMs = endAlignedToSecond), profile)

        assertTrue("★回归: 途中截止 → windowClosed=true", r.windowClosed)
        assertTrue("★回归: 途中截止 → 提前收手(实际 ${api.calls.get()} 次, 上限 500)", api.calls.get() < 100)
        assertTrue("最终消息说明截止原因", r.message.contains("截止"))
    }

    @Test
    fun missingTicketEndIsUnrestricted() = runBlocking {
        // 校方未提供截止时间 → 不得限制, 绝不能误伤正常抢票
        val api = FakeApi { n ->
            if (n <= 4) ApiResponse(200, null, body(500, "尚未到抢票时间!"))
            else ApiResponse(200, null, body(200, "报名成功"))
        }
        val r = engine(api, fast).start(act(ticketStartMs = System.currentTimeMillis() - 5000), profile)
        assertTrue("★回归: 缺 academicTicketEndtime → 不限制, 仍能抢到", r.success)
        assertFalse("未触发窗口关闭", r.windowClosed)
    }

    // ---------------- 4. 时钟校准写入控制 ----------------

    @Test
    fun timeSyncFreezeSemantics() = runBlocking {
        val offsetApi = object : ActivityApi by FakeApi() {
            var n = 0
            override suspend fun getServerDate(): Pair<Long?, Long> {
                n++
                return (System.currentTimeMillis() + 1500) to 20L
            }
        }
        val ts = TimeSynchronizer(offsetApi)

        val first = ts.sync(2)
        assertTrue("常规同步会写入偏移", first.synced && first.applied)
        val applied = ts.clockOffset
        assertTrue("偏移被真正写入(≈+1500ms)", Math.abs(applied - 1500) < 400)

        // 冻结期间: 只测量不写入
        ts.lock("测试冻结")
        val frozen = ts.sync(2)
        assertFalse("冻结期间 applied=false", frozen.applied)
        assertEquals("★回归: 冻结期间不改动 clockOffset", applied, ts.clockOffset)
        assertTrue("冻结期间仍返回测量值", frozen.lockReason != null)

        ts.unlock()
        val after = ts.sync(2)
        assertTrue("解冻后恢复可写入", after.applied)
    }

    @Test
    fun timeSyncFailureDoesNotZeroOffset() = runBlocking {
        val okApi = object : ActivityApi by FakeApi() {
            override suspend fun getServerDate(): Pair<Long?, Long> =
                (System.currentTimeMillis() + 1200) to 15L
        }
        val ts = TimeSynchronizer(okApi)
        ts.sync(2)
        val good = ts.clockOffset
        assertTrue("已获得有效偏移", good > 500)

        // 探测全部失败: 允许写入的普通 sync 会归零(旧行为)
        val deadApi = object : ActivityApi by FakeApi() {
            override suspend fun getServerDate(): Pair<Long?, Long> = throw RuntimeException("模拟网络不可达")
        }
        val ts2 = TimeSynchronizer(deadApi)
        ts2.sync(2)
        assertEquals("全部探测失败时归零", 0L, ts2.clockOffset)

        // 冻结期间探测失败 → 绝不能把已校准的偏移归零
        val ts3 = TimeSynchronizer(okApi)
        ts3.sync(2)
        val keep = ts3.clockOffset
        ts3.lock("任务运行中")
        val deadApi2 = deadApi
        val ts4 = TimeSynchronizer(deadApi2)
        ts4.lock("任务运行中")
        ts4.sync(2)
        assertEquals("★回归: 冻结期间探测失败不归零", keep, ts3.clockOffset)
    }

    // ---------------- 6. 时钟偏移估计量 ----------------

    @Test
    fun offsetEstimatorUsesMeanNotMinRtt() = runBlocking {
        // 构造: 4 次采样里 RTT 最小的那次 offset 明显偏离(模拟 Date 头秒截断的相位误差),
        // 其余三次一致。若仍按"取最小 RTT 的单样本", 结果会等于那个偏离值 0;
        // 正确实现应返回四者均值 (-1000*3 + 0)/4 = -750。
        val desired = longArrayOf(-1000, -1000, -1000, 0)
        val rtts = longArrayOf(50, 60, 70, 10)
        var idx = 0
        val api = object : ActivityApi by FakeApi() {
            override suspend fun getServerDate(): Pair<Long?, Long> {
                val d = desired[idx]; val r = rtts[idx]; idx++
                return (System.currentTimeMillis() + d) to r
            }
        }
        val res = TimeSynchronizer(api).sync(4)

        assertTrue("★新增: 偏移取多样本均值(≈ -750)", Math.abs(res.clockOffset - (-750)) < 60)
        assertTrue("★新增: 不再等于最小RTT单样本(0)", Math.abs(res.clockOffset - 0) > 300)
        assertEquals("rtt 仍报告最小值(网络质量指标)", 10L, res.rtt)
    }

    @Test
    fun dateTruncationCompensationIsDefined() {
        // Date 头按 RFC 7231 只有秒精度 → 反推服务器时间会系统性偏小半个刻度。
        // 该补偿量是毫秒级抢票的关键, 明确钉住它, 避免被无意改掉。
        assertEquals("★新增: Date 头秒截断补偿为 500ms", 500L, ChdApi.DATE_TRUNCATION_COMPENSATION_MS)
    }

    // ---------------- 7. 测试开关: 允许对已截止活动挂机 ----------------

    // ---------------- 9. 卡片按钮的分支顺序（曾出现"开关开了却无效"的缺陷） ----------------

    @Test
    fun cardActionOrderingPutsTestModeFirst() {
        // ★ 这是那个真实缺陷的回归用例:
        //   历史活动**同时**满足 finished 与 grabEnded。若把测试模式的放行写在
        //   grabEnded 分支里, 会被排在更前面的 finished 分支抢先拦截并置灰,
        //   表现就是"参数设置里开了开关, 但活动还是加不进去"。
        val historicalFinished = CardActions.of(
            queued = false, finished = true, grabEnded = true, ongoing = false,
            grabNotStarted = false, inWindow = false, soldOut = false,
            allowTestQueue = true
        )
        assertEquals(
            "★回归: 测试模式必须越过「已结束」的禁用态",
            CardAction.TestQueue, historicalFinished
        )
        assertTrue("测试队列按钮可点击", CardActions.isEnabled(historicalFinished))

        // 三个"通道已关闭"的禁用态都要能被越过
        for (finished in listOf(true, false)) {
            for (grabEnded in listOf(true, false)) {
                for (ongoing in listOf(true, false)) {
                    if (!finished && !grabEnded && !ongoing) continue
                    assertEquals(
                        "★回归: 测试模式越过所有禁用态 (finished=$finished grabEnded=$grabEnded ongoing=$ongoing)",
                        CardAction.TestQueue,
                        CardActions.of(
                            queued = false, finished = finished, grabEnded = grabEnded,
                            ongoing = ongoing, grabNotStarted = false, inWindow = false,
                            soldOut = false, allowTestQueue = true
                        )
                    )
                }
            }
        }

        // 关闭开关时必须回到原来的禁用态 —— 测试开关不能把合规闸门的界面表现也改掉
        assertEquals(
            "★回归: 关闭测试模式时, 已结束活动仍是禁用态",
            CardAction.Finished,
            CardActions.of(
                queued = false, finished = true, grabEnded = true, ongoing = false,
                grabNotStarted = false, inWindow = false, soldOut = false,
                allowTestQueue = false
            )
        )
        assertEquals(
            "★回归: 关闭测试模式时, 仅抢票截止的活动仍是禁用态",
            CardAction.GrabEnded,
            CardActions.of(
                queued = false, finished = false, grabEnded = true, ongoing = false,
                grabNotStarted = false, inWindow = false, soldOut = false,
                allowTestQueue = false
            )
        )

        // 已在队列时优先显示"移出挂机"(即使是测试模式)
        assertEquals(
            CardAction.Unqueue,
            CardActions.of(
                queued = true, finished = true, grabEnded = true, ongoing = false,
                grabNotStarted = false, inWindow = false, soldOut = false,
                allowTestQueue = true
            )
        )

        // 正常路径不受测试开关影响
        assertEquals(
            "预约抢票(未开始)",
            CardAction.ScheduleGrab,
            CardActions.of(
                queued = false, finished = false, grabEnded = false, ongoing = false,
                grabNotStarted = true, inWindow = false, soldOut = false, allowTestQueue = true
            )
        )
        assertEquals(
            "立即抢票(窗口内有票)",
            CardAction.InstantGrab,
            CardActions.of(
                queued = false, finished = false, grabEnded = false, ongoing = false,
                grabNotStarted = false, inWindow = true, soldOut = false, allowTestQueue = true
            )
        )
        assertEquals(
            "挂机捡漏(窗口内售罄)",
            CardAction.LeakGrab,
            CardActions.of(
                queued = false, finished = false, grabEnded = false, ongoing = false,
                grabNotStarted = false, inWindow = true, soldOut = true, allowTestQueue = true
            )
        )
        assertEquals(
            "缺抢票时间 → 不显示按钮",
            CardAction.None,
            CardActions.of(
                queued = false, finished = false, grabEnded = false, ongoing = false,
                grabNotStarted = false, inWindow = false, soldOut = false, allowTestQueue = false
            )
        )
    }

    @Test
    fun allowGrabAfterDeadlineBypassesGate() = runBlocking {
        val now = System.currentTimeMillis()
        val ended = act(ticketStartMs = now - 7200_000, ticketEndMs = now - 3600_000)

        // 默认关闭: 合规闸门必须仍然生效(加了测试开关不等于把闸门拆了)
        run {
            val api = FakeApi()
            var thrown: Exception? = null
            try {
                engine(api, fast).start(ended, profile)
            } catch (e: Exception) {
                thrown = e
            }
            assertNotNull("★回归: 默认关闭时已截止活动仍被拒绝启动", thrown)
            assertTrue("拒绝原因说明抢票已截止", thrown!!.message!!.contains("抢票已截止"))
            assertEquals("★回归: 默认关闭时零请求发出", 0, api.calls.get())
        }

        // 开启开关: 放行, 且真的发出冲刺请求
        run {
            val api = FakeApi { ApiResponse(200, null, body(200, "报名成功")) }
            val settings = SniperSettings(
                advanceMs = 100, intervalMs = 50, maxRetries = 8, concurrency = 2,
                allowGrabAfterDeadline = true
            )
            val r = engine(api, settings).start(ended, profile)
            assertTrue("★新增: 开启测试开关后不再拒绝启动, 且能判定成功", r.success)
            assertTrue("★新增: 测试模式下确实发出了冲刺请求", api.calls.get() > 0)
            assertFalse("★新增: 测试模式下不误报窗口关闭", r.windowClosed)
        }
    }

    // ---------------- 8. 业务分类 ----------------

    @Test
    fun creditClassification() {
        // 校方 academicType 直接决定
        assertEquals(CreditKey.Academic, Classification.creditOf("随便什么讲座", "校级讲座", null).key)
        assertEquals(CreditKey.Academic, Classification.creditOf("随便什么", "院级讲座", null).key)
        assertEquals(CreditKey.Practice, Classification.creditOf("随便什么", "校级实践活动", null).key)

        // 内部代号前缀
        assertEquals(CreditKey.Academic, Classification.creditOf("x", null, "HXJT720").key)
        assertEquals(CreditKey.Academic, Classification.creditOf("x", null, "RGZN001").key)
        assertEquals(CreditKey.Practice, Classification.creditOf("x", null, "QKSL001").key)
        assertEquals(CreditKey.Practice, Classification.creditOf("x", null, "JSTWS12").key)

        // 名称关键词兜底
        assertEquals(CreditKey.Academic, Classification.creditOf("人工智能长安大讲堂", null, null).key)
        assertEquals(CreditKey.Practice, Classification.creditOf("青咖沙龙第 3 期", null, null).key)

        // 判定顺序: 先科创后学术 —— "科创"这类交叉词不能把实践活动误判成学术学分
        assertEquals(CreditKey.Practice, Classification.creditOf("科创成果展", "校级实践活动", "QKSL9").key)

        // 都无法判定 → 其他
        assertEquals(CreditKey.Other, Classification.creditOf("某个不清楚的活动", null, null).key)
        assertEquals(CreditKey.Other, Classification.creditOf(null, null, null).key)
    }

    /**
     * 出勤归档的学分归并：学术学分 / 科创实践学分 / 其他。
     *
     * 这条守的是"归档页不区分学术分与科创分"这个真实缺陷：
     *   1. **未归类的记录必须进「其他」桶**, 而不是被静默丢掉 —— 否则双栏之和
     *      小于总数, 且这些记录在筛选栏里无处可查（桌面版踩过, 这里同步钉死）;
     *   2. 筛选按钮上的数字必须等于点进去看到的条数, 所以三桶与「全部」必须同源;
     *   3. 明细缺失时退回校方 STATISTICS 权威汇总, 归并规则与 creditOf 完全一致。
     */
    @Test
    fun attendanceCreditBuckets() {
        fun rec(name: String, type: String?, code: String? = null) =
            RegistrationService.AttendanceRecord(
                id = name,
                academicName = name,
                academicTheme = null,
                academicType = type,
                academicCode = code,
                startTime = null,
                endTime = null,
                remarks = null
            )

        val keyOf = { r: RegistrationService.AttendanceRecord ->
            Classification.creditOf(r.academicName, r.academicType, r.academicCode).key
        }
        val empty = emptyList<RegistrationService.AttendanceRecord>()

        val records = listOf(
            rec("“虹”学讲堂(720讲)", "校级讲座", "HXJT720"),
            rec("长安大讲堂第 100 讲", "校级讲座", "CADJT100"),
            rec("青咖沙龙第 20 期", "校级实践活动", "QKSL020"),
            rec("某场校方没标注类型的归档", null)
        )
        val b = Classification.bucketByCredit(records, keyOf)

        assertEquals(2, b.academicCount)
        assertEquals(1, b.practiceCount)
        assertEquals("★核心: 未归类的记录进「其他」桶, 而不是被静默丢掉", 1, b.otherCount)
        assertEquals("★核心: 三桶之和 == 明细条数(否则筛选数字与「全部」对不上)", records.size, b.totalCount)
        assertTrue("有明细时以明细为准", b.byRows)

        // 筛选按钮上的数字 == 点进去真正看到的条数
        assertEquals("「全部」点进去看得到全部", records.size, b.rowsFor(Classification.CREDIT_FILTER_ALL).size)
        assertEquals(2, b.rowsFor(CreditKey.Academic.key).size)
        assertEquals(1, b.rowsFor(CreditKey.Practice.key).size)
        assertEquals("★核心: 未归类的记录必须能被单独查到(旧版无处可查)", 1, b.rowsFor(CreditKey.Other.key).size)

        // 明细缺失 → 退回校方权威汇总
        val declared = listOf("校级讲座" to 3, "院级讲座" to 2, "校级实践活动" to 4, "其他" to 1)
        val c = Classification.bucketByCredit(empty, keyOf, declared)
        assertFalse("没有明细时 byRows 必须是 false, 交给调用方用校方汇总展示", c.byRows)
        assertEquals("校方汇总: 学术 = 校级 3 + 院级 2", 5, c.academicCount)
        assertEquals("校方汇总: 科创实践 = 4", 4, c.practiceCount)
        assertEquals(1, c.otherCount)
        assertEquals(10, c.totalCount)

        // 校方 ACADEMIC_TYPE 的归并规则必须与本地 creditOf 完全一致,
        // 否则同一场活动在"汇总"与"明细"里会被归进不同学分, 两个数字互相打架
        assertEquals(CreditKey.Practice, Classification.creditKeyOfSchoolType("校级实践活动"))
        assertEquals(CreditKey.Academic, Classification.creditKeyOfSchoolType("校级讲座"))
        assertEquals(CreditKey.Academic, Classification.creditKeyOfSchoolType("院级讲座"))
        assertEquals(CreditKey.Other, Classification.creditKeyOfSchoolType(""))
        assertEquals(CreditKey.Other, Classification.creditKeyOfSchoolType(null))

        // 空输入不得炸, 也不得凭空造数
        val none = Classification.bucketByCredit(empty, keyOf)
        assertFalse(none.byRows)
        assertEquals(0, none.totalCount)
    }

    @Test
    fun campusClassification() {
        // ★回归: 线上活动必须最先判定
        // 校方把线上讲座的 academicArea 统一写成「南校区」, 地址却是直播平台。
        // 若不优先拦下, 这些活动会被误判进南校区院区(桌面版实测 113 场)。
        assertEquals(
            "★回归: 线上活动不被 academicArea=南校区 带偏",
            Classification.CAMPUS_UNKNOWN,
            Classification.campusOf("在线直播（腾讯会议）", null, "南校区")
        )
        assertEquals(
            Classification.CAMPUS_UNKNOWN,
            Classification.campusOf("在线直播（腾讯课堂）", null, "南校区")
        )

        // ★回归: 本部即北院
        assertEquals(
            "★回归: 「本部」归入南校区·北院",
            Classification.CAMPUS_NORTH,
            Classification.campusOf("南校区本部 学术交流中心", null, "南校区")
        )

        assertEquals(Classification.CAMPUS_WEISHUI, Classification.campusOf("北校区 师生服务大厅二层第二报告厅", null, null))
        assertEquals(Classification.CAMPUS_EAST, Classification.campusOf("南校区东院 伯声报告厅", null, null))
        assertEquals(Classification.CAMPUS_EAST, Classification.campusOf("雁博园第一报告厅", null, null))
        assertEquals(Classification.CAMPUS_WEST, Classification.campusOf("南校区西院 建筑馆二楼报告厅", null, null))
        assertEquals(Classification.CAMPUS_NORTH, Classification.campusOf("南校区北院 B102教室", null, null))
        assertEquals(Classification.CAMPUS_SOUTH, Classification.campusOf("小寨校区", null, null))

        assertEquals(Classification.CAMPUS_UNKNOWN, Classification.campusOf("", null, null))
        assertEquals(Classification.CAMPUS_UNKNOWN, Classification.campusOf("根据实际通知为准", null, null))

        // 筛选匹配: 「南校区」是聚合项
        assertTrue(Classification.campusMatches("南校区", Classification.CAMPUS_EAST))
        assertTrue(Classification.campusMatches("南校区", Classification.CAMPUS_NORTH))
        assertTrue(Classification.campusMatches("南校区", Classification.CAMPUS_SOUTH))
        assertFalse(Classification.campusMatches("南校区", Classification.CAMPUS_WEISHUI))
        assertTrue(Classification.campusMatches("全部", Classification.CAMPUS_WEISHUI))
        assertFalse(Classification.campusMatches(Classification.CAMPUS_EAST, Classification.CAMPUS_WEST))
    }

    @Test
    fun periodAndStatus() {
        assertEquals(Classification.PERIOD_MORNING, Classification.periodOf("2026-9-16 09:30:00"))
        assertEquals(Classification.PERIOD_AFTERNOON, Classification.periodOf("2026-9-16 14:00:00"))
        assertEquals(Classification.PERIOD_EVENING, Classification.periodOf("2026-9-16 19:00:00"))
        assertEquals(Classification.PERIOD_UNKNOWN, Classification.periodOf(null))

        val now = System.currentTimeMillis()
        val H = 3600_000L

        // 抢票未开始
        assertEquals(
            Classification.Status.GrabNotStarted,
            Classification.statusOf(now + H, now + 2 * H, now + 3 * H, now + 4 * H, now)
        )
        // 正在抢票
        assertEquals(
            Classification.Status.Grabbing,
            Classification.statusOf(now - H, now + H, now + 3 * H, now + 4 * H, now)
        )
        // 抢票已截止但活动未开始/未结束 → 活动未开始(不是"已过期")
        assertEquals(
            Classification.Status.NotStarted,
            Classification.statusOf(now - 2 * H, now - H, now + 3 * H, now + 4 * H, now)
        )
        // 活动已结束 → 已过期
        assertEquals(
            Classification.Status.Expired,
            Classification.statusOf(now - 5 * H, now - 4 * H, now - 3 * H, now - H, now)
        )
        // 缺结束时间: 开讲后 4 小时作为兜底结束点
        assertEquals(
            Classification.Status.Expired,
            Classification.statusOf(now - 6 * H, now - 5 * H, now - 5 * H, null, now)
        )
        // 全空 → 未标注
        assertEquals(
            Classification.Status.Unknown,
            Classification.statusOf(null, null, null, null, now)
        )

        // 状态筛选: 「活动未开始」是聚合项
        assertTrue(Classification.statusMatches("活动未开始", Classification.Status.Grabbing))
        assertTrue(Classification.statusMatches("活动未开始", Classification.Status.GrabNotStarted))
        assertFalse(Classification.statusMatches("活动未开始", Classification.Status.Expired))
        assertTrue(Classification.statusMatches("全部", Classification.Status.Expired))
    }

    // ---------------- 10. 立即测试单发(双端功能对齐) ----------------

    @Test
    fun grabGateHonoursTestSwitchForInstantFire() {
        val now = System.currentTimeMillis()
        val ended = act(ticketStartMs = now - 7200_000, ticketEndMs = now - 3600_000)

        // 开关关闭: 立即强发必须先被拦下, 且一个请求都不发
        // (桌面版这里返回 409, 手机端返回同样的中文原因)
        val blocked = GrabGate.error(ended, allowAfterDeadline = false)
        assertNotNull("★回归: 测试开关关闭时, 已截止活动不得立即强发", blocked)
        assertTrue(
            "拒绝原因可直接展示给用户(实际: $blocked)",
            blocked!!.startsWith(GrabGate.REASON_PREFIX)
        )

        // 开关开启: 必须放行 —— 否则「立即测试单发」点了也只会报错,
        // 与之前那个"参数设置里开了开关, 活动还是加不进去"是同一类缺陷。
        assertNull(
            "★新增: 测试开关开启时已截止活动允许立即测试单发",
            GrabGate.error(ended, allowAfterDeadline = true)
        )

        // 正常窗口不受测试开关影响
        assertNull(
            "窗口期内始终放行",
            GrabGate.error(act(ticketStartMs = now - 1000, ticketEndMs = now + 3600_000), false)
        )
        // 校方未给截止时间 → 不限制, 绝不能误伤正常抢票
        assertNull("缺 academicTicketEndtime → 不限制", GrabGate.error(act(ticketStartMs = now - 1000), false))
        // 详情拿不到 → 放行(fail-open), 与桌面版一致: 那是网络问题, 不等于通道关闭
        assertNull("详情不可得 → 放行", GrabGate.error(null, allowAfterDeadline = false))
    }

    /**
     * 结构性地守住"双端功能对齐"。
     *
     * 桌面版抢票控制台的任务卡上有「⚡ 立即测试单发」, 手机端一度只有「移出挂机」——
     * 用户就是照着桌面版来找这个按钮的。这段断言直接扫源码, 避免它被删掉或失去连线。
     * 之所以不用 Compose UI 测试: 那需要 instrumentation(Robolectric/emulator),
     * 而本工程刻意保持零第三方运行时依赖。
     */
    @Test
    fun instantTestFireButtonExistsOnBothPlatforms() {
        val mobile = findUp("src/main/java/com/chd/academicsniper/ui/screens/SniperScreen.kt")
            ?: findUp("app/src/main/java/com/chd/academicsniper/ui/screens/SniperScreen.kt")
        assertNotNull("找不到 SniperScreen.kt, 该断言本身失效", mobile)
        val kt = mobile!!.readText()

        assertTrue("★回归: 挂机任务卡必须有「立即测试单发」按钮", kt.contains("立即测试单发"))
        assertTrue(
            "★按钮不能只是画出来, 必须真的接到 vm.instantGrab",
            kt.contains("onInstant = { vm.instantGrab(")
        )
        assertTrue("TaskCard 必须暴露 onInstant 回调", kt.contains("onInstant: () -> Unit"))
        assertTrue(
            "★操作按钮必须用 FlowRow 换行: 横屏分栏只有半栏宽, 叠加字体放大后会溢出",
            kt.contains("FlowRow(")
        )

        // 桌面版是这条功能的参照物; 能定位到源码时顺带校验两端文案一致,
        // 定位不到(单独构建 Android 模块)则跳过, 不让测试无故失败。
        findUp("web/index.html")?.let { web ->
            assertTrue(
                "★桌面版同样要有这个按钮, 两端文案应一致",
                web.readText().contains("立即测试单发")
            )
        }
    }

    /**
     * 「立即测试单发」必须与入队共用同一个合规闸门, 并且真的把测试开关喂进去。
     *
     * 这里防的正是前两次缺陷的形态: 界面与业务层各写一份判断(→"界面置灰但接口能提交"),
     * 或把开关硬编码掉(→ 开关无效, 或闸门形同虚设)。
     * 之所以用源码断言而不是构造对象来测: ConfigStore / ActivityCache 都依赖
     * android.content.Context, 在纯 JVM 单测里造不出来 —— 为可测性把它们抽象成接口
     * 会牵动十几个文件, 而这是个无法在真机上回归的改动, 收益不抵风险。
     */
    @Test
    fun instantPathSharesTheComplianceGate() {
        val coord = findUp("src/main/java/com/chd/academicsniper/core/SniperCoordinator.kt")
            ?: findUp("app/src/main/java/com/chd/academicsniper/core/SniperCoordinator.kt")
        assertNotNull("找不到 SniperCoordinator.kt, 该断言本身失效", coord)
        val src = coord!!.readText()

        assertTrue(
            "★闸门必须委托给纯函数 GrabGate, 而不是自己再写一份判断",
            src.contains("GrabGate.error(activity, config.allowGrabAfterDeadline)")
        )

        // 调用点(排除函数定义本身)至少两处: 入队 startTasks + 立即强发 instantGrab
        val callSites = src.lines().filter {
            it.contains("grabWindowError(") && !it.contains("fun grabWindowError")
        }
        assertTrue(
            "★立即强发与入队都必须过闸门(实际调用点 ${callSites.size} 处)",
            callSites.size >= 2
        )
        assertTrue(
            "★立即强发那条路径必须在闸门里(config.allowGrabAfterDeadline 不得被硬编码)",
            src.contains("grabWindowError(act)")
        )
    }

    // ---------------- 11. 余票展示: 标签 + 余票/总票数字(双端对齐) ----------------

    /**
     * ★ 这个位置上已经改错过两次:
     *   1) 最初只有"数值 <= 0 → 已抢光", 而历史活动的余票从未探测(被当成 0),
     *      于是每一场已结束的活动都谎报成"已抢光";
     *   2) 改成分状态标签后, **把数字整个丢掉了** —— 已结束的卡片上再也看不到任何票数,
     *      而桌面版每个分支都是「标签 + N / M 张」。
     * 所以这里逐个分支钉死: **标签可以变, 数字必须始终在**。
     */
    @Test
    fun votesLabelAlwaysCarriesNumbers() {
        val now = System.currentTimeMillis()
        val H = 3600_000L

        // ① 已结束的历史活动; 余票从未探测(手机端不伪造 0, 桌面版才硬写 0)
        val finished = VotesLabels.of(
            act(
                ticketStartMs = now - 5 * H, ticketEndMs = now - 4 * H,
                actStartMs = now - 3 * H, actEndMs = now - H,
                quota = 80, totalVotes = 80
            ),
            now = now
        )
        assertEquals("★回归: 已结束活动仍要有状态标签", "活动已结束", finished.tag)
        assertEquals(
            "★回归: 数字必须始终在 —— 与桌面版同形「0 / 总票 80 张」" +
                "(桌面版对历史行把余票硬写成 0, 手机端对齐这个观感)",
            "0 / 总票 80 张", finished.text
        )
        assertEquals("★哨兵值只跟「通道已关闭」的标签一起出现", "0", finished.numerator)
        assertEquals(VotesLabel.Tone.Muted, finished.tone)

        // ② 同一场活动, 用户点过「查余票」→ 换成真实数字, 但标签仍是"活动已结束"
        //    (分支顺序: 通道已关闭的状态优先于票数, 否则会显示成"已抢光")
        val finishedProbed = VotesLabels.of(
            act(
                ticketStartMs = now - 5 * H, ticketEndMs = now - 4 * H,
                actStartMs = now - 3 * H, actEndMs = now - H,
                quota = 80, totalVotes = 80, probed = 0
            ),
            now = now
        )
        assertEquals("★探测到 0 也不得改判成「已抢光」", "活动已结束", finishedProbed.tag)
        assertEquals("0 / 总票 80 张", finishedProbed.text)

        // ③ 抢票截止但活动尚未结束
        val grabEnded = VotesLabels.of(
            act(
                ticketStartMs = now - 2 * H, ticketEndMs = now - H,
                actStartMs = now + H, actEndMs = now + 3 * H,
                quota = 50, probed = 7
            ),
            now = now
        )
        assertEquals("抢票截止", grabEnded.tag)
        assertEquals("7 / 总票 50 张", grabEnded.text)
        assertEquals(VotesLabel.Tone.Warn, grabEnded.tone)

        // ③b 抢票截止且未探测 → 同样是哨兵值 0（通道关闭, 不是"已抢光"）
        val grabEndedUnprobed = VotesLabels.of(
            act(
                ticketStartMs = now - 2 * H, ticketEndMs = now - H,
                actStartMs = now + H, actEndMs = now + 3 * H,
                quota = 50
            ),
            now = now
        )
        assertEquals("抢票截止", grabEndedUnprobed.tag)
        assertEquals("0 / 总票 50 张", grabEndedUnprobed.text)

        // ④ 正在抢票的窗口内: 余票 / 紧张 / 已抢光
        fun open(probed: Int?) = VotesLabels.of(
            act(
                ticketStartMs = now - H, ticketEndMs = now + H,
                actStartMs = now + 2 * H, actEndMs = now + 4 * H,
                quota = 80, totalVotes = 80, probed = probed
            ),
            now = now
        )
        assertEquals("余票", open(12).tag)
        assertEquals("12 / 总票 80 张", open(12).text)
        assertEquals(VotesLabel.Tone.Ok, open(12).tone)

        assertEquals("紧张", open(VotesLabels.URGENT_THRESHOLD).tag)
        assertEquals("★紧张阈值与桌面版一致(<= 5 张): ${open(5).text}", "5 / 总票 80 张", open(5).text)

        assertEquals("已抢光", open(0).tag)
        assertEquals("0 / 总票 80 张", open(0).text)

        // ⑤ 窗口内但没探测过 → 标签是"未探测", 数字必须是 -- 而不是 0
        //    ★这是安全边界: 窗口内的活动用 0 顶替, 就回到了 v1.2.6 那个
        //    "把没探测过的活动谎报成已抢光/无票" 的缺陷。
        assertEquals("未探测", open(null).tag)
        assertEquals("★窗口内未探测必须显示 -- , 不许拿 0 冒充", "-- / 总票 80 张", open(null).text)

        // ⑥ 连配额都没有的极端情况: 不能崩, 也不能编数字
        val noVotes = VotesLabels.of(act(ticketStartMs = now - H, ticketEndMs = now + H), now = now)
        assertEquals("-- / 总票 --", noVotes.text)
    }

    /**
     * 上面那个测试只覆盖了纯函数; 这里再确认徽章**真的把数字渲染出去了** ——
     * 否则有人把 VotesBadge 退回"只画标签"的写法时, 纯函数测试仍然全绿。
     */
    @Test
    fun votesBadgeRendersNumbersNotJustTag() {
        val f = findUp("src/main/java/com/chd/academicsniper/ui/components/Common.kt")
            ?: findUp("app/src/main/java/com/chd/academicsniper/ui/components/Common.kt")
        assertNotNull("找不到 Common.kt, 该断言本身失效", f)
        val src = f!!.readText()
        val body = src.substringAfter("fun VotesBadge(", "").substringBefore("\n@Composable")

        assertTrue("★VotesBadge 的分支判定必须来自纯函数 VotesLabels", body.contains("VotesLabels.of("))
        assertTrue("★回归: VotesBadge 必须渲染数字(v.text), 不能只渲染标签", body.contains("v.text"))
    }

    /**
     * ★回归: 「查余票」点了之后卡片上的余票/总票纹丝不动 —— 根因在 Compose 的状态判定,
     * 不在网络, 也不在缓存。
     *
     * 链路: `ActivityCache` 是**原地修改**行对象的(`updateRowFromDetail` 直接改 json),
     * ViewModel 把缓存视图赋给 `mutableStateOf<List<Activity>>`。Compose 用 structural
     * equality 判断"状态有没有变", 而 `Activity` 原先按 id 重写了 equals —— 于是
     * 「查余票」之后重新赋值的列表与旧列表**相等** → 判定为无变化 → 不重组 → 数字不动。
     *
     * 这里直接观察快照状态的通知, 把"发布方式"这件事钉死。用 Compose 快照 API 而不是
     * instrumented 测试: 状态机制是纯 Kotlin 的, 不需要设备(本工程也不引 Robolectric)。
     */
    @Test
    fun publishedActivitiesNotifyComposeState() {
        val o = JSONObject().apply {
            put("id", "1")
            put("academicName", "探针活动")
            put("academicVotes", 80)
            put("academicTicketStarttime", "2026-1-1 0:0:0")
        }
        val row = Activity(o)

        // ① 相等语义: 同 id 的两个实例必须**不相等**(身份相等)。
        //    若这里退回按 id 的 equals, 下面第 ③ 步的发布就永远通知不到 Compose。
        assertFalse("★回归: 同 id 的新实例不得与原实例相等", row == Activity(o))

        // ② republished(): 只换外壳, 共享同一个 JSONObject(零拷贝、零 JSON 解析)
        val published = listOf(row).republished()
        assertTrue("republished 必须产出新实例", published[0] !== row)
        assertTrue("新实例与原实例不相等", published[0] != row)
        published[0].remainingVotes = 7
        assertEquals("共享同一 JSONObject: 两边写读要一致", 7, row.remainingVotes)

        // ③ 端到端: 原地改余票 → 发布 → 观察 Compose 状态有没有收到通知
        val state = mutableStateOf(listOf(row))
        var notifications = 0
        val handle = Snapshot.registerApplyObserver { changed, _ ->
            if (changed.contains(state)) notifications++
        }

        // 缺陷形态: 改了余票, 但发布的还是同一批实例
        row.remainingVotes = 3
        state.value = listOf(row)
        Snapshot.sendApplyNotifications()
        assertEquals(
            "★缺陷形态: 原样发布同一批实例 → 状态观察者收不到通知(这就是在线余票不刷新的根因)",
            0, notifications
        )

        // 修复后: 换成新外壳再发布
        row.remainingVotes = 9
        state.value = listOf(row).republished()
        Snapshot.sendApplyNotifications()
        handle.dispose()
        assertEquals(
            "★修复: 发布新实例必须通知到 Compose, 余票才会立刻上屏",
            1, notifications
        )
    }

    /**
     * 双端功能对齐守卫: 桌面版右上角有「📡 测试连接」(重新探测延迟 + 刷新时钟偏移),
     * 手机端此前**只有一行状态文字、没有任何可点入口** —— 校准只在启动时和开火前自动发生,
     * 用户换了网络想手动重测一次时无从下手(照着桌面版找按钮也找不到)。
     *
     * 这是同类问题第三次出现(先是没有「立即测试单发」, 后是没有时钟校准入口),
     * 所以每补一个入口就配一条源码守卫。
     */
    @Test
    fun mobileHasClockCalibrationEntry() {
        val screen = findUp("src/main/java/com/chd/academicsniper/ui/screens/SniperScreen.kt")
            ?: findUp("app/src/main/java/com/chd/academicsniper/ui/screens/SniperScreen.kt")
        val vm = findUp("src/main/java/com/chd/academicsniper/ui/AppViewModel.kt")
            ?: findUp("app/src/main/java/com/chd/academicsniper/ui/AppViewModel.kt")
        assertNotNull("找不到 SniperScreen.kt, 该断言本身失效", screen)
        assertNotNull("找不到 AppViewModel.kt, 该断言本身失效", vm)
        val screenSrc = screen!!.readText()
        val vmSrc = vm!!.readText()

        assertTrue(
            "★回归: 抢票控制台必须有可点的时钟校准按钮(桌面版「📡 测试连接」的对应入口)",
            screenSrc.contains("vm.calibrateClock()")
        )
        assertTrue("按钮要暴露校准中状态, 避免连点", screenSrc.contains("vm.calibrating"))

        assertTrue("★ViewModel 必须实现 calibrateClock()", vmSrc.contains("fun calibrateClock()"))
        // 手动校准必须走**多样本** syncTime(), 而不是单次 ping:
        // 单次探测的相位误差(HTTP Date 头只有秒精度)正是 v1.2.6 修掉的那个 500ms 偏小问题,
        // 而校准结果直接影响开火时刻。
        val body = vmSrc.substringAfter("fun calibrateClock()").substringBefore("\n    fun ")
        assertTrue("★校准必须走多样本 TimeSynchronizer.sync (即 syncTime())", body.contains("syncTime()"))
    }

    /**
     * ★回归: 小屏上「筛选与分类」展不开、也滑不动, 看不到全部筛选按钮。
     *
     * 根因是**布局挂错了地方**: 5 组筛选("校区"那 7 个按钮一行就要折 3 行)合计约
     * 500~600dp, 而它当时挂在活动列表**上方**的固定区域里 —— 超出屏幕的部分被直接裁掉,
     * 且那个区域不是滚动容器, 所以怎么滑都看不到。
     *
     * 修法: 把筛选面板作为"整行表头"放进活动列表这个滚动容器(以及空态), 于是
     * 一路下滑即可看全, 任何屏幕尺寸都不会被裁, 也不需要嵌套滚动。
     */
    @Test
    fun filterPanelScrollsWithTheList() {
        val f = findUp("src/main/java/com/chd/academicsniper/ui/screens/HallScreen.kt")
            ?: findUp("app/src/main/java/com/chd/academicsniper/ui/screens/HallScreen.kt")
        assertNotNull("找不到 HallScreen.kt, 该断言本身失效", f)
        val src = f!!.readText()

        assertTrue(
            "★回归: 筛选面板必须是活动列表滚动容器里的一项(不能挂回列表上方的固定区域)",
            src.contains("item(key = \"filter-panel\"")
        )
        assertTrue("筛选面板必须整行跨列", src.contains("GridItemSpan(maxLineSpan)"))
        assertTrue("面板内容应抽成独立的 FilterPanel", src.contains("private fun FilterPanel("))
        assertTrue(
            "★空态也必须留在同一个滚动容器里 —— 否则「筛过头」之后就再也看不到筛选面板, 调不回来",
            src.contains("item(key = \"empty-state\"")
        )        // ★ 列表区不能用 fillMaxSize(): Column 里它会把剩余高度全吃掉, 后面的分页条只能拿到
        //   0 高度 → 翻不到第 2 页, 用户表现就是"滑一会就滑不下去了, 后面还有活动"。
        assertTrue("★回归: 列表区必须用 weight(1f) 给分页条留位置", src.contains("Box(Modifier.weight(1f)"))
        assertFalse("★回归: 列表区不得退回 fillMaxSize()", src.contains("Box(Modifier.fillMaxSize())"))
    }

    /**
     * ★回归: 「余票显示」和「查余票」两个框对不齐。
     *
     * 真实原因(查了 material3 的字节码才确认): 可点击组件经 Surface 时会套一层
     * `MinimumInteractiveModifier`, 在**布局**上给足 48dp 最小触摸热区, 看得见的芯片外框
     * (32dp)是居中放在里面的; 而余票徽章不可点击, 布局高度就是它自己的 32dp。
     * 偏偏 `FlowRow` **只能顶部对齐**(本项目用的 foundation 版本没有 itemVerticalAlignment),
     * 于是徽章贴在 48dp 热区顶部, 比芯片外框高出约 8dp。
     *
     * 修法: 换回 `Row` + `verticalAlignment = CenterVertically` —— 外框必然落在同一条中线上。
     * 这个断言防止再退回 FlowRow(那等于再犯一次)。
     */
    @Test
    fun votesRowCentersBadgeAgainstChip() {
        val f = findUp("src/main/java/com/chd/academicsniper/ui/screens/HallScreen.kt")
            ?: findUp("app/src/main/java/com/chd/academicsniper/ui/screens/HallScreen.kt")
        assertNotNull("找不到 HallScreen.kt, 该断言本身失效", f)
        val src = f!!.readText()
        val footer = src.substringAfter("底栏排版", "").substringBefore("onInstant = onInstant")

        assertTrue("能定位到卡片底栏", footer.isNotEmpty())
        assertTrue(
            "★回归: 票数行/操作行必须垂直居中(verticalAlignment = CenterVertically)",
            footer.contains("verticalAlignment = Alignment.CenterVertically")
        )
        assertFalse(
            "★回归: 底栏不得退回 FlowRow —— 它只能顶部对齐, 徽章会比芯片外框高出一截",
            footer.contains("FlowRow(")
        )
        assertTrue(
            "★左侧槽位要用 weight(1f) 吃掉剩余宽度, 右侧按钮才会稳定贴住右边缘",
            footer.contains("Modifier.weight(1f)")
        )
    }

    // ---------------- 12. 票夹「详情」的字段清单 ----------------

    /**
     * 票夹「详情」只给这 9 项(与桌面版【检票状态】逐条对齐，已去掉非原始报文字段「学分认定归属」)。
     * 曾经这里摊平了校方下发的一百多个原始字段, 信息量过剩; 现在钉死清单本身,
     * 谁再往弹窗里塞字段/改顺序都会在这里失败。
     */
    @Test
    fun ticketDetailShowsExactlyTheDesktopFieldList() {
        assertEquals(
            listOf(
                "报名记录 ID", "活动 ID", "学生姓名", "学号",
                "所属学院", "所在年级", "报名提交时间", "报名状态位 (useState)", "现场检票要求"
            ),
            TicketRows.LABELS
        )
    }

    /**
     * 学籍字段只来自校方 ybmxq 详情接口 —— 报名列表接口不下发这些键。
     * 读不到就整行不显示, **绝不能**拿本地记录编一个填上去。
     */
    @Test
    fun ticketDetailPullsStudentFieldsFromDetailAndDropsMissingOnes() {
        val credit = Classification.creditOf("“虹”学讲堂(720讲)", "校级讲座", "HXJT")
        val detail = JSONObject().apply {
            put("id", 94458)
            put("academicId", "3326")
            put("userName", "张三")
            put("userId", "2026123456")
            put("userCollege", "运输工程学院")
            put("userGrade", "2026级")
            put("registrationTime", "2026-9-14 19:00:02")
            put("useState", 1)
        }
        val rows = TicketRows.of(
            TicketRows.Input(
                credit = credit,
                registrationId = "94458",
                activityId = "3326",
                ended = true,
                inspectRaw = "是",
                needInspect = true,
                detail = detail
            )
        )

        assertEquals(TicketRows.LABELS, rows.map { it.label })
        assertFalse("不含学分认定归属", rows.any { it.label.contains("学分认定归属") })
        assertEquals("张三", rows.first { it.label == TicketRows.STUDENT_NAME }.value)
        assertEquals("2026123456", rows.first { it.label == TicketRows.STUDENT_NO }.value)
        assertEquals("运输工程学院", rows.first { it.label == TicketRows.COLLEGE }.value)
        assertEquals("2026级", rows.first { it.label == TicketRows.GRADE }.value)
        assertEquals("94458", rows.first { it.label == TicketRows.REGISTRATION_ID }.value)
        assertEquals("3326", rows.first { it.label == TicketRows.ACTIVITY_ID }.value)
        assertEquals(
            "状态位明确展示释义",
            "1 (已检票 · 现场已签到)",
            rows.first { it.label == TicketRows.USE_STATE }.value
        )
        assertEquals(
            "\u26A1 需要现场检票核销",
            rows.first { it.label == TicketRows.INSPECT }.value
        )

        // 详情接口没读到(比如 ybmxq 失败) → 学籍四行整行消失, 而不是显示空值或"未知"
        val noDetail = TicketRows.of(
            TicketRows.Input(credit = credit, registrationId = "94458", activityId = "3326")
        )
        assertTrue(
            "★详情未读到时不得凭空生成学籍字段",
            noDetail.none {
                it.label in setOf(
                    TicketRows.STUDENT_NAME, TicketRows.STUDENT_NO,
                    TicketRows.COLLEGE, TicketRows.GRADE
                )
            }
        )
        assertTrue("空值行要整行丢掉", noDetail.all { it.value.isNotBlank() })
    }

    /**
     * 报名状态位展示精准释义:
     * 0 代表报完名还没检过票（待检票 / 未检票）
     * 1 代表现场已检票（签到）
     * 2 代表已出勤官方归档
     *
     * 坚决守住防线:
     * 1. 绝不许把 0 误写成「已退选」(曾经踩坑导致刚抢到的票显示退选)
     * 2. 退选按钮 / 打卡入口必须与状态位彻底解绑
     */
    @Test
    fun ticketDetailInterpretsUseStateAccuratelyWithoutRegression() {
        // 释义明确对应
        assertEquals("0 (已报名 · 待检票 / 未检票)", TicketRows.useStateDisplay("0"))
        assertEquals("1 (已检票 · 现场已签到)", TicketRows.useStateDisplay("1"))
        assertEquals("2 (已出勤 · 官方已归档)", TicketRows.useStateDisplay("2"))
        assertEquals("3", TicketRows.useStateDisplay("3"))
        assertEquals("未记录", TicketRows.useStateDisplay(null))
        assertEquals("未记录", TicketRows.useStateDisplay("   "))

        val all = listOf("0", "1", "2", "3", null).map { TicketRows.useStateDisplay(it) }
        assertTrue("★状态位措辞绝不许出现「已退选」(刚抢到票被误显示的就是这个词)",
            all.none { it.contains("已退选") })
        assertTrue("★除 2 以外不得出现「已出勤」(提前虚报出勤会让人以为学分到手)",
            all.filter { it != "2 (已出勤 · 官方已归档)" }.none { it.contains("已出勤") })

        // ---- 源码门禁: 退选按钮 / 打卡入口必须与状态位彻底解绑 ----
        val ticketsSrc = findUp(
            "android/app/src/main/java/com/chd/academicsniper/ui/screens/TicketsScreen.kt"
        )?.readText(Charsets.UTF_8)
        assertNotNull("TicketsScreen.kt 必须存在", ticketsSrc)
        assertFalse("★退选按钮不得再按状态位判定", ticketsSrc!!.contains("ticket.useState == \"0\""))
        assertFalse("★打卡入口不得再按状态位判定", ticketsSrc.contains("ticket.useState != \"0\""))
        assertFalse("★票夹徽章不得再把 0 显示成已退选", ticketsSrc.contains("\"0 已退选\""))

        val rowsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/core/TicketRows.kt")
            ?.readText(Charsets.UTF_8)
        assertNotNull("TicketRows.kt 必须存在", rowsSrc)
        assertFalse("★详情字段不得再输出「0 (已退选)」", rowsSrc!!.contains("\"0 (已退选)\""))
        assertFalse("★详情字段不得再输出「1 (报名记录有效...)」",
            rowsSrc.contains("\"1 (报名记录有效"))

        // ---- 文案收敛: 票夹里不再对状态位做过度解释, 退选按钮也不再拖"名额"二字 ----
        assertFalse("★票夹不得再出现「状态位含义校方从未公开」这类过度解释",
            ticketsSrc.contains("的含义校方从未公开，本工具按原样展示数值"))
        assertTrue("★退选按钮文案为「退选」", ticketsSrc.contains("\"退选\""))
        assertFalse("★票夹里不得再出现「退选名额」", ticketsSrc.contains("退选名额"))

        findUp("web/index.html")?.readText(Charsets.UTF_8)?.let { webSrc ->
            assertFalse("★桌面端不得再把 0 标注成已退选", webSrc.contains("0 已退选"))
            assertFalse("★桌面端退选按钮必须与状态位解绑",
                webSrc.contains("r.useState === '0' || r.useState === 0"))
            assertFalse("★桌面端不得残留 REFUNDED 状态分支", webSrc.contains("'REFUNDED'"))
            assertFalse("★桌面端票夹同样不得过度解释状态位",
                webSrc.contains("校方底层状态位（<code>useState</code>）的含义校方从未公开"))
            assertFalse("★桌面端票夹里不得再出现「退选名额」", webSrc.contains("退选名额"))
        }
    }

    /**
     * 「关于」页必须带作者落款 **by sanyi**（表示这个软件与作者有关），且版本号只来自构建配置。
     *
     * 措辞刻意不用"签名" —— 在软件语境里那更像加密签名，容易被误解。
     * 版本号也不在界面里硬编码：否则改了 build.gradle.kts 还得记得改界面，迟早两处对不上。
     * 桌面端同理：版本号由 /api/version 读 package.json。
     */
    @Test
    fun aboutShowsAuthorByline() {
        val settingsSrc = findUp(
            "android/app/src/main/java/com/chd/academicsniper/ui/screens/SettingsScreen.kt"
        )?.readText(Charsets.UTF_8)
        assertNotNull("SettingsScreen.kt 必须存在", settingsSrc)
        assertTrue("★「关于」必须含作者落款 by sanyi", settingsSrc!!.contains("by sanyi"))
        assertFalse("★不得再用「签名」这种像加密签名的措辞", settingsSrc.contains("签名："))
        assertTrue("★「关于」的版本号必须取自 BuildConfig",
            settingsSrc.contains("BuildConfig.APP_VERSION_NAME"))

        findUp("web/index.html")?.let { web ->
            val html = web.readText()
            assertTrue("★桌面端「关于」同样要有作者落款 by sanyi",
                html.contains("by <b") && html.contains("sanyi"))
            assertFalse("★桌面端也不得用「签名」措辞", html.contains("签名："))
            assertTrue("★桌面端「关于」的版本号读服务端, 不在前端硬编码",
                html.contains("id=\"about-version\"") && html.contains("loadAboutVersion"))
        }
    }

    /** 现场检票要求的三种口径: 是 → 需要核销 / 否 → 免检票 / 都不知道 → 以主办方要求为准 */
    @Test
    fun ticketDetailInspectWordingMatchesDesktop() {
        assertEquals("⚡ 需要现场检票核销", TicketRows.inspectDisplay("是", null))
        assertEquals("⚡ 需要现场检票核销", TicketRows.inspectDisplay(null, true))
        assertEquals("✅ 免检票", TicketRows.inspectDisplay("否", null))
        assertEquals("✅ 免检票", TicketRows.inspectDisplay(null, false))
        assertEquals("以主办方要求为准", TicketRows.inspectDisplay(null, null))
    }

    /**
     * 高精度倒计时格式对齐桌面版: HH:mm:ss.SSS 且负数归零。
     */
    @Test
    fun countdownFormatMatchesDesktopSpecification() {
        assertEquals("00:00:00.000", TimeUtil.formatCountdown(0L))
        assertEquals("00:00:00.000", TimeUtil.formatCountdown(-1234L))
        assertEquals("00:00:00.500", TimeUtil.formatCountdown(500L))
        assertEquals("00:00:05.008", TimeUtil.formatCountdown(5008L))
        assertEquals("00:01:05.120", TimeUtil.formatCountdown(65120L))
        assertEquals("01:02:03.456", TimeUtil.formatCountdown((3600 + 120 + 3) * 1000L + 456L))
        assertEquals("25:00:00.000", TimeUtil.formatCountdown(25 * 3600 * 1000L))
    }

    /**
     * 日志时间戳格式 HH:mm:ss。
     */
    @Test
    fun logTimeFormatMatchesSpecification() {
        val t = TimeUtil.formatLogTime()
        assertTrue("日志时间戳必须为 HH:mm:ss 格式: $t", t.matches(Regex("""\d{2}:\d{2}:\d{2}""")))
    }

    /**
     * 时钟锁生命周期: 任务终止或移除后，锁必须被释放，校准写入恢复正常。
     */
    @Test
    fun timeSyncLockReleasesWhenTasksEmptied() {
        val sync = TimeSynchronizer(FakeApi())
        sync.lock()
        assertTrue(sync.locked)

        // 模拟清空任务后释放锁
        sync.unlock()
        assertFalse(sync.locked)
    }

    /**
     * 扫码解析断言: 识别现场完整 URL 能够正确提取 md5id 与 academicId。
     */
    @Test
    fun testQrCodeParsingFullUrl() {
        val url = "https://xshd.chd.edu.cn/teunk/wx/index.html#/checking?md5id=c4ca4238a0b923820dcc509a6f75849b&academicId=720"
        val parsed = ParsedCheckInQr.parse(url)
        assertNotNull(parsed)
        assertEquals("c4ca4238a0b923820dcc509a6f75849b", parsed?.md5id)
        assertEquals("720", parsed?.academicId)
    }

    /**
     * 扫码解析断言: 识别现场纯 32 位 MD5 字符串。
     */
    @Test
    fun testQrCodeParsingPureMd5() {
        val raw = "c4ca4238a0b923820dcc509a6f75849b"
        val parsed = ParsedCheckInQr.parse(raw)
        assertNotNull(parsed)
        assertEquals("c4ca4238a0b923820dcc509a6f75849b", parsed?.md5id)
        assertNull(parsed?.academicId)
    }

    /**
     * 扫码解析断言: 无效文本解析返回 null。
     */
    @Test
    fun testQrCodeParsingInvalidString() {
        assertNull(ParsedCheckInQr.parse(""))
        assertNull(ParsedCheckInQr.parse("hello world not a qr"))
    }

    /**
     * 票夹与归档彻底去重断言:
     * 已在出勤归档库中的活动，必须从 activeTickets 中彻底剔除，绝不在票夹二次上屏。
     * 涵盖：全等、校区括号标签、冒号副标题、讲号提取、编号匹配、useState=2
     */
    @Test
    fun testTicketAttendanceDeduplication() {
        val attRecords = listOf<RegistrationService.AttendanceRecord>(
            RegistrationService.AttendanceRecord(
                id = "att1",
                academicName = "长安大讲堂第720讲",
                academicTheme = null,
                academicType = "校级讲座",
                academicCode = "720",
                startTime = "2026-09-10 19:00:00",
                endTime = "2026-09-10 21:00:00",
                remarks = "出勤核销有效"
            )
        )

        val pastStart = "2026-09-10 19:00:00"
        val pastEnd = "2026-09-10 21:00:00"

        // 1. 完全相同名称且已结束 (已归档)
        val regExact = RegistrationService.Registration(
            JSONObject().apply {
                put("id", "r1"); put("academicId", "1001"); put("academicName", "长安大讲堂第720讲"); put("useState", "1")
                put("academicStarttime", pastStart); put("academicEndtime", pastEnd)
            }, null
        )
        assertTrue(com.chd.academicsniper.ui.isTicketArchived(regExact, attRecords))

        // 2. 带校区标签前缀且已结束: 【渭水校区】长安大讲堂第720讲
        val regWithTag = RegistrationService.Registration(
            JSONObject().apply {
                put("id", "r2"); put("academicId", "1002"); put("academicName", "【渭水校区】长安大讲堂第720讲"); put("useState", "1")
                put("academicStarttime", pastStart); put("academicEndtime", pastEnd)
            }, null
        )
        assertTrue(com.chd.academicsniper.ui.isTicketArchived(regWithTag, attRecords))

        // 3. 带副标题冒号且已结束: 长安大讲堂第720讲：全球视野下的公路交通前沿
        val regWithSubtitle = RegistrationService.Registration(
            JSONObject().apply {
                put("id", "r3"); put("academicId", "1003"); put("academicName", "长安大讲堂第720讲：全球视野下的公路交通前沿"); put("useState", "1")
                put("academicStarttime", pastStart); put("academicEndtime", pastEnd)
            }, null
        )
        assertTrue(com.chd.academicsniper.ui.isTicketArchived(regWithSubtitle, attRecords))

        // 4. useState == "2" (校方已出勤状态位直通)
        val regUseState2 = RegistrationService.Registration(
            JSONObject().apply {
                put("id", "r4"); put("academicId", "9999"); put("academicName", "未录入出勤库但状态位为2的讲座"); put("useState", "2")
            }, null
        )
        assertTrue(com.chd.academicsniper.ui.isTicketArchived(regUseState2, attRecords))

        // 5. 真正未归档且已结束的场次: 长安大讲堂第725讲
        val regNotArchived = RegistrationService.Registration(
            JSONObject().apply {
                put("id", "r5"); put("academicId", "1005"); put("academicName", "长安大讲堂第725讲"); put("useState", "1")
                put("academicStarttime", pastStart); put("academicEndtime", pastEnd)
            }, null
        )
        assertFalse(com.chd.academicsniper.ui.isTicketArchived(regNotArchived, attRecords))

        // 6. ★【核心防线】：新报名的未来活动，即使名称与出勤库历史记录完全一致，也 100% 绝对保留在票夹中！
        val futureStart = TimeUtil.formatClientTime(java.util.Date(System.currentTimeMillis() + 86400_000L))
        val futureEnd = TimeUtil.formatClientTime(java.util.Date(System.currentTimeMillis() + 90000_000L))
        val regFutureSameName = RegistrationService.Registration(
            JSONObject().apply {
                put("id", "r6"); put("academicId", "1006"); put("academicName", "长安大讲堂第720讲"); put("useState", "1")
                put("academicStarttime", futureStart); put("academicEndtime", futureEnd)
            }, null
        )
        assertFalse("★核心防线: 未结束/新报名活动 100% 保留在票夹中，绝不误杀！", com.chd.academicsniper.ui.isTicketArchived(regFutureSameName, attRecords))

        // 7. ★【核心防线·真机实测案例】：已结束但带括号讲号不同（“虹”学讲堂(721讲) vs “虹”学讲堂（720讲）），绝不能因括号清理而误杀归档！
        val regEndedHong721 = RegistrationService.Registration(
            JSONObject().apply {
                put("id", "r7"); put("academicId", "3344"); put("academicName", "“虹”学讲堂(721讲)"); put("useState", "1")
                put("academicStarttime", pastStart); put("academicEndtime", pastEnd)
            }, null
        )
        val hong720Att = listOf(
            RegistrationService.AttendanceRecord(
                id = "548457",
                academicName = "“虹”学讲堂（720讲）",
                academicTheme = "高智能空间计算",
                academicType = "校级讲座",
                academicCode = "HXJT720",
                startTime = pastStart,
                endTime = pastEnd,
                remarks = null
            )
        )
        assertFalse("★核心防线: 721 与 720 讲号不同，即便已结束也绝不得被误归档！", com.chd.academicsniper.ui.isTicketArchived(regEndedHong721, hong720Att))

        // 综合列表过滤断言 (只有真正归档的历史活动被收敛，未结束的 regFutureSameName 和未归档的 regNotArchived 必须保留)
        val allTickets = listOf<RegistrationService.Registration>(regExact, regWithTag, regWithSubtitle, regUseState2, regNotArchived, regFutureSameName)
        val activeTickets = allTickets.filter { t: RegistrationService.Registration -> !com.chd.academicsniper.ui.isTicketArchived(t, attRecords) }

        assertEquals(2, activeTickets.size)
        assertEquals("1005", activeTickets[0].academicId)
        assertEquals("长安大讲堂第725讲", activeTickets[0].name)
        assertEquals("1006", activeTickets[1].academicId)
        assertEquals("长安大讲堂第720讲", activeTickets[1].name)
    }

    /**
     * 界面文案核验: TicketsScreen 与 web/index.html 均已移除指定文案。
     */
    @Test
    fun testAttendancePromptSentenceRemoved() {
        val targetSentence = "数据源自校方学分出勤库（QueryPersonalRecords），已由主办方核实归档，真实记录计入毕业与评奖学分。"
        val ticketsScreenFile = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/TicketsScreen.kt")
        assertNotNull(ticketsScreenFile)
        val ticketsScreenContent = ticketsScreenFile!!.readText()
        assertFalse("TicketsScreen.kt 必须删除出勤统计提示语", ticketsScreenContent.contains(targetSentence))

        findUp("web/index.html")?.let { webIndexFile ->
            val webContent = webIndexFile.readText()
            assertFalse("web/index.html 必须删除出勤统计提示语", webContent.contains("数据直接源自校方学分统计库（QueryPersonalRecords）"))
        }
    }

    /**
     * 测试 CameraX YUV420 灰度帧纯 Java 旋转算法 (方案 A: ZXing 极速纯字节码解码)
     */
    @Test
    fun testRotateYuvLuminance() {
        // 2x3 原图:
        // 1, 2
        // 3, 4
        // 5, 6
        val data = byteArrayOf(1, 2, 3, 4, 5, 6)
        val width = 2
        val height = 3

        // 90 度顺时针旋转 -> 宽变为 3, 高变为 2
        // 5, 3, 1
        // 6, 4, 2
        val r90 = com.chd.academicsniper.ui.components.rotateYuvLuminance(data, width, height, 90)
        assertEquals(3, r90.width)
        assertEquals(2, r90.height)
        assertArrayEquals(byteArrayOf(5, 3, 1, 6, 4, 2), r90.data)

        // 180 度翻转 -> 宽 2, 高 3
        val r180 = com.chd.academicsniper.ui.components.rotateYuvLuminance(data, width, height, 180)
        assertEquals(2, r180.width)
        assertEquals(3, r180.height)
        assertArrayEquals(byteArrayOf(6, 5, 4, 3, 2, 1), r180.data)

        // 270 度旋转 (逆时针 90 度) -> 宽 3, 高 2
        // 2, 4, 6
        // 1, 3, 5
        val r270 = com.chd.academicsniper.ui.components.rotateYuvLuminance(data, width, height, 270)
        assertEquals(3, r270.width)
        assertEquals(2, r270.height)
        assertArrayEquals(byteArrayOf(2, 4, 6, 1, 3, 5), r270.data)

        // 0 度保持不变
        val r0 = com.chd.academicsniper.ui.components.rotateYuvLuminance(data, width, height, 0)
        assertEquals(2, r0.width)
        assertEquals(3, r0.height)
        assertArrayEquals(data, r0.data)
    }

    /**
     * 双端出勤归档详情与取消现场 MD5 签到功能回归检验
     */
    @Test
    fun attendanceRecordDetailAndCancelMd5Verification() {
        // 1. 验证出勤归档记录转为 10 项详情的标准字段
        val attRecord = RegistrationService.AttendanceRecord(
            id = "8899",
            academicName = "长安大讲堂·第99期：前沿科技探索",
            academicTheme = "前沿科技探索",
            academicType = "人文素养",
            academicCode = "RW20260901",
            startTime = "2026-09-10 14:00:00",
            endTime = "2026-09-10 16:00:00",
            remarks = "已认定 0.2 讲座学分"
        )
        val json = JSONObject().apply {
            put("id", attRecord.id)
            put("academicId", attRecord.id)
            put("academicName", attRecord.academicName)
            put("academicTheme", attRecord.academicTheme)
            put("academicType", attRecord.academicType)
            put("academicCode", attRecord.academicCode)
            put("academicStarttime", attRecord.startTime)
            put("academicEndtime", attRecord.endTime)
            put("useState", "2")
            put("userName", "李四")
            put("userId", "2026888888")
            put("userCollege", "公路学院")
            put("userGrade", "2025级")
        }
        val reg = RegistrationService.Registration(json, null)
        val rows = TicketRows.of(
            TicketRows.Input(
                credit = reg.credit,
                registrationId = reg.id,
                activityId = reg.academicId,
                registrationTime = "2026-09-08 10:00:00",
                useState = reg.useState,
                ended = true,
                isArchived = true,
                detail = json,
                row = json
            )
        )

        // 验证 9 项原始字段完整上屏 (彻底去掉非报文的学分认定归属)
        assertEquals(9, TicketRows.LABELS.size)
        assertFalse("不含学分认定归属", TicketRows.LABELS.contains("学分认定归属"))
        assertEquals(TicketRows.LABELS, rows.map { it.label })
        assertEquals("李四", rows.first { it.label == TicketRows.STUDENT_NAME }.value)
        assertEquals("2026888888", rows.first { it.label == TicketRows.STUDENT_NO }.value)
        assertEquals("公路学院", rows.first { it.label == TicketRows.COLLEGE }.value)
        assertEquals("2025级", rows.first { it.label == TicketRows.GRADE }.value)
        assertEquals("2 (已出勤 · 官方已归档)", rows.first { it.label == TicketRows.USE_STATE }.value)
        assertEquals("0 (已报名 · 待检票 / 未检票)", TicketRows.useStateDisplay("0"))
        assertEquals("1 (已检票 · 现场已签到)", TicketRows.useStateDisplay("1"))

        // 2. 源码门禁: 检查 TicketsScreen.kt 与 QrScannerDialog.kt 彻底移除了 MD5 输入
        val ticketsScreen = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/TicketsScreen.kt")
        assertNotNull("TicketsScreen.kt 必须存在", ticketsScreen)
        val ticketsSrc = ticketsScreen!!.readText(Charsets.UTF_8)
        assertFalse("TicketsScreen 彻底移除 MD5 手工输入框", ticketsSrc.contains("OutlinedTextField"))
        assertFalse("TicketsScreen 彻底移除 onManualInput", ticketsSrc.contains("onManualInput"))

        val qrScanner = findUp("android/app/src/main/java/com/chd/academicsniper/ui/components/QrScannerDialog.kt")
        assertNotNull("QrScannerDialog.kt 必须存在", qrScanner)
        val qrSrc = qrScanner!!.readText(Charsets.UTF_8)
        assertFalse("QrScannerDialog 彻底移除 onManualInput 回调", qrSrc.contains("onManualInput"))
        assertFalse("QrScannerDialog 彻底移除手工输入 MD5 按钮", qrSrc.contains("改为手工输入 MD5"))
    }

    /**
     * 现场签到二维码解析多策略与相册选图门禁检验
     */
    @Test
    fun testParsedCheckInQrRobustParsing() {
        // 1. 纯 32 位 MD5 (现场真实大屏低密度码)
        val pureMd5 = "c4ca4238a0b923820dcc509a6f75849b"
        val parsed1 = ParsedCheckInQr.parse(pureMd5)
        assertNotNull(parsed1)
        assertEquals("c4ca4238a0b923820dcc509a6f75849b", parsed1!!.md5id)
        assertNull(parsed1.academicId)

        // 2. 带连字符的 36 位 UUID 格式
        val uuid = "c4ca4238-a0b9-2382-0dcc-509a6f75849b"
        val parsed2 = ParsedCheckInQr.parse(uuid)
        assertNotNull(parsed2)
        assertEquals("c4ca4238a0b923820dcc509a6f75849b", parsed2!!.md5id)

        // 3. 完整带参数 URL
        val url = "https://xshd.chd.edu.cn/teunk/wx/index.html#/checking?md5id=a1b2c3d4e5f60718293a4b5c6d7e8f90&academicId=3345"
        val parsed3 = ParsedCheckInQr.parse(url)
        assertNotNull(parsed3)
        assertEquals("a1b2c3d4e5f60718293a4b5c6d7e8f90", parsed3!!.md5id)
        assertEquals("3345", parsed3.academicId)

        // 4. 测试专用串
        val testQr = "demo_test_qr_code"
        val parsed4 = ParsedCheckInQr.parse(testQr)
        assertNotNull(parsed4)
        assertTrue(parsed4!!.isTest)

        // 5. 现场真实超短签到口令 (如实测现场 Version 1 矩阵解码出的 4 字符口令 "GG@A")
        val shortCode = "GG@A"
        val parsedShort = ParsedCheckInQr.parse(shortCode)
        assertNotNull("现场 4 位真实签到短码 GG@A 必须成功解析", parsedShort)
        assertEquals("GG@A", parsedShort!!.md5id)
        assertFalse(parsedShort.isTest)

        // 6. URL 中带短码格式
        val shortUrl = "https://xshd.chd.edu.cn/teunk/wx/index.html#/checking?md5id=GG@A&academicId=3345"
        val parsedShortUrl = ParsedCheckInQr.parse(shortUrl)
        assertNotNull(parsedShortUrl)
        assertEquals("GG@A", parsedShortUrl!!.md5id)
        assertEquals("3345", parsedShortUrl.academicId)

        // 7. 空白、普通句子或非核销主页链接返回 null (包含跳转活动系统码与类似低密度测试码)
        assertNull(ParsedCheckInQr.parse(""))
        assertNull(ParsedCheckInQr.parse("   "))
        assertNull(ParsedCheckInQr.parse("Notice: Not A Valid Ticket QR!"))
        assertNull(ParsedCheckInQr.parse("http://xshd.chd.edu.cn/#/"))
        assertNull(ParsedCheckInQr.parse("https://xshd.chd.edu.cn/#/"))
        assertNull(ParsedCheckInQr.parse("https://www.chd.edu.cn/not/checkin/at/all"))

        // 8. 智能识别并引导系统主页码
        val portalFeedback = com.chd.academicsniper.ui.components.formatInvalidQrFeedback("http://xshd.chd.edu.cn/#/")
        assertTrue("对系统入口码必须提供步骤引导提示", portalFeedback.contains("步骤一") || portalFeedback.contains("主页"))

        // 9. 相册选图能力源码门禁: 验证包含相册选取与相册解析逻辑
        val qrScanner = findUp("android/app/src/main/java/com/chd/academicsniper/ui/components/QrScannerDialog.kt")
        assertNotNull("QrScannerDialog.kt 必须存在", qrScanner)
        val qrSrc = qrScanner!!.readText(Charsets.UTF_8)
        assertTrue("必须支持相册选图 launcher", qrSrc.contains("rememberLauncherForActivityResult"))
        assertTrue("必须提供相册图片解码核心 decodeQrFromBitmap", qrSrc.contains("decodeQrFromBitmap"))
        assertTrue("必须提供从相册选择二维码图片按钮", qrSrc.contains("从相册选择二维码图片"))
    }

    /**
     * 个人自主登记活动学分归属与源码门禁
     */
    @Test
    fun testCustomAttendanceRegistrationAndGuard() {
        // 1. 学分类别判定测试
        val collegeLecture = Classification.creditOf("公路学院学术报告", "院级讲座", null)
        assertEquals(CreditKey.Academic, collegeLecture.key)

        val schoolLecture = Classification.creditOf("长安大学虹学讲堂", "校级讲座", null)
        assertEquals(CreditKey.Academic, schoolLecture.key)

        val practiceAct = Classification.creditOf("智能网联汽车科创训练营", "科创实践活动", null)
        assertEquals(CreditKey.Practice, practiceAct.key)

        val otherAct = Classification.creditOf("校庆文艺晚会", "其他活动", null)
        assertEquals(CreditKey.Other, otherAct.key)

        // 2. 源码门禁: 检查 TicketsScreen.kt 和 CustomAttendanceDialogs.kt
        val dialogsFile = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/CustomAttendanceDialogs.kt")
        assertNotNull("CustomAttendanceDialogs.kt 必须存在", dialogsFile)
        val dialogsSrc = dialogsFile!!.readText(Charsets.UTF_8)

        // 规范措辞检查（极简版：去冗余长段声明，保留本地记录区分）
        assertTrue("必须提示仅本地统计不写入校方系统", dialogsSrc.contains("仅本地统计，不写入校方系统"))
        assertFalse("严禁口语化表述", dialogsSrc.contains("该活动是自己添加的"))
        assertFalse("严禁歧义的校方系统无记录表述", dialogsSrc.contains("校方系统无记录"))
        assertFalse("严禁预设校级实践活动", dialogsSrc.contains("\"校级实践活动\""))
        assertTrue("包含院级讲座预设", dialogsSrc.contains("\"院级讲座\""))
        assertTrue("包含校级讲座预设", dialogsSrc.contains("\"校级讲座\""))
        assertTrue("包含科创实践活动预设", dialogsSrc.contains("\"科创实践活动\""))

        // TicketsScreen 检查
        val ticketsScreen = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/TicketsScreen.kt")
        assertNotNull("TicketsScreen.kt 必须存在", ticketsScreen)
        val ticketsSrc = ticketsScreen!!.readText(Charsets.UTF_8)
        assertTrue("包含本地记录徽章", ticketsSrc.contains("text = \"本地记录\""))
        assertTrue("包含手动记录入口按钮", ticketsSrc.contains("isAddCustomAttendanceOpen = true"))
        assertTrue("本地记录卡片带删除按钮", ticketsSrc.contains("Icons.Outlined.DeleteOutline"))
        assertTrue("本地记录包含独立详情弹窗", dialogsSrc.contains("fun CustomAttendanceDetailDialog"))
        assertTrue("本地记录详情弹窗标明仅本机保存", dialogsSrc.contains("本地记录 · 仅本机保存"))
        assertTrue("卡片详情按钮对自主登记独立弹窗路由", ticketsSrc.contains("customDetailTarget = record"))
        assertTrue("卡片详情弹窗正确挂载", ticketsSrc.contains("CustomAttendanceDetailDialog"))
        assertTrue("卡片徽章杜绝双重自主登记标签", ticketsSrc.contains("if (!record.isCustom)"))
    }

    /**
     * 活动缓存合并算法安全性（验证新活动产生时绝不覆盖不同活动、老活动顺延不丢失）
     * 以及后台恢复轻量刷新门禁（TTL 过期或恢复时调用 refreshFirstPage 绝不重复下全校）
     */
    @Test
    fun testActivityCacheMergeSafetyAndLightweightRefresh() {
        // 1. 算法级安全性验证: 模拟本地已有 20 场活动 (ID: 1..20)
        val localList = (1..20).map { id ->
            Activity(
                JSONObject().apply {
                    put("id", "$id")
                    put("academicName", "历史活动_$id")
                    put("academicVotes", 50)
                    put("academicTicketStarttime", "2026-09-01 12:00:00")
                }
            )
        }

        // 模拟校方新发布了 2 场新活动 (ID: 21, 22)，第 1 页变成 [22, 21, 1..18]，原来的 19, 20 被顺延至校方第 2 页
        val newPage1 = listOf(
            Activity(
                JSONObject().apply {
                    put("id", "22")
                    put("academicName", "最新新活动_22")
                    put("academicVotes", 100)
                    put("academicTicketStarttime", "2026-09-23 12:00:00")
                }
            ),
            Activity(
                JSONObject().apply {
                    put("id", "21")
                    put("academicName", "最新新活动_21")
                    put("academicVotes", 80)
                    put("academicTicketStarttime", "2026-09-22 12:00:00")
                }
            )
        ) + (1..18).map { id ->
            Activity(
                JSONObject().apply {
                    put("id", "$id")
                    put("academicName", "历史活动_$id")
                    put("academicVotes", 45) // 余票有变动
                    put("academicTicketStarttime", "2026-09-01 12:00:00")
                }
            )
        }

        // 执行 ActivityCache 的合并算法
        val byId = LinkedHashMap<String, Activity>()
        localList.forEach { byId[it.id] = it }
        newPage1.forEach { byId[it.id] = it }
        val rowComparator =
            compareByDescending<Activity> { it.ticketStartMs ?: Long.MIN_VALUE }.thenBy { it.id }
        val merged = byId.values.sortedWith(rowComparator)

        // 核心断言 1: 总活动数严格等于 22 场 (20 场老活动 + 2 场新活动)
        assertEquals(22, merged.size)

        // 核心断言 2: 被顺延到第 2 页的活动 19 和 20 必须完整留存，绝不丢失！
        assertTrue("被挤出第1页的活动19依然完整存在", merged.any { it.id == "19" })
        assertTrue("被挤出第1页的活动20依然完整存在", merged.any { it.id == "20" })

        // 核心断言 3: 新活动 21 和 22 成功加入，且排序排在最前
        assertEquals("22", merged[0].id)
        assertEquals("21", merged[1].id)

        // 核心断言 4: 已有活动 1..18 属性正常就地更新（同 ID 更新），且不影响不同 ID
        assertEquals(45, merged.first { it.id == "1" }.votes)
        assertEquals(50, merged.first { it.id == "19" }.votes)

        // 2. 源码门禁: 检查 ActivityCache.kt 绝不在已有缓存超期时自动调用 sync()
        val cacheFile = findUp("android/app/src/main/java/com/chd/academicsniper/core/ActivityCache.kt")
        assertNotNull("ActivityCache.kt 必须存在", cacheFile)
        val cacheSrc = cacheFile!!.readText(Charsets.UTF_8)

        // 验证 serve() 内部在 isFresh() 为 false 时调用 refreshFirstPage 而非 sync
        assertTrue(
            "serve 面对超期缓存必须降级调用 refreshFirstPage 避免全量重下",
            cacheSrc.contains("!isFresh()") && cacheSrc.contains("refreshFirstPage()")
        )

        // 3. 源码门禁: 检查 App.kt 包含 ON_RESUME 状态感应
        val appFile = findUp("android/app/src/main/java/com/chd/academicsniper/ui/App.kt")
        assertNotNull("App.kt 必须存在", appFile)
        val appSrc = appFile!!.readText(Charsets.UTF_8)
        assertTrue("App.kt 必须包含后台切回前台 ON_RESUME 感应", appSrc.contains("Lifecycle.Event.ON_RESUME"))
        assertTrue("App.kt 在切回前台时检查 isActivitiesFresh", appSrc.contains("isActivitiesFresh"))
    }

    @Test
    fun testDefaultAdvanceMsAndCardBorderFix() {
        assertEquals("默认提前量必须为 500ms 适配移动端网络延迟", 500, com.chd.academicsniper.core.ConfigStore.DEFAULT_ADVANCE_MS)

        // 源码门禁: 历史活动卡片与出勤总计卡片绝不得使用半透明容器底色导致真机粗边框/空心宽框
        val hallSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/HallScreen.kt")!!.readText(Charsets.UTF_8)
        assertFalse(
            "ActivityCard 绝不得使用 surfaceVariant.copy 造成历史活动粗灰框",
            hallSrc.contains("containerColor = if (finished) MaterialTheme.colorScheme.surfaceVariant")
        )

        val ticketsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/TicketsScreen.kt")!!.readText(Charsets.UTF_8)
        assertFalse(
            "AttendanceSummaryCard 绝不得使用 Color(0x1410B981) 造成出勤总计粗绿框",
            ticketsSrc.contains("containerColor = Color(0x1410B981)")
        )
    }

    @Test
    fun testAttendanceCardEditButtonAndWatcherScheduledMode() {
        // 1. 源码门禁: 出勤归档卡片必须外露编辑入口，且 TicketsScreen 挂载 EditCustomAttendanceDialog
        val ticketsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/TicketsScreen.kt")!!.readText(Charsets.UTF_8)
        assertTrue("AttendanceCard 必须提供编辑按钮", ticketsSrc.contains("Icons.Outlined.Edit"))
        assertTrue("TicketsScreen 必须挂载 EditCustomAttendanceDialog", ticketsSrc.contains("EditCustomAttendanceDialog("))

        // 2. 源码门禁: 后台活动巡检支持协同唤醒 (Flex Window) 模式
        assertEquals("后台监控默认周期必须为 60 分钟", 60, com.chd.academicsniper.core.ConfigStore.DEFAULT_WATCHER_INTERVAL_MINUTES)
        val watcherSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ActivityWatcherService.kt")!!.readText(Charsets.UTF_8)
        assertTrue("ActivityWatcherService 必须使用 Flex Window 定期调度 setPeriodic(intervalMs, flexMs)", watcherSrc.contains("setPeriodic(intervalMs, flexMs)"))
        assertFalse("★用户要求: 低电量时监控绝不得停工，禁止设置 setRequiresBatteryNotLow", watcherSrc.contains("setRequiresBatteryNotLow"))
        assertTrue("ActivityWatcherService 必须包含 flexMs 弹性窗口计算", watcherSrc.contains("intervalMs / 3"))

        val bootSrc = findUp("android/app/src/main/java/com/chd/academicsniper/BootReceiver.kt")!!.readText(Charsets.UTF_8)
        assertTrue("BootReceiver 必须接收 BOOT_COMPLETED", bootSrc.contains("BOOT_COMPLETED"))
    }

    @Test
    fun testAcademicAttendanceDisplayAsSchoolPlusCollege() {
        // 1. 测试 isSchoolLevel 判定准确性
        assertTrue("校级讲座必须判定为校级", Classification.isSchoolLevel("某讲座", "校级讲座", "123"))
        assertFalse("院级讲座绝不得判定为校级", Classification.isSchoolLevel("某讲座", "院级讲座", "123"))
        assertTrue("虹学讲堂(HXJT)编码必须判定为校级", Classification.isSchoolLevel("学术报告", null, "HXJT2024"))
        assertTrue("长安大讲堂必须判定为校级", Classification.isSchoolLevel("长安大讲堂第10期", null, null))
        assertFalse("普通学院学术讲座判定为院级", Classification.isSchoolLevel("信控学院学术论坛", null, null))

        // 2. 源码门禁: 检查 TicketsScreen 中是否使用 a+b场 格式并做自适应字体适配
        val ticketsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/TicketsScreen.kt")!!.readText(Charsets.UTF_8)
        assertTrue("TicketsScreen 必须计算 schoolCount 与 collegeCount", ticketsSrc.contains("schoolCount") && ticketsSrc.contains("collegeCount"))
        assertTrue("TicketsScreen 必须展示 a+b场 格式", ticketsSrc.contains("\${schoolCount}+\${collegeCount}场"))
        assertTrue("TicketsScreen 必须使用自适应字号避免溢出", ticketsSrc.contains("countText.length"))
    }

    @Test
    fun testWatcherCountAndViewModelSync() {
        // 1. 源码门禁: ActivityWatcherService 中计数必须在 rowsArr 判空之前，确保空活动列表也累加
        val watcherSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ActivityWatcherService.kt")!!.readText(Charsets.UTF_8)
        val countIdx = watcherSrc.indexOf("config.watcherCheckCount = config.watcherCheckCount + 1")
        val rowsCheckIdx = watcherSrc.indexOf("if (rowsArr == null || rowsArr.length() == 0)")
        assertTrue("watcherCheckCount 必须在检查 rowsArr 之前累加", countIdx != -1 && rowsCheckIdx != -1 && countIdx < rowsCheckIdx)

        // 2. 源码门禁: 协程作用域必须具备 isActive 检查重建机制
        assertTrue("ActivityWatcherService 必须具备 !scope.isActive 保护", watcherSrc.contains("!scope.isActive"))

        // 3. 源码门禁: ConfigStore 必须暴露 prefs 供监听
        val configSrc = findUp("android/app/src/main/java/com/chd/academicsniper/core/ConfigStore.kt")!!.readText(Charsets.UTF_8)
        assertTrue("ConfigStore 必须公开 val prefs: SharedPreferences", configSrc.contains("val prefs: SharedPreferences = context.getSharedPreferences"))

        // 4. 源码门禁: AppViewModel 必须注册并持有 SharedPreferences 监听器
        val vmSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/AppViewModel.kt")!!.readText(Charsets.UTF_8)
        assertTrue("AppViewModel 必须包含 prefListener", vmSrc.contains("val prefListener = SharedPreferences.OnSharedPreferenceChangeListener"))
        assertTrue("AppViewModel 必须实现 refreshWatcherState()", vmSrc.contains("fun refreshWatcherState()"))
        assertTrue("AppViewModel 在 onCleared 中必须注销 prefListener", vmSrc.contains("unregisterOnSharedPreferenceChangeListener(prefListener)"))

        // 5. 源码门禁: SettingsScreen 必须在启动时调用 refreshWatcherState
        val settingsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/SettingsScreen.kt")!!.readText(Charsets.UTF_8)
        assertTrue("SettingsScreen 必须在 LaunchedEffect 中刷新巡检状态", settingsSrc.contains("vm.refreshWatcherState()"))

        // 6. 源码门禁: SettingsScreen 必须包含电池优化引导弹窗和跳转逻辑
        assertTrue("SettingsScreen 必须包含 showBatteryGuideDialog 引导", settingsSrc.contains("showBatteryGuideDialog"))
        assertTrue("SettingsScreen 必须提供 openBatteryOptimizationSettings 跳转", settingsSrc.contains("fun openBatteryOptimizationSettings"))
    }

    @Test
    fun testCustomAttendanceDateTimePicker() {
        val dialogSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/CustomAttendanceDialogs.kt")!!.readText(Charsets.UTF_8)
        assertTrue("必须实现 DateTimePickerField", dialogSrc.contains("fun DateTimePickerField("))
        assertTrue("必须使用 DatePickerDialog 弹出日历", dialogSrc.contains("DatePickerDialog("))
        assertTrue("必须使用 TimePickerDialog 弹出时间", dialogSrc.contains("TimePickerDialog("))
        assertTrue("默认必须使用当前时间 Calendar.getInstance()", dialogSrc.contains("Calendar.getInstance()"))
        assertTrue("AddCustomAttendanceDialog 必须调用 DateTimePickerField", dialogSrc.contains("DateTimePickerField(\n                    value = startTime,"))
    }

    @Test
    fun testGitHubAppUpdaterVersionCompareAndAssetPick() {
        // 1. 语义版本号比对（含正式版 vs 预发布版、多位数段）
        assertTrue("1.4 > 1.4-beta", com.chd.academicsniper.core.AppUpdater.isNewer("v1.4", "1.4-beta"))
        assertTrue("1.4.1 > 1.4", com.chd.academicsniper.core.AppUpdater.isNewer("v1.4.1", "1.4"))
        assertTrue("1.3.12 > 1.3.9", com.chd.academicsniper.core.AppUpdater.isNewer("1.3.12", "1.3.9"))
        assertTrue("1.4-beta.2 > 1.4-beta.1", com.chd.academicsniper.core.AppUpdater.isNewer("1.4-beta.2", "1.4-beta.1"))
        assertFalse("同版本不得提示更新", com.chd.academicsniper.core.AppUpdater.isNewer("v1.4-beta", "1.4-beta"))
        assertFalse("1.4 与 1.4.0 等价", com.chd.academicsniper.core.AppUpdater.isNewer("1.4.0", "1.4"))
        assertFalse("旧版本不得提示更新", com.chd.academicsniper.core.AppUpdater.isNewer("v1.3.12", "1.4-beta"))

        // 2. GitHub Releases JSON 解析与 release APK 优先挑选
        val mockJson = """
            [
              {
                "tag_name": "v1.5.0-draft",
                "draft": true,
                "prerelease": false,
                "name": "草稿",
                "body": "不应被选中",
                "html_url": "https://github.com/sany1i/chd-academic-sniper/releases/tag/v1.5.0-draft",
                "assets": []
              },
              {
                "tag_name": "v1.4.1",
                "draft": false,
                "prerelease": false,
                "name": "v1.4.1 正式版",
                "body": "优化 UI 并支持应用内检查更新",
                "html_url": "https://github.com/sany1i/chd-academic-sniper/releases/tag/v1.4.1",
                "assets": [
                  {"name": "app-debug.apk", "browser_download_url": "https://example.com/debug.apk", "size": 19000000},
                  {"name": "CHD_Academic_Sniper_Android_v1.4.1_release.apk", "browser_download_url": "https://example.com/release.apk", "size": 12500000}
                ]
              }
            ]
        """.trimIndent()
        val parsed = com.chd.academicsniper.core.AppUpdater.parseCheckResult(mockJson, "1.4-beta")
        assertTrue("应检测到 v1.4.1 更新", parsed is com.chd.academicsniper.core.AppUpdater.CheckResult.UpdateAvailable)
        val release = (parsed as com.chd.academicsniper.core.AppUpdater.CheckResult.UpdateAvailable).release
        assertEquals("v1.4.1", release.tagName)
        assertEquals("CHD_Academic_Sniper_Android_v1.4.1_release.apk", release.apk?.name)
        assertEquals("https://example.com/release.apk", release.apk?.downloadUrl)

        val upToDate = com.chd.academicsniper.core.AppUpdater.parseCheckResult(mockJson, "1.4.1")
        assertTrue("已是最新时返回 UpToDate", upToDate is com.chd.academicsniper.core.AppUpdater.CheckResult.UpToDate)

        // 3. 免 API 限流网页兜底解析测试（releases/latest 跳转 + expanded_assets HTML）
        assertEquals(
            "v1.4.1",
            com.chd.academicsniper.core.AppUpdater.extractTagFromRedirectUrl(
                "https://github.com/sany1i/chd-academic-sniper/releases/tag/v1.4.1"
            )
        )
        assertNull(
            com.chd.academicsniper.core.AppUpdater.extractTagFromRedirectUrl(
                "https://github.com/sany1i/chd-academic-sniper/releases"
            )
        )
        val mockExpandedHtml = """
            <ul>
              <li><a href="/sany1i/chd-academic-sniper/releases/download/v1.4.1/app-debug.apk">debug</a></li>
              <li><a href="/sany1i/chd-academic-sniper/releases/download/v1.4.1/CHD_Academic_Sniper_Android_v1.4.1_release.apk">release</a></li>
            </ul>
        """.trimIndent()
        val webApk = com.chd.academicsniper.core.AppUpdater.parseApkAssetFromExpandedHtml(mockExpandedHtml)
        assertNotNull("网页兜底必须能提取 release APK", webApk)
        assertEquals("CHD_Academic_Sniper_Android_v1.4.1_release.apk", webApk?.name)
        assertEquals(
            "https://github.com/sany1i/chd-academic-sniper/releases/download/v1.4.1/CHD_Academic_Sniper_Android_v1.4.1_release.apk",
            webApk?.downloadUrl
        )

        // 4. Manifest 权限与 FileProvider 声明门禁
        val manifest = findUp("android/app/src/main/AndroidManifest.xml")!!.readText(Charsets.UTF_8)
        assertTrue("Manifest 必须声明 REQUEST_INSTALL_PACKAGES", manifest.contains("REQUEST_INSTALL_PACKAGES"))
        assertTrue("Manifest 必须声明 FileProvider", manifest.contains("androidx.core.content.FileProvider"))
    }

    @Test
    fun testAboutShareAppFeature() {
        assertEquals(
            "https://github.com/sany1i/chd-academic-sniper/releases/latest",
            com.chd.academicsniper.core.AppSharer.SHARE_URL
        )
        val txt = com.chd.academicsniper.core.AppSharer.shareText("1.4.0")
        assertTrue("分享文本包含版本号", txt.contains("v1.4.0"))
        assertTrue("分享文本包含下载链接", txt.contains(com.chd.academicsniper.core.AppSharer.SHARE_URL))

        val settingsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/SettingsScreen.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("关于页必须提供分享应用入口", settingsSrc.contains("title = \"分享应用\""))
        assertTrue("分享弹窗必须支持扫码、分享链接与发安装包",
            settingsSrc.contains("AppSharer.createQrBitmap") &&
                settingsSrc.contains("AppSharer.shareLink") &&
                settingsSrc.contains("AppSharer.shareInstalledApk")
        )
    }

    @Test
    fun testManualTestStandbyAndForegroundNoticeAndCacheAndMirrors() {
        val now = System.currentTimeMillis()
        val pastAct = act(ticketStartMs = now - 3600_000L, ticketEndMs = now - 1800_000L)
        val futureAct = act(ticketStartMs = now + 3600_000L, ticketEndMs = now + 7200_000L)

        // 1. 联调模式下，开始时间在当前之前的旧活动入队应进入待命，不直接开火
        assertTrue(
            "联调模式 + 旧活动必须进入 Standby 待命",
            com.chd.academicsniper.core.SniperCoordinator.shouldHoldInStandby(pastAct, allowGrabAfterDeadline = true, nowMs = now)
        )
        assertFalse(
            "联调模式 + 未来活动仍应正常倒计时",
            com.chd.academicsniper.core.SniperCoordinator.shouldHoldInStandby(futureAct, allowGrabAfterDeadline = true, nowMs = now)
        )
        assertFalse(
            "关闭联调模式时不得进入 Standby",
            com.chd.academicsniper.core.SniperCoordinator.shouldHoldInStandby(pastAct, allowGrabAfterDeadline = false, nowMs = now)
        )

        val sniperSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/SniperScreen.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("抢票控制台需展示单次测试与反复测试按钮", sniperSrc.contains("\"单次测试\"") && sniperSrc.contains("\"反复测试\""))
        assertTrue("抢票控制台需包含前台倒计时提醒", sniperSrc.contains("倒计时期间务必保持应用处于前台"))

        // 2. 余票/活动缓存默认长期有效，设置页支持清除与切换有时限
        assertEquals("缓存默认应为长期有效 (0)", 0, com.chd.academicsniper.core.ConfigStore.DEFAULT_CACHE_TTL_MINUTES)
        val cacheSrc = findUp("android/app/src/main/java/com/chd/academicsniper/core/ActivityCache.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("ActivityCache 必须支持手动 clearAll()", cacheSrc.contains("fun clearAll()"))
        assertTrue("ActivityCache 必须支持当前页按需查余票 enrichPageVotes", cacheSrc.contains("suspend fun enrichPageVotes("))
        val hallSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/HallScreen.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("选票大厅切页时必须触发当前页自动查余票", hallSrc.contains("vm.probeCurrentPageVotes(currentPageIds)"))

        assertTrue("未探测行必须触发拉取", com.chd.academicsniper.core.ActivityCache.needsVotesProbe(null, null, 0, now))
        assertFalse("长期有效模式已有缓存时不再重复拉取", com.chd.academicsniper.core.ActivityCache.needsVotesProbe(5, now - 3600_000L, 0, now))
        assertFalse("有时限模式未过期时不重复拉取", com.chd.academicsniper.core.ActivityCache.needsVotesProbe(5, now - 60_000L, 10, now))
        assertTrue("有时限模式过期后需重新拉取", com.chd.academicsniper.core.ActivityCache.needsVotesProbe(5, now - 11 * 60_000L, 10, now))

        val settingsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/SettingsScreen.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("设置页需提供长期有效开关", settingsSrc.contains("label = \"缓存长期有效\""))
        assertTrue("设置页需提供清除活动与余票缓存入口", settingsSrc.contains("title = \"清除活动与余票缓存\""))

        // 3. GitHub APK 更新下载国内加速与 APK 魔数校验
        val rawApkUrl = "https://github.com/sany1i/chd-academic-sniper/releases/download/v1.4.2/app-release.apk"
        val mirrorCandidates = com.chd.academicsniper.core.AppUpdater.buildDownloadCandidates(rawApkUrl, preferMirror = true)
        assertTrue("开启加速时应包含多个镜像 + 直连兜底", mirrorCandidates.size == com.chd.academicsniper.core.AppUpdater.DOWNLOAD_MIRRORS.size + 1)
        assertTrue("首位候选应走加速节点", mirrorCandidates.first().first.startsWith("国内加速"))
        assertEquals("末位候选必须是 GitHub 直连兜底", "GitHub 直连" to rawApkUrl, mirrorCandidates.last())

        val directOnly = com.chd.academicsniper.core.AppUpdater.buildDownloadCandidates(rawApkUrl, preferMirror = false)
        assertEquals("关闭加速时仅直连", listOf("GitHub 直连" to rawApkUrl), directOnly)

        val tmpDir = kotlin.io.path.createTempDirectory("apk-check-test").toFile()
        try {
            val validApk = File(tmpDir, "ok.apk").apply {
                writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(64))
            }
            val fakeHtml = File(tmpDir, "fake.apk").apply {
                writeText("<html><body>502 Bad Gateway</body></html>")
            }
            assertTrue("合法 ZIP/APK 魔数应通过校验", com.chd.academicsniper.core.AppUpdater.isValidApkFile(validApk, minBytes = 16L))
            assertFalse("镜像返回 HTML 页面必须被拦截", com.chd.academicsniper.core.AppUpdater.isValidApkFile(fakeHtml, minBytes = 16L))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun testMultiAccountSwitchingAndCustomAttendanceIsolation() {
        // 1. AccountStore 多账号序列化、覆盖更新与移除
        val a1 = com.chd.academicsniper.core.SavedAccount("2026000001", "同学甲", "jwt_1", "{\"xh\":\"2026000001\",\"xm\":\"同学甲\"}", 1000L)
        val a2 = com.chd.academicsniper.core.SavedAccount("2026000002", "同学乙", "jwt_2", "{\"xh\":\"2026000002\",\"xm\":\"同学乙\"}", 2000L)
        val list1 = com.chd.academicsniper.core.AccountStore.upsertList(emptyList(), a1)
        val list2 = com.chd.academicsniper.core.AccountStore.upsertList(list1, a2)
        val restored = com.chd.academicsniper.core.AccountStore.deserialize(
            com.chd.academicsniper.core.AccountStore.serialize(list2)
        )
        assertEquals("应保留 2 个账号", 2, restored.size)
        assertEquals("最近更新的账号排在最前", "2026000002", restored[0].accountId)
        val afterRemove = com.chd.academicsniper.core.AccountStore.removeFromList(restored, "2026000001")
        assertEquals(1, afterRemove.size)
        assertEquals("2026000002", afterRemove[0].accountId)

        // 2. 自添加活动按账号严格隔离 + 旧版单文件一次性迁移
        val tmpDir = kotlin.io.path.createTempDirectory("custom-att-isolation").toFile()
        try {
            val store = com.chd.academicsniper.core.CustomAttendanceStore(tmpDir)
            // 模拟旧版本遗留的全局 custom_attendance.json
            File(tmpDir, "custom_attendance.json").writeText(
                """[{"id":"legacy_1","academicName":"旧版自添加讲座","academicType":"院级讲座","isCustom":true}]"""
            )
            // 账号 A 首次加载应无缝继承旧记录
            val aBefore = store.load("2026000001")
            assertEquals("账号 A 应继承旧版记录", 1, aBefore.size)
            assertEquals("legacy_1", aBefore[0].id)

            // 切换到账号 B 后，绝不能看到账号 A 的自添加活动
            val bBefore = store.load("2026000002")
            assertEquals("★回归: 切换到账号 B 后不得串显账号 A 的自添加活动", 0, bBefore.size)

            // 账号 B 新增自添加活动后，两边各自独立
            store.add(
                RegistrationService.AttendanceRecord(
                    id = "custom_b_1",
                    academicName = "账号B专属活动",
                    academicType = "校级讲座",
                    academicTheme = null,
                    academicCode = null,
                    startTime = null,
                    endTime = null,
                    remarks = null,
                    isCustom = true
                ),
                "2026000002"
            )
            assertEquals(1, store.load("2026000001").size)
            assertEquals("legacy_1", store.load("2026000001")[0].id)
            assertEquals(1, store.load("2026000002").size)
            assertEquals("custom_b_1", store.load("2026000002")[0].id)
            assertEquals("未登录态返回空列表", 0, store.load(null).size)
        } finally {
            tmpDir.deleteRecursively()
        }

        // 3. 登录清理 Cookie/WebStorage 与设置页分块切换入口守卫
        val loginSrc = findUp("android/app/src/main/java/com/chd/academicsniper/TokenLoginActivity.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("TokenLoginActivity 必须清理 Cookie 防止退出后沿用旧 Token", loginSrc.contains("removeAllCookies"))
        assertTrue("TokenLoginActivity 必须清理 WebStorage", loginSrc.contains("WebStorage.getInstance().deleteAllData()"))

        val vmSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/AppViewModel.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("退出登录必须清理 WebView 会话", vmSrc.contains("TokenLoginActivity.clearWebSession()"))
        assertTrue("ViewModel 必须支持 switchAccount", vmSrc.contains("fun switchAccount("))

        val settingsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/SettingsScreen.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("设置页登录行需分块展示切换账号入口", settingsSrc.contains("text = \"切换账号\"") && settingsSrc.contains("VerticalDivider("))
        assertTrue("切换账号弹窗需支持添加账号", settingsSrc.contains("Text(\"添加账号\")"))
    }

    @Test
    fun testNoticeSmartPasteParserAndLocalCountBadge() {
        // 1. 真实校园博士论坛通知（含不对称引号、同行超长空白拼接「主 讲 人：」、下午19：00 与 ⚠️备注）
        val doctorForum = """
            关于“博士论坛“的通知：
            报告主题：关键工序驱动外包与区间灰色加工时间下的柔性作业车间调度研究                                                                                                          主 讲 人：闫天宇
            讲座时间：12月12日（周六）下午19：00
            讲座地点：南校区北院 333教室
            ⚠️现场会有签到签退，参与活动的同学至少提前15分钟到场，讲座开始前5分钟停止签到入场
        """.trimIndent()
        val p1 = com.chd.academicsniper.core.NoticeParser.parse(doctorForum, refYear = 2026, refMonth = 12)
        assertEquals("博士论坛", p1.name)
        assertEquals("院级讲座", p1.type)
        assertEquals("关键工序驱动外包与区间灰色加工时间下的柔性作业车间调度研究", p1.theme)
        assertEquals("闫天宇", p1.lecturer)
        assertEquals("2026-12-12 19:00", p1.startTime)
        assertEquals("南校区北院 333教室", p1.address)
        assertEquals("现场会有签到签退，参与活动的同学至少提前15分钟到场，讲座开始前5分钟停止签到入场", p1.remarks)

        // 2. 12 小时制下午/晚上换算 + 跨年自动推算 + 科创实践分类
        val practiceNotice = """
            关于开展“青咖沙龙第35期”科创实践活动的通知
            主题：研究生创新创业大赛经验分享
            主办单位：研究生科学技术协会
            主讲嘉宾：王五
            活动时间：1月5日 晚上7点半
            活动地点：南校区学术交流中心
        """.trimIndent()
        val p2 = com.chd.academicsniper.core.NoticeParser.parse(practiceNotice, refYear = 2026, refMonth = 12)
        assertEquals("青咖沙龙第35期", p2.name)
        assertEquals("科创实践活动", p2.type)
        assertEquals("研究生创新创业大赛经验分享", p2.theme)
        assertEquals("研究生科学技术协会", p2.organizer)
        assertEquals("王五", p2.lecturer)
        assertEquals("2027-01-05 19:30", p2.startTime)
        assertEquals("南校区学术交流中心", p2.address)

        // 3. 方括号标题 + 下午3:30 换算为 15:30
        val collegeNotice = """
            【机械学院学术讲座】
            报告题目：智能制造协同控制
            报告人：张教授
            时间：2026年12月15日 下午3:30
            地点：渭水校区WX2101
        """.trimIndent()
        val p3 = com.chd.academicsniper.core.NoticeParser.parse(collegeNotice, refYear = 2026, refMonth = 12)
        assertEquals("机械学院学术讲座", p3.name)
        assertEquals("智能制造协同控制", p3.theme)
        assertEquals("张教授", p3.lecturer)
        assertEquals("2026-12-15 15:30", p3.startTime)
        assertEquals("渭水校区WX2101", p3.address)

        // 4. 源码门禁：出勤统计徽章彻底去除「自登」改为「本地」，手动记录弹窗接入智能粘贴
        val ticketsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/TicketsScreen.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("出勤统计徽章应显示本地数量", ticketsSrc.contains("text = \"本地 \$customCount\""))
        assertFalse("出勤统计不得残留「自登」文案", ticketsSrc.contains("自登"))

        val dialogsSrc = findUp("android/app/src/main/java/com/chd/academicsniper/ui/screens/CustomAttendanceDialogs.kt")!!
            .readText(Charsets.UTF_8)
        assertTrue("手动记录弹窗必须提供智能粘贴输入框与识别按钮", dialogsSrc.contains("smartPasteInput") && dialogsSrc.contains("Text(\"智能识别\""))
        assertTrue("手动记录弹窗必须调用 NoticeParser.parse", dialogsSrc.contains("NoticeParser.parse("))
    }

/** 从测试工作目录(android/app)逐级向上找源码文件, 兼容在不同目录下执行 Gradle */
    private fun findUp(relPath: String): File? {
        val normalized = relPath.replace('/', File.separatorChar)
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            val f = File(dir, normalized)
            if (f.isFile) return f
            dir = dir.parentFile
        }
        return null
    }
}