package com.chd.academicsniper.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** 一次接口调用的结果 */
class ApiResponse(
    val status: Int,
    val dateHeader: String?,
    val text: String
) {
    val json: JSONObject? by lazy { runCatching { JSONObject(text) }.getOrNull() }
    fun code(): Int? = json?.opt("code")?.let { (it as? Number)?.toInt() ?: it.toString().toIntOrNull() }
    fun msg(): String = json?.optString("msg").orEmpty()
}

/** 带可读中文说明的网络异常 */
class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 校方接口的能力契约。
 *
 * 单独抽出接口的目的只有一个: **可测**。
 * 抢票引擎、时钟对齐、活动缓存都以本接口为依赖, 单测里可以塞一个
 * 只记录调用次数、返回预设响应的假实现, 从而在 JVM 上毫秒级跑完
 * "终局失败要停止重试""窗口截止要收手"这类关键行为 ——
 * 桌面版那 41 个回归测试正是这样写的, 移植后同样不需要真机。
 */
interface ActivityApi {
    val token: String
    fun setToken(raw: String?)

    suspend fun getServerDate(): Pair<Long?, Long>
    suspend fun ping(): Triple<Long?, Long, Int>

    suspend fun getActivityList(lx: String = "", pageNum: Int = 1, pageSize: Int = 20): ApiResponse
    suspend fun getActivityDetail(id: String): ApiResponse
    suspend fun getUserAcademic(academicId: String = ""): ApiResponse

    suspend fun submitRegistration(
        academicId: String,
        userId: String,
        userName: String,
        userCollege: String,
        userGrade: String,
        registrationTime: String? = null,
        useState: String = "0"
    ): ApiResponse

    suspend fun queryMyRegistrations(): ApiResponse
    suspend fun queryRegistrationDetail(registrationId: String): JSONObject?
    suspend fun refundRegistration(registrationId: String): ApiResponse
    suspend fun queryPersonalRecords(): ApiResponse
    suspend fun checkInTicket(md5id: String, academicId: String? = null): ApiResponse
}

/**
 * 校方接口客户端 —— 与桌面版 src/api.js 逐条对齐。
 *
 * 实现取舍:
 *   · 用 JDK 自带的 HttpURLConnection, 不引入 OkHttp/Retrofit。
 *     请求量与并发都很小(峰值是抢票时的 5~8 并发短请求), 原生栈完全够用,
 *     而且与桌面版"零第三方依赖"的取向一致, 少一整类版本兼容风险。
 *   · **不移植**桌面版 api.js 开头那句 NODE_TLS_REJECT_UNAUTHORIZED='0'(全局关闭证书校验)。
 *     那是一处安全坏味道; 校方证书是正规证书, 正常无需关闭校验。
 */
class ChdApi(private val config: ConfigStore) : ActivityApi {

    companion object {
        /**
         * 校方微应用以微信内置浏览器为客户端, 实测对 User-Agent 有区分对待,
         * 因此这里照搬桌面版硬编码的微信 iPhone UA —— 换成普通 UA 可能被拒绝或被降级。
         */
        const val WECHAT_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) AppleWebKit/605.1.15 " +
                "Mobile/15E148 MicroMessenger/8.0.38"

        const val DEFAULT_TIMEOUT_MS = 6000
        const val PING_TIMEOUT_MS = 8000

