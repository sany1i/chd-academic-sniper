package com.chd.academicsniper.core

/**
 * 业务分类与状态判定 —— 对应桌面版 web/index.html 里的
 * getCreditType / campusOf / periodOf / statusOf 四个纯函数。
 *
 * 设计取舍: 这里**刻意不接收 Activity/JSONObject, 只接收基本类型**。
 *   1. 纯函数好测 —— 桌面版那 41 个回归测试正是靠这种可注入性写的,
 *      移植过来后可以在 JVM 单测里毫秒级跑完, 不需要真机也不需要 Mock;
 *   2. 避免让"分类规则"耦合到网络模型上, 校方改字段时只需改调用点。
 */

// ---------------- 学分认定分类 ----------------

/** 学分归属。key 用中文原串, 以便与界面筛选按钮的取值直接对应 */
enum class CreditKey(val key: String, val label: String, val shortName: String, val icon: String) {
    Academic("学术学分", "学术学分", "学术学分", "🎓"),
    // icon 曾经丢失(空串) → 手机端徽章只显示"科创实践"、没有图标(桌面版是 💡),
    // 用转义写死, 免得再被工具链吃掉
    Practice("科创实践学分", "科创实践学分", "科创实践", "\uD83D\uDCA1"),
    Other("其他", "通用活动", "其他", "📌")
}

data class CreditType(
    val key: CreditKey,
    val desc: String
)

object Classification {

    const val DESC_ACADEMIC =
        "计入研究生【学术学分】（校级讲座硬性要求：专硕≥3次，学硕≥5次，博士≥8次；另需同等次数院级讲座）"
    const val DESC_PRACTICE =
        "计入研究生【科创实践学分】（硕博研究生培养期内均需满5次校级及以上科研创新实践活动，如青咖沙龙、至臻讲堂等）"
    const val DESC_OTHER = "其他通用学术实践活动"

    // 科创实践学分: 校级实践活动、青咖沙龙(QKSL)、至臻讲堂、科技成果展、竞赛听我说(JSTWS) 等
    private val PRACTICE_CODE_PREFIX = listOf("QKSL", "QKSK", "KQSL", "JSTWS")
    private val PRACTICE_NAME = Regex("青咖|至臻|科普宣讲|成果展|竞赛听我说|科创")

    // 学术学分: 校级/院级讲座、虹学讲堂(HXJT)、人工智能(RGZN)、长安大讲堂(CADJT)、博士论坛(BSLT) 等
    private val ACADEMIC_CODE_PREFIX = listOf("HXJT", "RGZN", "CADJT", "BSLT", "XHJT")
    private val ACADEMIC_NAME = Regex("“虹”学|虹学|长安大讲堂|人工智能|博士论坛|学术会议")

    /**
     * 判定活动的学分归属。
     *
     * 判定顺序很关键: **先判科创实践, 再判学术学分**, 与桌面版一致。
     * 因为"校级实践活动"这类活动名称里也可能出现"科创"等交叉词,
     * 顺序颠倒会让一部分活动归错学分。
     */
    fun creditOf(name: String?, type: String?, code: String?): CreditType {
        val t = type?.trim().orEmpty()
        val c = code?.trim().orEmpty().uppercase()
        val n = name?.trim().orEmpty()

        if (t == "校级实践活动" || t == "科创实践活动" ||
            PRACTICE_CODE_PREFIX.any { c.startsWith(it) } ||
            PRACTICE_NAME.containsMatchIn(n)
        ) {
            return CreditType(CreditKey.Practice, DESC_PRACTICE)
        }

        if (t == "校级讲座" || t == "院级讲座" ||
            ACADEMIC_CODE_PREFIX.any { c.startsWith(it) } ||
            ACADEMIC_NAME.containsMatchIn(n)
        ) {
            return CreditType(CreditKey.Academic, DESC_ACADEMIC)
        }

        return CreditType(CreditKey.Other, DESC_OTHER)
    }

