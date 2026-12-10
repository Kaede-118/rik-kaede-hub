package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import kotlinx.datetime.toLocalDateTime
import me.rerere.ai.ui.isEmptyUIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import me.rerere.rikkahub.ui.components.ui.ThemedAvatarFrame
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.context.LocalSettings
/**
 * 替换消息左侧（助手侧）头像。
 *
 * 中转站里的「电脑发来的」是合成出来的 ASSISTANT 消息：没有 model、没有 assistant、
 * 也没有 name，[ChatMessageAssistantAvatar] 会直接 return，左侧就空着。
 * 谁需要自定义（比如给电脑画一个黑白电脑图标），在外面 provide 这个 Local 即可。
 */
val LocalAssistantAvatarOverride = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

@Composable
fun ChatMessageUserAvatar(
    message: UIMessage,
    avatar: Avatar,
    nickname: String,
    modifier: Modifier = Modifier,
) {
    val settings = LocalSettings.current
    if (message.role == MessageRole.USER && !message.parts.isEmptyUIMessage() && settings.displaySetting.showUserAvatar) {
        // /send name= 插入的用户消息优先显示消息自带名字（官方 /send 的 name 参数）
        val displayName = message.name?.takeIf { it.isNotBlank() }
            ?: nickname.ifEmpty { stringResource(R.string.user_default_name) }
        FramedAvatar(
            frameUrl = settings.displaySetting.themeIcons.avatarFrame(forUser = true),
            frameScale = settings.displaySetting.themeIcons.avatarFrameScale,
            modifier = modifier,
        ) {
            UIAvatar(
                name = displayName,
                modifier = Modifier.size(AVATAR_BASE_SIZE),
                value = avatar,
                loading = false,
            )
        }
    }
}

/**
 * 消息署名：QQ 式排版里显示在正文上方第一行。
 *
 * 用户消息显示昵称（或 /send name= 自带的角色名）；助手消息沿用 showModelName 开关。
 */
@Composable
fun ChatMessageAuthorName(
    message: UIMessage,
    model: Model?,
    assistant: Assistant?,
    nickname: String,
    /** 这一段自己的时间（毫秒）；SNS 式分段渲染时每段各显示一个 */
    timestampMs: Long? = null,
) {
    val settings = LocalSettings.current
    val displayName = when (message.role) {
        MessageRole.USER -> message.name?.takeIf { it.isNotBlank() }
            ?: nickname.ifEmpty { stringResource(R.string.user_default_name) }

        MessageRole.ASSISTANT -> if (settings.displaySetting.showModelName) {
            message.name?.takeIf { it.isNotBlank() }
                ?: assistant?.name?.takeIf { it.isNotBlank() }
                ?: model?.displayName?.takeIf { it.isNotBlank() }
                ?: ""
        } else {
            ""
        }

        else -> ""
    }
    if (displayName.isBlank()) return
    val timeLabel = timestampMs?.let { millis ->
        runCatching {
            val local = kotlinx.datetime.Instant.fromEpochMilliseconds(millis)
                .toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
            "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
        }.getOrNull()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = displayName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (timeLabel != null) {
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
            )
        }
    }
}
/** 头像基准尺寸；主题头像框按此尺寸等比放大叠加 */
private val AVATAR_BASE_SIZE = 42.dp

/**
 * 头像 + 主题头像框。
 *
 * 官方主题用 `.avatar::before` 叠一圈装饰图，尺寸常比头像大（112px 框套 50px 头像），
 * 所以这里不替换头像，而是在外层 Box 里把框放大居中画在上面。
 */
@Composable
private fun FramedAvatar(
    frameUrl: String?,
    frameScale: Float?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (frameUrl.isNullOrBlank()) {
        Box(modifier) { content() }
        return
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        content()
        ThemedAvatarFrame(
            frameUrl = frameUrl,
            avatarSize = AVATAR_BASE_SIZE,
            scale = frameScale,
        )
    }
}

@Composable
fun ChatMessageAssistantAvatar(
    message: UIMessage,
    loading: Boolean,
    model: Model?,
    assistant: Assistant?,
    modifier: Modifier = Modifier,
) {
    val settings = LocalSettings.current
    val showIcon = settings.displaySetting.showModelIcon
    val useAssistantAvatar = settings.displaySetting.useAssistantAvatar || assistant?.useAssistantAvatar == true
    if (message.role != MessageRole.ASSISTANT) return
    // 外部指定了头像（中转站的电脑侧）就直接用它，不再受 model/assistant 是否为空的限制
    LocalAssistantAvatarOverride.current?.let { custom ->
        custom()
        return
    }
    // 助手信息存在就画头像：插话等路径产生的消息可能暂时没有 modelId，
    // 但会话的助手是确定的，不能因此把头像和名字一起吞掉
    if (!(model != null || useAssistantAvatar || assistant != null || !message.name.isNullOrBlank())) return
    // 只画头像；名字交给 ChatMessageAuthorName，放在正文上方第一行
    if (!showIcon) return

    val displayName = message.name?.takeIf { it.isNotBlank() }
        ?: (assistant?.name ?: "").ifEmpty { stringResource(R.string.assistant_page_default_assistant) }

    if (useAssistantAvatar && assistant != null) {
        FramedAvatar(
            frameUrl = settings.displaySetting.themeIcons.avatarFrame(forUser = false),
            frameScale = settings.displaySetting.themeIcons.avatarFrameScale,
            modifier = modifier,
        ) {
            UIAvatar(
                name = displayName,
                modifier = Modifier.size(AVATAR_BASE_SIZE),
                value = assistant.avatar,
                loading = loading,
            )
        }
    } else if (model != null) {
        FramedAvatar(
            frameUrl = settings.displaySetting.themeIcons.avatarFrame(forUser = false),
            frameScale = settings.displaySetting.themeIcons.avatarFrameScale,
            modifier = modifier,
        ) {
            AutoAIIcon(
                name = model.modelId,
                modifier = Modifier.size(AVATAR_BASE_SIZE),
                loading = loading,
            )
        }
    }
}
