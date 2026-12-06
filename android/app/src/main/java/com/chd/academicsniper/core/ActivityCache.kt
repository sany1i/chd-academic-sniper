package com.chd.academicsniper.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 活动列表持久缓存与智能同步 —— 对应桌面版 src/activityCache.js。
 *
 * 这个模块存在的唯一理由是**省流量**: 桌面版实测"全量 = 23 次列表请求 + 454 次详情请求
 * ≈ 477 个校园请求", 在慢速校园网下不可接受。做法是:
 *   · 列表全量拉取(轻量), 落盘持久化, TTL 内零请求;
 *   · 实时余票(详情接口)只对**活跃行**抓取 —— 全校 450+ 场里任意时刻活跃的仅 2~5 场;
 *   · 历史行的余票视为定格, 零请求。
 */
class ActivityCache(
    private val context: Context,
    private val api: ActivityApi,
    private val config: ConfigStore
) {

    companion object {
        const val PAGE_SIZE = 20          // 校方列表每页条数
        const val MAX_PAGES = 60          // 全量列表页数上限(60 页 = 1200 条, 兜底保护)
        const val HISTORY_BUFFER_MS = 6 * 3600 * 1000L  // 抢票时间距今 6 小时内仍视为"活跃"
        const val DETAIL_TTL_MS = 45 * 1000L            // 详情短缓存
        const val DETAIL_BATCH = 5                       // 详情并发上限(校园网慢, 限流更稳)
        const val BOOTSTRAP_COOLDOWN_MS = 8000L          // 首帧同步失败后的重试冷却

        private const val CACHE_FILE = "activity_cache.json"
    }

    class CacheData(
        var savedAt: Long,
        var total: Int,
        var partial: Boolean,
        var activities: MutableList<Activity>
    )

    class CacheView(
        val rows: List<Activity>,
        val total: Int,
        val savedAt: Long?,
        val syncing: Boolean,
        val error: String?,
        /** 是否已全量同步过。false 表示只拉到过第一页, 本地分页/搜索覆盖不全 */
        val partial: Boolean,
        /** 全量同步进度 */
        val progress: SyncProgress?
    )

    /** 全量同步进度(供界面显示"正在获取全部活动 x/y 页") */
    data class SyncProgress(val page: Int, val pages: Int?, val rows: Int)

    /** 活动排序: 按抢票时间倒序, 无抢票时间的排最后。两条同步路径共用, 避免漂移。 */
    private val rowComparator =
        compareByDescending<Activity> { it.ticketStartMs ?: Long.MIN_VALUE }.thenBy { it.id }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val guard = Mutex()

    @Volatile
    private var cache: CacheData? = null

    @Volatile
    var syncing: Boolean = false
        private set

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var totalSynced: Boolean = false
        private set

    /** 全量同步进度; 空闲时为 null */
    @Volatile
    var progress: SyncProgress? = null
        private set

    private var lastBootstrapAt = 0L
    private var syncDeferred: Deferred<CacheView>? = null
    private var bootstrapDeferred: Deferred<CacheView>? = null

    /** 详情短缓存: id -> (时间戳, 详情) */
    private val detailCache = HashMap<String, Pair<Long, Activity>>()

    private val _viewFlow = MutableStateFlow(
        load()?.let {
            CacheView(it.activities, it.total, it.savedAt, false, null, it.partial, null)
        } ?: CacheView(emptyList(), 0, null, false, null, true, null)
    )
    val viewFlow: StateFlow<CacheView> = _viewFlow.asStateFlow()

    fun notifyView() {
        _viewFlow.value = getView()
    }

    private val cacheFile: File get() = File(context.filesDir, CACHE_FILE)

    // ---------------- 缓存存取 ----------------

    fun load(): CacheData? {
        cache?.let { return it }
        return try {
            if (!cacheFile.exists()) return null
            val raw = JSONObject(cacheFile.readText(Charsets.UTF_8))
            val savedAt = raw.optLong("savedAt", 0L)
            val arr = raw.optJSONArray("activities") ?: return null
            if (savedAt <= 0L || arr.length() == 0) return null
            val data = CacheData(
                savedAt = savedAt,
                total = raw.optInt("total", arr.length()),
                partial = raw.optBoolean("partial", false),
                activities = Activity.listOf(arr).toMutableList()
            )
            cache = data
            data
        } catch (_: Exception) {
            // 缓存文件损坏则忽略, 重新同步
            null
        }
    }

    fun save() {
        val c = cache ?: return
        try {
            val arr = JSONArray()
            c.activities.forEach { arr.put(it.toJson()) }
            val obj = JSONObject().apply {
                put("savedAt", c.savedAt)
                put("total", c.total)
                put("partial", c.partial)
                put("activities", arr)
            }
            cacheFile.writeText(obj.toString(), Charsets.UTF_8)
            notifyView()
        } catch (e: Exception) {
            // 落盘失败不影响内存使用, 但要让上层能看到
            lastError = "活动缓存写入失败: ${e.message}"
            notifyView()
        }
    }

    /** 缓存是否新鲜: 非"未同步完"且未超过 TTL */
    fun isFresh(): Boolean {
        val c = cache ?: return false
        val ttl = config.cacheTtlMinutes * 60_000L
        return !c.partial && System.currentTimeMillis() - c.savedAt < ttl
    }

    fun getView(): CacheView {
        val c = cache
        val rows = c?.activities.orEmpty()
        return CacheView(
            rows = rows,
            total = c?.total ?: 0,
            savedAt = c?.savedAt,
            syncing = syncing,
            // 完全没有数据且最后同步失败时, 把原因带给界面展示(而不是显示误导性的"暂无活动")
            error = if (rows.isEmpty() && lastError != null && !syncing) lastError else null,
            partial = c?.partial ?: true,
            progress = progress
        )
    }

    /**
     * 丢弃"0 场活动"的空缓存。
     * 场景: 用户先开大屏、后绑定 Token —— 首次同步因未授权失败,
     * 旧实现会把空结果当作同步成功写盘, 导致整个 TTL 内都显示"暂无活动"。
     */
    fun clearEmpty() {
        val c = cache ?: return
        if (c.activities.isEmpty()) {
            cache = null
            runCatching { cacheFile.delete() }
        }
    }

    // ---------------- 详情(45 秒短缓存 + 并发限流) ----------------

    /** 取详情: 命中 45 秒短缓存则零请求 */
    suspend fun getDetail(id: String): Activity? {
        val key = id
        detailCache[key]?.let { (t, data) ->
            if (System.currentTimeMillis() - t < DETAIL_TTL_MS) return data
        }
        return getDetailFresh(id)
    }

    /** 强制拉取最新详情并写入短缓存(用于单场手动刷新余票) */
    suspend fun getDetailFresh(id: String): Activity? {
        val res = api.getActivityDetail(id)
        val json = res.json?.optJSONObject("data") ?: return null
        val detail = Activity(json)
        detailCache[id] = System.currentTimeMillis() to detail
        if (detail.remainingVotes == null) {
            detail.remainingVotes = detail.votes
        }
        return detail
    }

    /** 抢票成功后使该活动详情与余票缓存失效, 下次同步/刷新重新获取 */
    fun invalidateDetail(id: String) {
        detailCache.remove(id)
        cache?.activities?.firstOrNull { it.id == id }?.let { it.remainingVotes = null }
    }

    /** 用最新详情更新缓存行内余票(不延长列表缓存 TTL) */
    fun updateRowFromDetail(id: String, detail: Activity) {
        val row = cache?.activities?.firstOrNull { it.id == id } ?: return
        detail.votes?.let {
            row.remainingVotes = it
            row.json.put("academicVotes", it)
        }
        detail.ybm?.let { row.json.put("academicYbm", it) }
        if (detail.totalVotes == null && row.totalVotes != null) {
            detail.totalVotes = row.totalVotes
        }
        save()
    }

    /**
     * 单场余票即时刷新(界面上的「查余票」按钮)。
     * 只发 1 个详情请求, 不做全校同步。
     */
    suspend fun refreshOneVotes(id: String): Activity? {
        val detail = getDetailFresh(id) ?: return null
        val row = cache?.activities?.firstOrNull { it.id == id }
        if (row != null) {
            updateRowFromDetail(id, detail)
            return row
        }
        return detail
    }

    // ---------------- 同步 ----------------

    data class PageResult(val rows: List<Activity>, val total: Int)

    /** 拉取一页列表(业务失败即抛错, 由调用方保留旧缓存并上报原因) */
    suspend fun fetchPage(pageNum: Int): PageResult {
        val res = api.getActivityList(lx = "", pageNum = pageNum, pageSize = PAGE_SIZE)

        // 业务码校验: 校方在"未绑定 Token"时返回 HTTP 200 + {"code":401,"msg":"token为空！"}。
        // 若把它当成"0 场活动"写进缓存, 界面会长期(整个 TTL)显示"暂无活动"且不再自动同步。
        val code = res.code()
        if (code != null && code != 200) {
            val msg = res.msg()
            if (code == 401 || msg.contains("token", ignoreCase = true)) {
                throw ApiException("尚未绑定登录 Token（或 Token 已失效），请先获取 Token 再刷新活动列表。")
            }
            throw ApiException("校方列表接口返回业务错误: [code $code] ${msg.ifEmpty { "无描述" }}")
        }

        val data = res.json?.optJSONObject("data") ?: res.json
        val arr = data?.optJSONArray("rows") ?: data?.optJSONArray("list") ?: JSONArray()
        val rows = Activity.listOf(arr)
        val total = data?.let { if (it.has("total")) it.optInt("total", rows.size) else rows.size } ?: rows.size
        return PageResult(rows, total)
    }

    /**
     * 判定该活动是否仍属"活跃"(仅决定是否向校方抓取实时余票详情)。
     * 满足任一即为活跃:
     *   1. 活动尚未结束(含结束后 6 小时缓冲) —— 支持退票回流/捡漏动态刷新;
     *   2. 抢票时间尚未结束或处于未来。
     */
    fun isActiveRow(row: Activity): Boolean {
        val now = System.currentTimeMillis()
        val actTime = row.endMs ?: row.startMs
        if (actTime != null && actTime >= now - HISTORY_BUFFER_MS) return true
        val tEnd = row.ticketEndMs ?: row.ticketStartMs
        if (tEnd != null && tEnd >= now - HISTORY_BUFFER_MS) return true
        return false
    }

    /** 有限并发地为活跃行抓取实时余票详情 */
    private suspend fun enrichRows(rows: List<Activity>) {
        if (!config.liveVotes || rows.isEmpty()) return
        val workers = minOf(DETAIL_BATCH, rows.size)
        var cursor = 0
        val lock = Mutex()

        coroutineScope {
            repeat(workers) {
                launch {
                    while (true) {
                        val row = lock.withLock {
                            if (cursor >= rows.size) null else rows[cursor++]
                        } ?: break
                        try {
                            val detail = getDetail(row.id)
                            val v = detail?.votes
                            if (v != null) {
                                row.remainingVotes = v
                                row.json.put("academicVotes", v)
                                detail.ybm?.let { y -> row.json.put("academicYbm", y) }
                            } else {
                                row.remainingVotes = row.votes ?: 0
                            }
                        } catch (_: Exception) {
                            row.remainingVotes = row.votes ?: 0
                        }
                    }
                }
            }
        }
    }

    /**
     * 只同步第一页 —— 与校方活动界面的行为一致(它同样只先给第一页)。
     *
     * 为什么单独做一个入口:
     *   全量同步要逐页拉 20+ 次列表请求 + 活跃行详情, 在移动网络下并不便宜;
     *   而多数时候用户只想知道"有没有新活动放出来"。校方界面就是只给第一页,
     *   所以这里提供一个同样轻量的「更新」动作, 把"快速刷新"与"拉全校"分开,
     *   由用户自己决定要不要付全量的代价(界面上是另一个【获取所有活动】按钮)。
     *
     * 合并策略: 第一页的行覆盖同 id 的旧行, 其余历史活动原样保留 ——
     * 快速刷新不会把本地已有的 450+ 场历史活动冲掉, 本地分页/搜索照旧可用。
     */
    suspend fun refreshFirstPage(): CacheView {
        if (syncing) return getView()      // 正在全量同步时不要并发插队
        syncing = true
        progress = SyncProgress(1, 1, 0)
        notifyView()
        try {
            val page = fetchPage(1)
            if (page.rows.isNotEmpty()) {
                for (row in page.rows) row.totalVotes = row.votes ?: 0
                enrichRows(page.rows.filter { isActiveRow(it) })
                for (row in page.rows) {
                    if (!isActiveRow(row) && row.remainingVotes == null) {
                        row.remainingVotes = 0
                    }
                }

                val prev = load()
                val byId = LinkedHashMap<String, Activity>()
                prev?.activities?.forEach { byId[it.id] = it }
                page.rows.forEach { byId[it.id] = it }     // 第一页覆盖同 id
                val merged = byId.values.sortedWith(rowComparator)

                val isPartial = if (page.total > merged.size) true else (prev?.partial ?: false)
                cache = CacheData(
                    savedAt = System.currentTimeMillis(),
                    total = if (page.total > 0) page.total else (prev?.total ?: merged.size),
                    // 若校方声明总数大于本地已合并数（例如单次新增>20场），标 partial 提示用户可按需拉全量
                    partial = isPartial,
                    activities = merged.toMutableList()
                )
                lastError = null
                save()
            }
        } catch (e: Exception) {
            // 失败保留旧缓存, 只记录原因(由 getView 带给界面)
            lastError = e.message
            notifyView()
        } finally {
            syncing = false
            progress = null
            notifyView()
        }
        return getView()
    }

    /** 全量同步: 逐页拉取全校列表直到最后一页(或拉满服务器声明总数), 封顶 MAX_PAGES 页 */
    suspend fun sync(): CacheView {
        val existing = guard.withLock {
            syncDeferred ?: scope.async {
                try {
                    doSync()
                } finally {
                    guard.withLock { syncDeferred = null }
                }
            }.also { syncDeferred = it }
        }
        return existing.await()
    }

    private suspend fun doSync(): CacheView {
        syncing = true
        notifyView()
        val all = ArrayList<Activity>()
        val seen = HashSet<String>()
        var total = 0

        try {
            var pageTotal = 0
            var pagesNeeded = MAX_PAGES
            for (page in 1..MAX_PAGES) {
                progress = SyncProgress(page, if (pageTotal > 0) minOf(MAX_PAGES, pagesNeeded) else null, all.size)
                notifyView()
                val (rows, t) = fetchPage(page)
                // 服务器声明了总数就能算出总页数, 供界面显示进度
                if (t > 0) {
                    pageTotal = t
                    pagesNeeded = (t + PAGE_SIZE - 1) / PAGE_SIZE
                    progress = SyncProgress(page, minOf(MAX_PAGES, pagesNeeded), all.size)
                    notifyView()
                }
                if (rows.isEmpty()) break
                if (pageTotal > 0) total = pageTotal

                var newIds = 0
                for (row in rows) {
                    if (seen.add(row.id)) {
                        newIds++
                        row.totalVotes = row.votes ?: 0
                        all.add(row)
                    }
                }
                progress = SyncProgress(page, if (pageTotal > 0) minOf(MAX_PAGES, pagesNeeded) else null, all.size)
                notifyView()

                if (rows.size < PAGE_SIZE) {
                    // 短页通常就是最后一页 —— 但不能无条件当成结束
                    if (pageTotal <= 0 || seen.size >= pageTotal || page >= pagesNeeded + 2) break
                }
                if (newIds == 0) break                 // 服务器重复返回同一批(分页异常), 防死循环
                if (pageTotal > 0 && seen.size >= pageTotal) break
            }

            // 仅对活跃行抓取实时余票详情
            enrichRows(all.filter { isActiveRow(it) })

            // 网络中断等情况下, 用旧缓存补齐本次未能拉取的历史行
            load()?.activities?.let { prev ->
                for (old in prev) {
                    if (seen.add(old.id)) {
                        all.add(old)
                    }
                }
            }

            // 按抢票时间倒序稳定排序(无抢票时间的排最后)
            all.sortWith(rowComparator)

            cache = CacheData(System.currentTimeMillis(), total, partial = false, activities = all)
            totalSynced = true
            lastError = null
            save()
        } catch (e: Exception) {
            // 保留旧缓存, 只记录原因
            lastError = e.message
            notifyView()
        } finally {
            syncing = false
            progress = null
            notifyView()
        }

        return getView()
    }

    /**
     * 首次启动快速首屏: 仅拉第 1 页并秒开呈现，同时后台无感全量同步补齐剩余页面。
     * 活跃行的实时余票放在后台静默探测，绝对不阻塞首屏渲染。
     */
    suspend fun bootstrap(): CacheView {
        if (cache != null) return getView()
        try {
            lastBootstrapAt = System.currentTimeMillis()
            syncing = true
            progress = SyncProgress(1, 1, 0)
            notifyView()

            val (rows, pageTotal) = fetchPage(1)
            if (rows.isNotEmpty()) {
                for (row in rows) {
                    row.totalVotes = row.votes ?: 0
                }

                val merged = ArrayList(rows)
                val prev = load()
                if (prev != null) {
                    val got = merged.map { it.id }.toHashSet()
                    for (old in prev.activities) {
                        if (got.add(old.id)) merged.add(old)
                    }
                }
                lastError = null
                cache = CacheData(
                    savedAt = System.currentTimeMillis(),
                    total = if (pageTotal > 0) pageTotal else (prev?.total ?: rows.size),
                    partial = true,   // 未同步完, 下次打开仍会触发后台同步
                    activities = merged
                )
                save() // save() 内部会自动调用 notifyView() 触发 UI 首屏秒出！
            }
        } catch (e: Exception) {
            lastError = e.message
            // 首帧失败时不要留下"0 场活动 + 时间戳"的假缓存
            clearEmpty()
            notifyView()
        } finally {
            syncing = false
            progress = null
            notifyView()
        }

        // 首屏秒出后，后台静默探测第一页活跃行余票 + 自动全量同步补全
        scope.launch {
            val c = cache?.activities.orEmpty()
            if (c.isNotEmpty()) {
                runCatching {
                    enrichRows(c.filter { isActiveRow(it) })
                    save()
                }
            }
            runCatching { sync() }
        }
        return getView()
    }

    /**
     * 对外统一入口。
     * @param force true = 强制重新同步(仍先返回现有缓存, 后台同步)
     */
    suspend fun serve(force: Boolean = false): CacheView {
        val existed = cache != null || load() != null
        // 空缓存视为"没有缓存": 让后续请求有机会重新同步(否则要等整个 TTL 过去)
        clearEmpty()

        if (!existed || cache == null) {
            ensureBootstrap()
        } else if (force) {
            // 本地已有缓存时的刷新：和刷新按钮一致，仅轻量拉取第 1 页，绝不全量逐页拉取
            scope.launch { runCatching { refreshFirstPage() } }
        } else if (!isFresh() || cache?.partial == true) {
            // 本地已有缓存但已过 TTL（如后台停留过久唤醒）：在后台仅静默刷新第一页，与刷新按钮一致，避免反复重下全校活动
            scope.launch { runCatching { refreshFirstPage() } }
        }
        notifyView()
        return getView()
    }

    /**
     * 首帧同步去重 + 失败冷却:
     * 同一时刻只有一个 bootstrap 在跑; 失败后 8 秒内不再重复联网,
     * 避免"校方不可达"时每次刷新都重新锤击校方且 syncing 恒为 true。
     */
    suspend fun ensureBootstrap() {
        if (cache != null) return

        val existing = guard.withLock { bootstrapDeferred }
        if (existing != null) {
            runCatching { existing.await() }
            return
        }

        // 失败冷却: 最近一次首帧失败且未过冷却期 → 直接返回当前视图
        if (lastError != null && System.currentTimeMillis() - lastBootstrapAt < BOOTSTRAP_COOLDOWN_MS) {
            return
        }

        val d = guard.withLock {
            bootstrapDeferred ?: scope.async {
                try {
                    bootstrap()
                } finally {
                    guard.withLock { bootstrapDeferred = null }
                }
            }.also { bootstrapDeferred = it }
        }
        runCatching { d.await() }
    }

    /** 供界面手动触发全量重同步 */
    fun requestFullSync() {
        scope.launch { runCatching { sync() } }
    }
}