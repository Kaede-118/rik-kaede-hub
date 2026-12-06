package me.rerere.rikkahub.data.model

import me.rerere.ai.core.TokenUsage
import me.rerere.rikkahub.data.datastore.CostSetting
import java.util.Locale

/**
 * 按「元 / 百万 token」估算一次用量的成本。
 *
 * 缓存部分按缓存单价算，剩余输入按输入单价算，输出按输出单价算；未配置单价时返回 0。
 */
fun TokenUsage.estimatedCost(setting: CostSetting): Double {
    if (!setting.isConfigured) return 0.0
    val cached = cachedTokens.coerceAtLeast(0)
    val input = (promptTokens - cached).coerceAtLeast(0)
    val output = completionTokens.coerceAtLeast(0)
    return (
        cached * setting.cachePricePerMillion +
            input * setting.inputPricePerMillion +
            output * setting.outputPricePerMillion
        ) / 1_000_000.0
}

/** 成本的显示格式：人民币符号，按数量级自适应小数位 */
fun formatCost(value: Double): String = when {
    value <= 0.0 -> "¥0"
    value < 0.01 -> String.format(Locale.ROOT, "¥%.4f", value)
    value < 1.0 -> String.format(Locale.ROOT, "¥%.3f", value)
    else -> String.format(Locale.ROOT, "¥%.2f", value)
}
