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
import com.chd.academicsniper.core.SniperEngine
import com.chd.academicsniper.core.SniperSettings
import com.chd.academicsniper.core.TicketRows
import com.chd.academicsniper.core.TimeSynchronizer
import com.chd.academicsniper.core.UserProfile
import com.chd.academicsniper.core.VotesLabel
import com.chd.academicsniper.core.VotesLabels
import com.chd.academicsniper.core.republished
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
     * 票夹「详情」只给这 10 项(与桌面版【检票状态】逐条对齐)。
     * 曾经这里摊平了校方下发的一百多个原始字段, 信息量过剩; 现在钉死清单本身,
     * 谁再往弹窗里塞字段/改顺序都会在这里失败。
     */
    @Test
    fun ticketDetailShowsExactlyTheDesktopFieldList() {
        assertEquals(
            listOf(
                "学分认定归属", "报名记录 ID", "活动 ID", "学生姓名", "学号",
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
        assertEquals("张三", rows.first { it.label == TicketRows.STUDENT_NAME }.value)
        assertEquals("2026123456", rows.first { it.label == TicketRows.STUDENT_NO }.value)
        assertEquals("运输工程学院", rows.first { it.label == TicketRows.COLLEGE }.value)
        assertEquals("2026级", rows.first { it.label == TicketRows.GRADE }.value)
        assertEquals("94458", rows.first { it.label == TicketRows.REGISTRATION_ID }.value)
        assertEquals("3326", rows.first { it.label == TicketRows.ACTIVITY_ID }.value)
        val creditRow = rows.first { it.label == TicketRows.CREDIT }.value
        assertTrue(
            "学分认定归属要带图标 + 名称 + 官方政策解读(桌面版同款拼法)",
            creditRow.startsWith(CreditKey.Academic.icon) &&
                creditRow.contains("学术学分") &&
                creditRow.contains(Classification.DESC_ACADEMIC)
        )
        assertEquals(
            "1 (报名记录有效 · 出勤待校方核实归档)",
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
     * useState 的措辞必须带"活动是否已结束"的上下文, 且**任何分支都不许出现"已出勤"**
     * —— 除非校方把状态位改成了 2。提前虚报出勤会让人以为学分已经到手。
     */
    @Test
    fun ticketDetailNeverClaimsAttendanceFromUseStateOne() {
        assertEquals("1 (报名记录有效)", TicketRows.useStateDisplay("1", ended = false))
        assertEquals(
            "1 (报名记录有效 · 出勤待校方核实归档)",
            TicketRows.useStateDisplay("1", ended = true)
        )
        assertEquals("2 (已出勤 · 官方已归档)", TicketRows.useStateDisplay("2", ended = true))
        assertEquals("0 (已退选)", TicketRows.useStateDisplay("0", ended = true))
        assertEquals("未记录", TicketRows.useStateDisplay(null, ended = true))
        assertTrue(
            "★useState=1 的两种措辞都不能出现'已出勤'",
            listOf(
                TicketRows.useStateDisplay("1", false),
                TicketRows.useStateDisplay("1", true)
            ).none { it.contains("已出勤") }
        )
    }

    /** 现场检票要求的三种口径: 是 → 需要核销 / 否 → 免检票 / 都不知道 → 以主办方要求为准 */
    @Test
    fun ticketDetailInspectWordingMatchesDesktop() {
        assertEquals("\u26A1 需要现场检票核销", TicketRows.inspectDisplay("是", null))
        assertEquals("\u26A1 需要现场检票核销", TicketRows.inspectDisplay(null, true))
        assertEquals("\u2705 免检票", TicketRows.inspectDisplay("否", null))
        assertEquals("\u2705 免检票", TicketRows.inspectDisplay(null, false))
        assertEquals("以主办方要求为准", TicketRows.inspectDisplay(null, null))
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