    /**
     * 判断学术活动/出勤记录是否属于【校级】学术讲座。
     * 规则:
     *   1. type 明确包含 "校" (如 "校级讲座")；
     *   2. type 明确包含 "院" 时返回 false (院级讲座)；
     *   3. 编码以前缀匹配校级讲座 (HXJT 虹学讲堂, RGZN 人工智能, CADJT 长安大讲堂, BSLT 博士论坛, XHJT 等)；
     *   4. 活动名称包含 "校级"、"“虹”学"、"虹学"、"长安大讲堂"、"博士论坛" 等校级专属标识。
     */
    fun isSchoolLevel(name: String?, type: String?, code: String?): Boolean {
        val t = type?.trim().orEmpty()
        if (t.contains("校")) return true
        if (t.contains("院")) return false
        val c = code?.trim()?.uppercase().orEmpty()
        if (ACADEMIC_CODE_PREFIX.any { c.startsWith(it) }) return true
        val n = name?.trim().orEmpty()
        if (n.contains("校级") || ACADEMIC_NAME.containsMatchIn(n)) return true
        return false
    }

    // ---------------- 出勤归档的学分归并（学术 / 科创实践 / 其他） ----------------

    /** 出勤归档「分类查看」的"全部"取值; 其余三档直接复用 [CreditKey.key], 不再各写一份字面量 */
    const val CREDIT_FILTER_ALL = "全部"

    /**
     * 出勤归档的学分短标题（看板分栏与筛选按钮上用）。
     *
     * 手机窄屏把「科创实践学分」六个字和"N 场"并排塞进半宽列里会**挤到换行**,
     * 双栏被顶成一高一低, 排版就乱了 —— 所以手机上统一用 4 字的「科创学分」。
     * 桌面端空间充足, 仍用「科创实践学分」全称。
     */
    const val PRACTICE_TALLY_TITLE = "科创学分"

    /**
     * 校方 STATISTICS 的 ACADEMIC_TYPE 原串 → 学分类别。
     *
     * 校方归档库的汇总只给「校级讲座 / 院级讲座 / 校级实践活动」这类原串,
     * 归并规则必须与 [creditOf] **完全一致** —— 否则同一场活动在汇总与明细里
     * 会被归进不同学分, 屏幕上的两个数字就互相打架。
     */
    fun creditKeyOfSchoolType(type: String?): CreditKey {
        val t = type?.trim().orEmpty()
        if (t.isEmpty()) return CreditKey.Other
        if (t == "校级实践活动" || t.contains("实践") || t.contains("科创")) return CreditKey.Practice
        if (t.contains("讲座") || t.contains("学术")) return CreditKey.Academic
        return CreditKey.Other
    }

    /**
     * 出勤归档的学分类别归并结果。
     *
     * 三桶之和**恒等于明细条数** —— 看板、筛选按钮、列表必须同源;
     * 各算各的必然出现"全部 12 场, 可学术 5 + 科创 4"这种对不上的数字,
     * 而未归类的记录在筛选栏里更是**无处可查**。
     */
    data class CreditBuckets<T>(
        val academic: List<T>,
        val practice: List<T>,
        val other: List<T>,
        /** 是否有明细。有明细以明细为准(它同时决定列表内容); 无明细则用校方权威汇总 */
        val byRows: Boolean,
        val declaredAcademic: Int,
        val declaredPractice: Int,
        val declaredOther: Int
    ) {
        val academicCount: Int get() = if (byRows) academic.size else declaredAcademic
        val practiceCount: Int get() = if (byRows) practice.size else declaredPractice
        val otherCount: Int get() = if (byRows) other.size else declaredOther
        val totalCount: Int get() = academicCount + practiceCount + otherCount

        /** 按筛选档取要展示的明细; "全部"即原样返回 */
        fun rowsFor(filter: String): List<T> = when (filter) {
            CreditKey.Academic.key -> academic
            CreditKey.Practice.key -> practice
            CreditKey.Other.key -> other
            else -> academic + practice + other
        }
    }

