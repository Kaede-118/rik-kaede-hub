package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Clock02
import me.rerere.hugeicons.stroke.Hourglass
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.Download04
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.MoneyBag02
import me.rerere.hugeicons.stroke.Repeat
import me.rerere.hugeicons.stroke.Upload02
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.model.estimatedCost
import me.rerere.rikkahub.data.model.formatCost
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.utils.formatNumber
import me.rerere.rikkahub.utils.toFixed
import java.text.NumberFormat
import java.time.Duration

/**
 * 显示消息的技术统计信息（如 token 使用量），点击查看详情
 *
 * 多轮工具调用时 usage 是各步累计值，行内显示累计的输入 / 输出、总缓存命中率、
 * 截至本条消息的上下文占用（最后一次请求的 prompt + completion）以及首步首字延迟；
 * 精确数字放在详情里。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatMessageNerdLine(
    message: UIMessage,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
    /** 会话累计到本条消息为止的总成本（元）；未配置单价或拿不到会话时为空 */
    conversationCost: Double? = null,
    /**
     * 这条消息是否还在生成。
     *
     * 不能用 finishedAt 判断：多步工具调用时每一步结束都会给消息写一次 finishedAt，
     * 统计行就会「每步出现一次又消失」，看起来在抽搐。
     */
    generating: Boolean = false,
) {
    val settings = LocalSettings.current
    val usage = message.usage
    if (!settings.displaySetting.showTokenUsage) return
    if (generating) {
        // 占位与统计行同高：生成中显示加载圈，完成后原位淡入统计，不再抽一下。
        // 只有消息为空、或工具刚跑完还没开始下一步，才算「等待模型响应」；
        // 思考 / 输出正文 / 工具执行中都由内容本身表达进度。
        val lastPart = message.parts.lastOrNull()
        val awaitingModel = message.parts.isEmpty() ||
            (lastPart is UIMessagePart.Tool && lastPart.isExecuted)
        var waitingSeconds by remember { mutableStateOf(0) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(1000)
                waitingSeconds += 1
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                )
                if (awaitingModel) {
                    Text(
                        text = if (waitingSeconds >= 10) {
                            stringResource(R.string.chat_waiting_for_model_slow, waitingSeconds)
                        } else {
                            stringResource(R.string.chat_waiting_for_model, waitingSeconds)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }
    if (usage == null) return

    val stats = remember(message) { message.nerdStats(usage) }
    val messageCost = if (settings.costSetting.isConfigured) usage.estimatedCost(settings.costSetting) else null
    // 消息里的模型快照不带上下文窗口，只能从设置里按 ID 找；模型被删了就不显示窗口大小
    val contextLength = remember(settings.providers, message.modelId) {
        settings.findModelById(message.modelId)?.contextLength?.takeIf { it > 0 }
    }
    val tooltipState = rememberTooltipState(isPersistent = true)
    val scope = rememberCoroutineScope()

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            RichTooltip(
                title = { Text(stringResource(R.string.chat_message_usage_title)) },
            ) {
                UsageDetails(stats, contextLength, messageCost, conversationCost)
            }
        },
        state = tooltipState,
        enableUserInput = false,
        modifier = modifier,
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(color = color)) {
            CompositionLocalProvider(LocalContentColor provides color) {
                // 固定三行：① 步数 / 输入 / 输出 ② 缓存 / 成本 ③ 上下文 / 首字 / 速度 / 时长。
                // 行内仍用 FlowRow 兜底：极窄屏时只在组内折行，不会把整条统计打散。
                Column(
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { scope.launch { tooltipState.show() } }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    // 第一行：上下文占用、步数（多步才有）、累计输入、累计输出
                    StatsLine {
                        // 截至本条消息的上下文占用（最后一次请求的输入 + 输出），窗口已知时附带占比
                        val contextTokens = stats.contextTokens
                        StatsItem(
                            icon = { StatsIcon(HugeIcons.Layers01, stringResource(R.string.chat_message_usage_context)) },
                            content = {
                                Text(text = "${stringResource(R.string.chat_message_usage_context)} ${contextTokens.formatNumber()}")
                                if (contextLength != null) {
                                    val percent = (contextTokens * 100f / contextLength).roundToInt()
                                    Text(text = "（$percent%）")
                                }
                            }
                        )
                        if (stats.steps > 1) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.Repeat, stringResource(R.string.chat_message_usage_step_count)) },
                                content = { Text(text = stringResource(R.string.chat_message_usage_steps, stats.steps)) }
                            )
                        }
                        // 输入 / 输出都是多步累计值，不是最后一次请求的数值
                        StatsItem(
                            icon = { StatsIcon(HugeIcons.Upload02, stringResource(R.string.chat_message_usage_input)) },
                            content = { Text(text = "${stats.total.promptTokens.formatNumber()} tokens") }
                        )
                        StatsItem(
                            icon = { StatsIcon(HugeIcons.Download04, stringResource(R.string.chat_message_usage_output)) },
                            content = { Text(text = "${stats.total.completionTokens.formatNumber()} tokens") }
                        )
                    }

                    // 第二行：累计缓存量与命中率、单轮成本；两者都没有时整行不占位
                    val cacheHitRate = stats.cacheHitRate
                    if (cacheHitRate != null || messageCost != null) {
                        StatsLine {
                            // 命中率 = 累计命中 / 累计输入，只有服务商回报过缓存用量时才显示
                            if (cacheHitRate != null) {
                                StatsItem(
                                    icon = { StatsIcon(HugeIcons.Database02, stringResource(R.string.stats_page_cache_hit_rate)) },
                                    content = {
                                        Text(
                                            text = "${stringResource(R.string.chat_message_usage_cached)} " +
                                                "${stats.total.cachedTokens.formatNumber()} · " +
                                                stringResource(R.string.chat_message_usage_cache_hit, cacheHitRate)
                                        )
                                    }
                                )
                            }
                            // 单轮消息成本：按设置里的 token 单价估算；放在命中率之后，形成
                            // 「输入 → 输出 → 缓存命中 → 因此省下多少钱」的阅读顺序
                            if (messageCost != null) {
                                StatsItem(
                                    icon = { StatsIcon(HugeIcons.MoneyBag02, stringResource(R.string.chat_message_usage_cost_label)) },
                                    content = { Text(text = stringResource(R.string.chat_message_usage_cost, formatCost(messageCost))) }
                                )
                            }
                        }
                    }

                    // 第三行：首字延迟、速度、总时长
                    StatsLine {
                        // 首字延迟：一轮多步只取第一步的数值
                        val ttftMs = stats.ttftMs
                        if (ttftMs != null) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.Clock01, stringResource(R.string.chat_message_usage_ttft_label)) },
                                content = {
                                    Text(
                                        text = stringResource(
                                            R.string.chat_message_usage_ttft,
                                            "${(ttftMs / 1000f).toFixed(1)}s",
                                        )
                                    )
                                }
                            )
                        }
                        if (stats.tps != null) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.Zap, stringResource(R.string.chat_message_usage_speed)) },
                                content = { Text(text = "${stats.tps.toFixed(1)} tok/s") }
                            )
                        }
                        if (stats.durationMillis != null) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.Clock02, stringResource(R.string.chat_message_usage_duration)) },
                                content = { Text(text = "${(stats.durationMillis / 1000f).toFixed(1)}s") }
                            )
                        }
                        // 整轮总耗时（多步工具调用时和上面的单次耗时差别很大）
                        if (stats.totalDurationMillis != null) {
                            StatsItem(
                                icon = { StatsIcon(HugeIcons.Hourglass, "总耗时") },
                                content = { Text(text = "总耗时 ${(stats.totalDurationMillis / 1000f).toFixed(1)}s") }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageDetails(
    stats: NerdStats,
    contextLength: Int?,
    messageCost: Double?,
    conversationCost: Double?,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(vertical = 4.dp),
    ) {
        val total = stats.total
        val cacheHitRate = stats.cacheHitRate
        ContextUsageBar(
            lastUsage = stats.lastUsage,
            contextLength = contextLength,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        // 行内展示的是累计值，这里给出精确数字；步数只在多步时才有意义
        if (stats.steps > 1) {
            UsageDetailRow(stringResource(R.string.chat_message_usage_step_count), stats.steps.toString())
        }
        UsageDetailRow(stringResource(R.string.chat_message_usage_total_input), total.promptTokens.exact())
        if (total.cachedTokens > 0) {
            UsageDetailRow(stringResource(R.string.chat_message_usage_total_cached), total.cachedTokens.exact())
        }
        if (cacheHitRate != null) {
            UsageDetailRow(stringResource(R.string.stats_page_cache_hit_rate), "$cacheHitRate%")
        }
        UsageDetailRow(stringResource(R.string.chat_message_usage_total_output), total.completionTokens.exact())
        if (messageCost != null) {
            UsageDetailRow(stringResource(R.string.chat_message_usage_cost_label), formatCost(messageCost))
        }
        if (conversationCost != null) {
            UsageDetailRow(stringResource(R.string.chat_message_usage_total_cost_label), formatCost(conversationCost))
        }
        stats.ttftMs?.let {
            UsageDetailRow(stringResource(R.string.chat_message_usage_ttft_label), "${(it / 1000f).toFixed(1)}s")
        }
        if (stats.tps != null) UsageDetailRow(stringResource(R.string.chat_message_usage_speed), "${stats.tps.toFixed(1)} tok/s")
        if (stats.durationMillis != null) UsageDetailRow(stringResource(R.string.chat_message_usage_duration), "${(stats.durationMillis / 1000f).toFixed(1)}s")
    }
}

private data class UsageSegment(val label: String, val tokens: Int, val color: Color)

/**
 * 最后一次请求的上下文占用：缓存命中、未命中的输入、输出依次排开，剩下的是窗口里的空余
 */
@Composable
private fun ContextUsageBar(
    lastUsage: TokenUsage,
    contextLength: Int?,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val segments = listOf(
        UsageSegment(stringResource(R.string.chat_message_usage_cached), lastUsage.cachedTokens, colorScheme.primary),
        UsageSegment(
            stringResource(R.string.chat_message_usage_input),
            (lastUsage.promptTokens - lastUsage.cachedTokens).coerceAtLeast(0),
            colorScheme.primary.copy(alpha = 0.45f),
        ),
        UsageSegment(stringResource(R.string.chat_message_usage_output), lastUsage.completionTokens, colorScheme.tertiary),
    ).filter { it.tokens > 0 }
    val contextTokens = lastUsage.promptTokens + lastUsage.completionTokens
    // 窗口未知或已经超出时，占用本身铺满整条
    val capacity = maxOf(contextLength ?: 0, contextTokens, 1)
    val hasFreeSpace = capacity > contextTokens
    val trackColor = colorScheme.surfaceContainerHighest

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.chat_message_usage_context),
                color = LocalContentColor.current.copy(alpha = 0.7f),
                modifier = Modifier.weight(1f),
            )
            if (contextLength != null) {
                val fraction = contextTokens.toFloat() / contextLength
                Text(
                    text = "${contextTokens.formatNumber()} / ${contextLength.formatNumber()} · ${(fraction * 100).toFixed(0)}%",
                    color = if (fraction >= 0.9f) colorScheme.error else Color.Unspecified,
                )
            } else {
                Text(text = contextTokens.exact())
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val gap = 2.dp.toPx()
            val radius = CornerRadius(size.height / 2)
            // 每段之间留出间隔；还有空余时最后一段和空余之间也要留
            val gaps = if (hasFreeSpace) segments.size else segments.size - 1
            val available = size.width - gap * gaps
            var x = 0f
            segments.forEach { segment ->
                if (x >= size.width) return@forEach
                // 太小的段至少画成一个圆点，不然看不出来
                val width = (segment.tokens.toFloat() / capacity * available).coerceAtLeast(size.height)
                drawRoundRect(
                    color = segment.color,
                    topLeft = Offset(x, 0f),
                    size = Size(width.coerceAtMost(size.width - x), size.height),
                    cornerRadius = radius,
                )
                x += width + gap
            }
            if (hasFreeSpace && x < size.width) {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(size.width - x, size.height),
                    cornerRadius = radius,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            segments.forEach { segment ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(segment.color, CircleShape)
                    )
                    Text(
                        text = "${segment.label} ${segment.tokens.exact()}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageDetailRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.Start),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            color = LocalContentColor.current.copy(alpha = 0.7f),
            modifier = Modifier.weight(1f),
        )
        Text(text = value)
    }
}

@Composable
private fun StatsIcon(imageVector: ImageVector, contentDescription: String) {
    Icon(
        imageVector = imageVector,
        contentDescription = contentDescription,
        modifier = Modifier.size(12.dp)
    )
}

/** 统计条的单行容器：组内放不下时只在组内折行，整体仍保持固定的三行分组 */
@Composable
private fun StatsLine(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        content()
    }
}