        /**
         * HTTP Date 头的「秒截断」补偿量。
         *
         * 按 RFC 7231, Date 头是 IMF-fixdate, **只有秒精度** —— 服务器时钟被向下截断到整秒。
         * 实测 24 次采样确认: delta = (Date头 - 本机中点) 的小数部分在 [0,1000) 上近似均匀分布,
         * 均值 488.8ms、标准差 280.6ms(理论值 500 / 289 = 1000/√12)。
         *
         * 若不补偿, clockOffset 会系统性偏小约 500ms → 倒计时把目标时刻算晚 →
         * 引擎晚开火约 0.5 秒。对毫秒级抢票这是实打实的损失。
         */
        const val DATE_TRUNCATION_COMPENSATION_MS = 500L
    }

    override val token: String get() = config.token
    val baseUrl: String get() = config.baseUrl.trimEnd('/')

    /**
     * 从任意文本里提取 JWT。
     * 用户从微信复制来的往往是整条链接(带一堆参数), 因此与桌面版一致:
     * 先尝试用正则抠出 JWT, 抠不到就当作裸 Token 使用。
     */
    fun sanitizeToken(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val cleaned = raw.trim().trim('"', '\'', '\\').trim()
        val m = Regex("eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+").find(cleaned)
        return m?.value ?: cleaned
    }

    override fun setToken(raw: String?) {
        config.token = sanitizeToken(raw)
    }

    // ---------------- 底层请求 ----------------

    suspend fun request(
        endpoint: String,
        method: String = "POST",
        form: Map<String, String>? = null,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS
    ): ApiResponse = withContext(Dispatchers.IO) {
        val url = if (endpoint.startsWith("http")) endpoint else baseUrl + endpoint
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", WECHAT_UA)
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                if (token.isNotEmpty()) setRequestProperty("Authorization", token)
            }

            if (form != null && method != "GET" && method != "HEAD") {
                conn.doOutput = true
                val body = form.entries.joinToString("&") { (k, v) ->
                    "${enc(k)}=${enc(v)}"
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }

            val status = conn.responseCode
            val dateHeader = conn.getHeaderField("Date")

            // 4xx/5xx 也要把响应体读出来: 校方经常用 HTTP 200 + 业务码,
            // 但真出错时也会给 4xx, 丢掉报文会失去排查线索。
            val stream = runCatching { conn.inputStream }.getOrNull()
                ?: runCatching { conn.errorStream }.getOrNull()
            val text = stream?.let { s ->
                BufferedReader(s.reader(Charsets.UTF_8)).use { it.readText() }
            } ?: ""

            ApiResponse(status, dateHeader, text)
        } catch (e: SocketTimeoutException) {
            throw ApiException(
                "连接校方接口超时(${timeoutMs}ms)！校方服务器公网可直连(无需校园网/VPN)，" +
                    "请检查网络、代理或加速器设置，或确认服务器当前可达。",
                e
            )
        } catch (e: UnknownHostException) {
            throw ApiException(
                "无法解析校方服务器域名：请检查网络与 DNS 设置（校外直连即可，无需校园网/VPN）。",
                e
            )
        } catch (e: SSLException) {
            throw ApiException(
                "与校方服务器的安全连接失败：请确认接口地址为 https 且系统时间正确。",
                e
            )
        } catch (e: java.net.ConnectException) {
            throw ApiException(
                "校方服务器拒绝连接：请检查网络与代理设置（公网可直连，无需校园网/VPN），" +
                    "或确认接口地址是否配置正确。",
                e
            )
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("网络请求失败：${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // ---------------- 业务接口 ----------------

    /** 服务器时间头 + RTT, 用于时钟对齐。serverTime 已补偿半个 RTT 与 Date 头的秒截断 */
    override suspend fun getServerDate(): Pair<Long?, Long> {
        val start = System.currentTimeMillis()
        val res = request("/project/academic/getlist?lx=&pageNum=1&pageSize=1")
        val rtt = System.currentTimeMillis() - start
        val serverMs = res.dateHeader?.let { parseHttpDate(it) }
        return (serverMs?.let { it + rtt / 2 + DATE_TRUNCATION_COMPENSATION_MS }) to rtt
    }

    /**
     * 纯连通性探测("测试连接"): 只请求服务根路径, 不拉任何活动数据。
     * HEAD 失败则回退 GET, 只要拿到 HTTP 响应就算可达。
     */
    override suspend fun ping(): Triple<Long?, Long, Int> {
        var last: ApiException? = null
        for (m in listOf("HEAD", "GET")) {
            try {
                val start = System.currentTimeMillis()
                val res = request("/", method = m, timeoutMs = PING_TIMEOUT_MS)
                val rtt = System.currentTimeMillis() - start
                val serverMs = res.dateHeader?.let { parseHttpDate(it) }
                return Triple(serverMs?.let { it + rtt / 2 + DATE_TRUNCATION_COMPENSATION_MS }, rtt, res.status)
            } catch (e: ApiException) {
                last = e
            }
        }
        throw last ?: ApiException("连接校方服务器失败")
    }

    /** 活动列表。lx: "" 全部 / "院级讲座" / "校级讲座" / "校级实践活动" */
    override suspend fun getActivityList(lx: String, pageNum: Int, pageSize: Int): ApiResponse =
        request("/project/academic/getlist?lx=${enc(lx)}&pageNum=$pageNum&pageSize=$pageSize")

    /** 单场活动详情(含实时余票 academicVotes) */
    override suspend fun getActivityDetail(id: String): ApiResponse =
        request("/project/academic/get?id=${enc(id)}")

    /** 学生学籍档案 */
    override suspend fun getUserAcademic(academicId: String): ApiResponse =
        request(
            "/project/academic/getUserAcademic",
            form = mapOf("token" to token, "academicid" to academicId)
        )

    /**
     * 提交报名抢票。
     * registrationTime 由调用方传入(引擎在开火瞬间生成), 保证与服务器时间语义一致。
     */
    override suspend fun submitRegistration(
        academicId: String,
        userId: String,
        userName: String,
        userCollege: String,
        userGrade: String,
        registrationTime: String?,
        useState: String
    ): ApiResponse = request(
        "/project/academicregistration/add",
        form = mapOf(
            "academicId" to academicId,
            "userId" to userId,
            "userName" to userName,
            "userCollege" to userCollege,
            "userGrade" to userGrade,
            "registrationTime" to (registrationTime ?: TimeUtil.formatClientTime()),
            "useState" to useState,
            "token" to token
        )
    )

    /** 我的报名记录(只读) */
    override suspend fun queryMyRegistrations(): ApiResponse =
        request("/project/academicregistration/querysignup", form = mapOf("token" to token))

    /**
     * 单条报名详情(只读)。
     * 校方返回形如 { code, msg, data: { data:{...}, ChdAcademicRegistration:{...}, ChdAcademic:{...} } },
     * 这里只取"报名记录"本体, 不把整份活动详情(含主讲人简介/联系电话)带出来。
     */
    override suspend fun queryRegistrationDetail(registrationId: String): JSONObject? {
        val res = request(
            "/project/academicregistration/ybmxq",
            form = mapOf("token" to token, "id" to registrationId)
        )
        val payload = res.json?.optJSONObject("data") ?: return null
        payload.optJSONObject("ChdAcademicRegistration")?.let { return it }
        val inner = payload.optJSONObject("data") ?: payload
        return inner.optJSONObject("ChdAcademicRegistration") ?: inner
    }

    /** 退票 */
    override suspend fun refundRegistration(registrationId: String): ApiResponse =
        request("/project/academicregistration/refundupdate", form = mapOf("id" to registrationId))

    /** 学分出勤归档库查询 */
    override suspend fun queryPersonalRecords(): ApiResponse =
        request("/Statisticscontroller/QueryPersonalRecords", form = mapOf("token" to token))

    /**
     * 现场检票打卡核销。
     * @param md5id 现场扫描或输入的签到 MD5 码
     * @param academicId 可选活动 ID；若提供则调用 checkingupdate，若无则调用 checkingUpdateIndex
     */
    override suspend fun checkInTicket(md5id: String, academicId: String?): ApiResponse =
        if (!academicId.isNullOrBlank()) {
            request(
                "/project/academicregistration/checkingupdate",
                form = mapOf("md5id" to md5id, "academicId" to academicId, "token" to token)
            )
        } else {
            request(
                "/project/academicregistration/checkingUpdateIndex",
                form = mapOf("md5id" to md5id, "token" to token)
            )
        }

    /** 解析 HTTP Date 头(RFC 1123) */
    private fun parseHttpDate(raw: String): Long? = try {
        java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
            .parse(raw)?.time
    } catch (_: Exception) {
        null
    }
}