    /**
     * 把归档明细按学分归并成三桶。
     *
     * 口径取舍（与桌面版 `attendanceBuckets()` 逐步对齐）:
     *   1. 有明细时以**明细逐条归类**为准 —— 它同时决定列表内容,
     *      筛选按钮上的数字必须等于点进去看到的条数;
     *   2. 未归类的记录进 [CreditBuckets.other], 而不是被静默丢掉;
     *   3. 明细缺失时由调用方改用校方权威汇总(declared* 字段)展示。
     *
     * @param keyOf 取某条明细的学分类别。传 [creditOf] 的适配 lambda 即可 ——
     *        这样本文件依旧不必认识网络模型(见文件头的设计取舍)。
     * @param declared 校方 STATISTICS 的 (ACADEMIC_TYPE, 场次) 列表, 仅用于汇总口径。
     */
    fun <T> bucketByCredit(
        records: List<T>,
        keyOf: (T) -> CreditKey,
        declared: List<Pair<String, Int>> = emptyList()
    ): CreditBuckets<T> {
        val academic = mutableListOf<T>()
        val practice = mutableListOf<T>()
        val other = mutableListOf<T>()
        records.forEach { r ->
            when (keyOf(r)) {
                CreditKey.Academic -> academic.add(r)
                CreditKey.Practice -> practice.add(r)
                CreditKey.Other -> other.add(r)
            }
        }

        var dAcademic = 0
        var dPractice = 0
        var dOther = 0
        declared.forEach { (type, count) ->
            val c = if (count > 0) count else 0
            when (creditKeyOfSchoolType(type)) {
                CreditKey.Academic -> dAcademic += c
                CreditKey.Practice -> dPractice += c
                CreditKey.Other -> dOther += c
            }
        }

        return CreditBuckets(
            academic = academic,
            practice = practice,
            other = other,
            byRows = records.isNotEmpty(),
            declaredAcademic = dAcademic,
            declaredPractice = dPractice,
            declaredOther = dOther
        )
    }

    // ---------------- 校区归类 ----------------

    const val CAMPUS_WEISHUI = "北区·渭水"
    const val CAMPUS_EAST = "南校区·东院"
    const val CAMPUS_WEST = "南校区·西院"
    const val CAMPUS_NORTH = "南校区·北院"
    const val CAMPUS_SOUTH = "南校区"
    const val CAMPUS_UNKNOWN = "未标注"

    /** 全部校区筛选按钮的取值顺序(界面直接复用, 避免前后端两处各写一份) */
    val CAMPUS_FILTERS = listOf(
        "全部", CAMPUS_WEISHUI, CAMPUS_SOUTH, CAMPUS_EAST, CAMPUS_WEST, CAMPUS_NORTH, CAMPUS_UNKNOWN
    )

    private val ONLINE = Regex("在线|直播|腾讯会议|腾讯课堂|线上|网络会议|钉钉")
    private val WEISHUI = Regex("渭水|北区|北校")
    private val EAST = Regex("东院|雁博园|伯声|交通馆|第二教学楼|二教|Y阶")
    private val WEST = Regex("西院|建筑馆|第五教学楼|五教|综合楼")
    private val NORTH = Regex("北院|本部|学术交流中心|经管|地质馆|水工楼|B102|B202")
    private val SOUTH = Regex("雁塔|小寨|南区|南校|翠华")

