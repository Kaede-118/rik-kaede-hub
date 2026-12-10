package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.utils.JsonInstant

/** 局域网消息卡片里的元数据（来自工具调用入参） */
internal data class LanMessageMeta(
    val from: String,
    val title: String?,
    val summary: String?,
    val note: String?,
    val address: String?,
) {
    companion object {
        /** 容错解析：任何字段缺失都退化成 null，不因为一条坏消息整段渲染失败 */
        fun fromJson(raw: String): LanMessageMeta {
            val obj = runCatching { JsonInstant.parseToJsonElement(raw).jsonObject }.getOrNull()
            fun field(key: String): String? = obj?.get(key)?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.isNotEmpty() }
            return LanMessageMeta(
                from = field("from") ?: "unknown",
                title = field("title"),
                summary = field("summary"),
                note = field("note"),
                address = field("address"),
            )
        }
    }
}

/**
 * 局域网消息卡片。
 *
 * 外部推来的内容以 TOOL 消息落在会话里，这个卡片负责把它和普通工具调用区分开：
 * 卡片内最多显示到半屏高、正文按行截断（不刷屏），点击弹出 BottomSheet 看全文；
 * BottomSheet 的形态与工具调用结果/文本文件预览一致。
 */
@Composable
fun ChatMessageLanMessage(tool: UIMessagePart.Tool, modifier: Modifier = Modifier) {
    val meta = remember(tool.input) { LanMessageMeta.fromJson(tool.input) }
    val body = remember(tool.output) {
        tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
    }
    var showPreview by remember { mutableStateOf(false) }
    // 卡片高度上限：半屏。长正文靠 maxLines 截断，这里再兜一层，防止超长单行撑开
    val maxCardHeight = (LocalConfiguration.current.screenHeightDp * 0.5f).dp

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = body.isNotBlank()) { showPreview = true },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "局域网消息·" + meta.from,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            meta.title?.let {
                Text(text = it, style = MaterialTheme.typography.titleSmall)
            }
            meta.summary?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (body.isNotBlank()) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.heightIn(max = maxCardHeight),
                )
                Text(
                    text = "点击查看全文",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            meta.note?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            meta.address?.let {
                Text(
                    text = "回连：" + it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
    }

    if (showPreview) {
        ModalBottomSheet(onDismissRequest = { showPreview = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "局域网消息·" + meta.from,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                meta.title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                meta.summary?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(text = body, style = MaterialTheme.typography.bodyMedium)
                meta.note?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                meta.address?.let {
                    Text(
                        text = "回连：" + it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}
