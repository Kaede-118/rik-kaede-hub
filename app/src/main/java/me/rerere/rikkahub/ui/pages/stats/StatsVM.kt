package me.rerere.rikkahub.ui.pages.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.model.estimatedCostOf
import me.rerere.rikkahub.data.model.resolveModelPrice
import me.rerere.rikkahub.data.db.dao.ConversationDAO
import me.rerere.rikkahub.data.db.dao.MessageNodeDAO
import me.rerere.rikkahub.data.db.dao.SourceUsage
import me.rerere.rikkahub.data.db.dao.UsageBucket
import me.rerere.rikkahub.data.db.dao.UsageRecordDAO
import me.rerere.rikkahub.data.db.dao.UsageTotals
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.uuid.Uuid

data class AppStats(
    val isLoading: Boolean = true,
    val totalConversations: Int = 0,
    val totalMessages: Int = 0,
    // 热力图：每天的对话请求次数
    val requestsPerDay: Map<LocalDate, Int> = emptyMap(),
    val launchCount: Int = 0,
)

/** 用量统计的时间范围；[days] 为空表示全部，按月分桶 */
enum class UsageRange(val days: Int?) {
    WEEK(7),
    MONTH(30),
    QUARTER(90),
    ALL(null),
}

data class UsagePoint(
    // 按天时是当天，按月时是当月 1 号
    val date: LocalDate,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    /** 该时间桶的成本；桶内所有模型都没配单价时为 null */
    val cost: Double? = null,
) {
    val totalTokens get() = promptTokens + completionTokens
}

data class ModelUsageItem(
    // 模型已被删除且没有名称快照时为空
    val name: String?,
    val totalTokens: Long,
    /** 该模型的累计成本；没配单价时为 null */
    val cost: Double? = null,
    /** 是否找到了可用单价（模型级或全局） */
    val priceConfigured: Boolean = false,
)

/** 按来源的用量与成本；来源名保留原始字符串，UI 再映射文案 */
data class SourceUsageItem(
    val source: String,
    val totalTokens: Long,
    val cost: Double? = null,
)

data class UsageStats(
    val range: UsageRange,
    val totals: UsageTotals,
    /** 聊天流式请求的平均首 token 延迟（毫秒），没有样本时为 null */
    val averageTtftMs: Double?,
    val points: List<UsagePoint>,
    val byMonth: Boolean,
    val models: List<ModelUsageItem>,
    val sources: List<SourceUsageItem>,
    /** 已知单价部分的累计成本；null 表示一条都没配上 */
    val totalCost: Double?,
    /** 没配单价的模型数量，> 0 时成本只覆盖部分用量 */
    val unpricedModels: Int,
)