    /**
     * 校区推断。
     *
     * 两个容易踩的坑(桌面版都踩过, 这里已修正):
     *   1. **线上活动必须最先判定**: 校方把线上讲座的 academicArea 统一写成「南校区」,
     *      地址却是"在线直播（腾讯会议）"。若不优先拦下, 这些活动会被误判进南校区院区。
     *      实测全校 457 场里有 113 场属于此类。
     *   2. **「本部」就是北院**: 同一片场地校方两种叫法并存, 应归入南校区·北院,
     *      而不是被丢进"其它"。
     */
    fun campusOf(address: String?, campus: String?, area: String?): String {
        val addr = listOf(address, campus, area)
            .joinToString(" ") { it?.trim().orEmpty() }
            .trim()
        if (addr.isEmpty()) return CAMPUS_UNKNOWN

        if (ONLINE.containsMatchIn(addr)) return CAMPUS_UNKNOWN
        if (WEISHUI.containsMatchIn(addr) && !addr.contains("北院")) return CAMPUS_WEISHUI
        if (EAST.containsMatchIn(addr)) return CAMPUS_EAST
        if (WEST.containsMatchIn(addr)) return CAMPUS_WEST
        if (NORTH.containsMatchIn(addr)) return CAMPUS_NORTH
        if (SOUTH.containsMatchIn(addr)) return CAMPUS_SOUTH
        return CAMPUS_UNKNOWN
    }

    /** 校区筛选匹配: 「南校区」是聚合项, 命中其全部院区 */
    fun campusMatches(filter: String, actual: String): Boolean = when (filter) {
        "全部" -> true
        CAMPUS_SOUTH -> actual.startsWith(CAMPUS_SOUTH)
        else -> actual == filter
    }

    // ---------------- 活动时段 ----------------

    const val PERIOD_MORNING = "上午"
    const val PERIOD_AFTERNOON = "下午"
    const val PERIOD_EVENING = "晚上"
    const val PERIOD_UNKNOWN = "未标注"
    val PERIOD_FILTERS = listOf("全部", PERIOD_MORNING, PERIOD_AFTERNOON, PERIOD_EVENING)

    /** 按活动开始时间的小时归类 */
    fun periodOf(startTime: String?): String {
        val m = Regex("(\\d{1,2}):").find(startTime.orEmpty()) ?: return PERIOD_UNKNOWN
        val h = m.groupValues[1].toIntOrNull() ?: return PERIOD_UNKNOWN
        return when {
            h < 12 -> PERIOD_MORNING
            h < 18 -> PERIOD_AFTERNOON
            else -> PERIOD_EVENING
        }
    }

    // ---------------- 活动状态 ----------------

    enum class Status(val label: String) {
        NotStarted("活动未开始"),
        GrabNotStarted("抢票未开始"),
        Grabbing("正在抢票"),
        Expired("已过期"),
        Unknown("未标注")
    }

    val STATUS_FILTERS = listOf("全部", "活动未开始", "抢票未开始", "正在抢票", "已过期")

    /**
     * 活动状态判定。
     *
     * 「已过期」只在**活动本身真正结束**时成立(优先看结束时间, 缺省时以开讲后 4 小时兜底),
     * 而不是"抢票截止"就算过期 —— 抢票截止但活动还没开始的活动仍然需要正常展示。
     */
    fun statusOf(
        ticketStartMs: Long?,
        ticketEndMs: Long?,
        startMs: Long?,
        endMs: Long?,
        now: Long = System.currentTimeMillis()
    ): Status {
        if (ticketStartMs == null && startMs == null && endMs == null) return Status.Unknown

        val finished = (endMs != null && now >= endMs) ||
            (endMs == null && startMs != null && now >= startMs + 4 * 3600_000L)
        if (finished) return Status.Expired

        if (ticketStartMs != null && now < ticketStartMs) return Status.GrabNotStarted
        if (ticketStartMs != null && now >= ticketStartMs &&
            (ticketEndMs == null || now < ticketEndMs)
        ) {
            return Status.Grabbing
        }
        if ((startMs != null && now < startMs) || (endMs != null && now < endMs)) {
            return Status.NotStarted
        }
        return Status.Unknown
    }

    /** 状态筛选匹配: 「活动未开始」是聚合项, 含待抢票与正在抢票 */
    fun statusMatches(filter: String, actual: Status): Boolean = when (filter) {
        "全部" -> true
        "活动未开始" -> actual in listOf(Status.NotStarted, Status.GrabNotStarted, Status.Grabbing)
        else -> actual.label == filter
    }
}