@Composable
fun StatsItem(
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        icon()
        content()
    }
}

private data class NerdStats(
    /** 各步累计后的用量 */
    val total: TokenUsage,
    /** 最后一次请求自己的用量，用于上下文占用 */
    val lastUsage: TokenUsage,
    val steps: Int,
    val contextTokens: Int,
    /** 累计缓存命中率（百分比，0~100）；服务商没回报缓存时为 null */
    val cacheHitRate: Int?,
    /** 首步首 token 延迟（毫秒）；非流式或旧消息为空 */
    val ttftMs: Long?,
    val durationMillis: Long?,
    /**
     * 整轮总耗时：从这条消息创建到最终完成（含中间的多次工具调用）。
     *
     * durationMillis 只是最后一次请求本身的耗时，多步时数值差别很大。
     */
    val totalDurationMillis: Long?,
    val tps: Float?,
)

private fun UIMessage.nerdStats(usage: TokenUsage): NerdStats {
    val last = lastRequestUsage() ?: usage
    // 旧消息没有记录生成耗时，退回用创建到完成的总时长估算
    val durationMillis = finishedAt?.let { finishedAt ->
        generationTimeMs ?: Duration.between(
            createdAt.toJavaLocalDateTime(),
            finishedAt.toJavaLocalDateTime()
        ).toMillis()
    }?.takeIf { it > 0 }
    // 累计命中率用累计值计算；单步时与最后一次请求的结果相同
    val cacheHitRate = if (usage.cachedTokens > 0 && usage.promptTokens > 0) {
        (usage.cachedTokens * 100f / usage.promptTokens).roundToInt().coerceIn(0, 100)
    } else {
        null
    }
    return NerdStats(
        total = usage,
        lastUsage = last,
        steps = stepCount ?: 1,
        contextTokens = last.promptTokens + last.completionTokens,
        cacheHitRate = cacheHitRate,
        ttftMs = this.ttftMs,
        durationMillis = durationMillis,
        totalDurationMillis = finishedAt?.let { finishedAt ->
            Duration.between(
                createdAt.toJavaLocalDateTime(),
                finishedAt.toJavaLocalDateTime()
            ).toMillis()
        }?.takeIf { it > 0 },
        tps = durationMillis?.let { usage.completionTokens.toFloat() / it * 1000 },
    )
}

private fun Int.exact(): String = NumberFormat.getIntegerInstance().format(this)