class StatsVM(
    private val conversationDAO: ConversationDAO,
    private val messageNodeDAO: MessageNodeDAO,
    private val usageRecordDAO: UsageRecordDAO,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val _stats = MutableStateFlow(AppStats())
    val stats = _stats.asStateFlow()

    // 切换范围时先保留旧数据，查完再替换，避免页面闪成加载状态
    private val _usage = MutableStateFlow<UsageStats?>(null)
    val usage = _usage.asStateFlow()

    private val _range = MutableStateFlow(UsageRange.MONTH)
    val range = _range.asStateFlow()

    private var usageJob: Job? = null

    init {
        viewModelScope.launch { loadStats() }
        loadUsage(_range.value)
    }

    fun setRange(range: UsageRange) {
        if (range == _range.value) return
        _range.value = range
        loadUsage(range)
    }

    private suspend fun loadStats() {
        delay(50)

        val today = LocalDate.now()

        // 热力图起始日期（52 周前的周日）
        val startDate = today
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
            .minusWeeks(52)
        val since = startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        // 按对话请求数统计活跃度，走 usage_record 的 created_at 索引，不用解析消息 JSON；
        // 多步工具调用和重试会多算几次，热力图按四分位分档，只看相对活跃程度
        val requestsPerDay = usageRecordDAO.getRequestCountPerDay(UsageSource.CHAT.name, since)
            .mapNotNull { entry ->
                runCatching { LocalDate.parse(entry.day) to entry.count }.getOrNull()
            }
            .toMap()

        val totalConversations = conversationDAO.countAll()
        val totalMessages = messageNodeDAO.countAll()
        val launchCount = settingsStore.launchCountFlow.first()

        _stats.value = AppStats(
            isLoading = false,
            totalConversations = totalConversations,
            totalMessages = totalMessages,
            requestsPerDay = requestsPerDay,
            launchCount = launchCount,
        )
    }

    private fun loadUsage(range: UsageRange) {
        usageJob?.cancel()
        usageJob = viewModelScope.launch {
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            val startDate = range.days?.let { today.minusDays(it - 1L) }
            val since = startDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L
            // 用量流水包含标题、翻译等不落到消息里的请求，删掉的会话也还算在内
            val totals = usageRecordDAO.getTotals(since)
            val byMonth = range.days == null
            val bucketFormat = if (byMonth) "%Y-%m" else "%Y-%m-%d"
            val buckets = usageRecordDAO.getTotalsByBucket(bucketFormat, since)
            val settings = settingsStore.awaitLoaded()

            // 单价是按模型配置的，聚合必须带上模型维度才算得出成本
            var unpricedModels = 0
            val models = usageRecordDAO.getTotalsByModel(since).map { usage ->
                val model = usage.modelId
                    ?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    ?.let { settings.findModelById(it) }
                val price = resolveModelPrice(settings, usage.modelId, usage.modelName)
                if (price == null) unpricedModels++
                ModelUsageItem(
                    name = model?.displayName?.ifBlank { null } ?: model?.modelId ?: usage.modelName,
                    totalTokens = usage.promptTokens + usage.completionTokens,
                    cost = price?.let {
                        estimatedCostOf(it, usage.promptTokens, usage.cachedTokens, usage.completionTokens)
                    },
                    priceConfigured = price != null,
                )
            }
            val totalCost = models
                .mapNotNull { it.cost }
                .takeIf { it.isNotEmpty() }
                ?.sum()

            // 逐桶成本：同一个桶里可能混着多个模型，分别乘各自单价再相加
            val costByBucket = mutableMapOf<String, Double>()
            val pricedBuckets = mutableSetOf<String>()
            usageRecordDAO.getTotalsByBucketAndModel(bucketFormat, since).forEach { row ->
                val price = resolveModelPrice(settings, row.modelId, row.modelName) ?: return@forEach
                costByBucket[row.bucket] = (costByBucket[row.bucket] ?: 0.0) +
                    estimatedCostOf(price, row.promptTokens, row.cachedTokens, row.completionTokens)
                pricedBuckets += row.bucket
            }
            val points = if (byMonth) {
                monthlyPoints(buckets, today, costByBucket, pricedBuckets)
            } else {
                dailyPoints(buckets, startDate!!, today, costByBucket, pricedBuckets)
            }

            val costBySource = mutableMapOf<String, Double>()
            val pricedSources = mutableSetOf<String>()
            usageRecordDAO.getTotalsBySourceAndModel(since).forEach { row ->
                val price = resolveModelPrice(settings, row.modelId, row.modelName) ?: return@forEach
                costBySource[row.source] = (costBySource[row.source] ?: 0.0) +
                    estimatedCostOf(price, row.promptTokens, row.cachedTokens, row.completionTokens)
                pricedSources += row.source
            }
            val sources = usageRecordDAO.getTotalsBySource(since).map { source ->
                SourceUsageItem(
                    source = source.source,
                    totalTokens = source.promptTokens + source.completionTokens,
                    cost = costBySource[source.source].takeIf { source.source in pricedSources },
                )
            }

            _usage.value = UsageStats(
                range = range,
                totals = totals,
                averageTtftMs = usageRecordDAO.getAverageChatTtftMs(since),
                points = points,
                byMonth = byMonth,
                models = models,
                sources = sources,
                totalCost = totalCost,
                unpricedModels = unpricedModels,
            )
        }
    }

    // 没有用量的日子补 0，柱子才能按日期均匀排开
    private fun dailyPoints(
        buckets: List<UsageBucket>,
        start: LocalDate,
        today: LocalDate,
        costByBucket: Map<String, Double>,
        pricedBuckets: Set<String>,
    ): List<UsagePoint> {
        val byDate = buckets.associateBy { it.bucket }
        return generateSequence(start) { it.plusDays(1) }
            .takeWhile { !it.isAfter(today) }
            .map { date ->
                val key = date.toString()
                byDate[key].toPoint(date, costByBucket[key], key in pricedBuckets)
            }
            .toList()
    }

    // 全部范围按月，从最早有用量的月份排到本月
    private fun monthlyPoints(
        buckets: List<UsageBucket>,
        today: LocalDate,
        costByBucket: Map<String, Double>,
        pricedBuckets: Set<String>,
    ): List<UsagePoint> {
        val byMonth = buckets.mapNotNull { bucket ->
            runCatching { YearMonth.parse(bucket.bucket) to bucket }.getOrNull()
        }.toMap()
        val first = byMonth.keys.minOrNull() ?: return emptyList()
        val current = YearMonth.from(today)
        return generateSequence(first) { it.plusMonths(1) }
            .takeWhile { !it.isAfter(current) }
            .map { month ->
                // YearMonth.toString() 与 strftime 的 %Y-%m 同为 "2026-12"
                val key = month.toString()
                byMonth[month].toPoint(month.atDay(1), costByBucket[key], key in pricedBuckets)
            }
            .toList()
    }

    private fun UsageBucket?.toPoint(date: LocalDate, cost: Double?, priced: Boolean) = UsagePoint(
        date = date,
        promptTokens = this?.promptTokens ?: 0,
        completionTokens = this?.completionTokens ?: 0,
        cachedTokens = this?.cachedTokens ?: 0,
        cost = cost.takeIf { priced },
    )
}
