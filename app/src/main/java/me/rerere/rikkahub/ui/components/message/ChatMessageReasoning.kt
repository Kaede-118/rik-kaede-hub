package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Idea01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.allRegexesOf
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.AssistantAffectScope
import me.rerere.rikkahub.data.model.replaceRegexes
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtScope
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.utils.extractThinkingTitle
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

enum class ReasoningCardState(val expanded: Boolean) {
    Collapsed(false),
    Preview(true),
    Expanded(true),
}

@Stable
private class ReasoningState(
    val scrollState: ScrollState,
    initialDuration: Duration,
) {
    var expandState by mutableStateOf(ReasoningCardState.Collapsed)
    var duration by mutableStateOf(initialDuration)

    fun onExpandedChange(nextExpanded: Boolean, loading: Boolean) {
        expandState = if (loading) {
            if (nextExpanded) ReasoningCardState.Expanded else ReasoningCardState.Preview
        } else {
            if (nextExpanded) ReasoningCardState.Expanded else ReasoningCardState.Collapsed
        }
    }
}

@Composable
private fun rememberReasoningState(reasoning: UIMessagePart.Reasoning): Pair<ReasoningState, Boolean> {
    val settings = LocalSettings.current
    val loading = reasoning.finishedAt == null
    val scrollState = rememberScrollState()

    val state = remember(reasoning.createdAt) {
        ReasoningState(
            scrollState = scrollState,
            initialDuration = reasoning.finishedAt?.let { it - reasoning.createdAt }
                ?: (Clock.System.now() - reasoning.createdAt)
        )
    }

    LaunchedEffect(reasoning.reasoning, loading) {
        if (loading) {
            if (!state.expandState.expanded && settings.displaySetting.showThinkingContent)
                state.expandState = ReasoningCardState.Preview
            scrollState.animateScrollTo(scrollState.maxValue)
        } else {
            if (state.expandState.expanded) {
                state.expandState = if (settings.displaySetting.autoCloseThinking)
                    ReasoningCardState.Collapsed
                else
                    ReasoningCardState.Expanded
            }
        }
    }

    LaunchedEffect(loading) {
        if (loading) {
            while (isActive) {
                state.duration = (reasoning.finishedAt ?: Clock.System.now()) - reasoning.createdAt
                delay(50)
            }
        }
    }

    return state to loading
}

@Composable
private fun ReasoningContent(
    reasoning: UIMessagePart.Reasoning,
    assistant: Assistant?,
    expandState: ReasoningCardState,
    scrollState: ScrollState,
    fadeHeight: Float,
    loading: Boolean,
) {
    val reasoningRegexes = LocalSettings.current.allRegexesOf(assistant)
    // 流式期间不跑正则：每个 chunk 都全量替换会拖慢重组，生成结束后再处理一次
    val displayReasoning = remember(reasoning.reasoning, reasoningRegexes, loading) {
        if (loading) {
            reasoning.reasoning
        } else {
            reasoning.reasoning.replaceRegexes(
                regexes = reasoningRegexes,
                scope = AssistantAffectScope.ASSISTANT,
                visual = true,
            )
        }
    }
    val isPreview = expandState == ReasoningCardState.Preview
    val fontSizeRatio = LocalSettings.current.displaySetting.fontSizeRatio
    val bodySmall = MaterialTheme.typography.bodySmall
    val reasoningTextStyle = bodySmall.copy(
        fontSize = bodySmall.fontSize * fontSizeRatio,
        lineHeight = bodySmall.lineHeight * fontSizeRatio,
        fontFamily = LocalTextStyle.current.fontFamily,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .let { contentModifier ->
                if (isPreview) {
                    contentModifier
                        .graphicsLayer { alpha = 0.99f }
                        .drawWithCache {
                            val brush = Brush.verticalGradient(
                                startY = 0f,
                                endY = size.height,
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    (fadeHeight / size.height) to Color.Black,
                                    (1 - fadeHeight / size.height) to Color.Black,
                                    1.0f to Color.Transparent
                                )
                            )
                            onDrawWithContent {
                                drawContent()
                                drawRect(
                                    brush = brush,
                                    size = Size(size.width, size.height),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                        }
                        // 折叠预览的高度上限：太高会把正文挤下去，100dp 减到 80dp（约矮 20%）
                        .heightIn(max = 80.dp)
                        .verticalScroll(scrollState)
                } else {
                    contentModifier
                }
            }
    ) {
        val reasoningContent = @Composable {
            MarkdownBlock(
                content = displayReasoning,
                style = reasoningTextStyle,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 思考内容同样不允许直接选中：长按留给消息操作菜单
        reasoningContent()
    }
}

@Composable
fun ChainOfThoughtScope.ChatMessageReasoningStep(
    reasoning: UIMessagePart.Reasoning,
    model: Model?,
    assistant: Assistant?,
    fadeHeight: Float = 64f,
    collapsedAdaptiveWidth: Boolean = false,
    /**
     * 这个思考块是否夹在「工具流」批次里。
     *
     * 在工具流里时外层卡片本身已经占满宽度，思考块跟着全宽、折叠也不回半宽；
     * 独立成一个思考块时，生成中与工具条等宽（全宽），思考结束后才收回半宽。
     */
    inToolStream: Boolean = false,
) {
    val (state, loading) = rememberReasoningState(reasoning)
    val thinkingTitle = reasoning.reasoning.extractThinkingTitle()
    val showThinkingTitle = loading && thinkingTitle != null
    val chatFontFamily = LocalTextStyle.current.fontFamily

    // 折叠态的一行预览：思维链按行切开，只显示当前这一行的开头。
    // 第一行先停 2 秒，之后每 0.5 秒切下一行（不更快）；思考结束回到第一行。
    val previewLines = reasoning.reasoning.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    // 行数会随思维链增长：循环里读最新值，别把它当 LaunchedEffect 的 key，
    // 否则每长一行就重启定时器、index 归零，永远停在第一行。
    val latestPreviewLines = rememberUpdatedState(previewLines)
    var previewIndex by remember(reasoning.createdAt) { mutableStateOf(0) }
    LaunchedEffect(loading, reasoning.createdAt) {
        if (!loading) {
            // 思考结束（或流结束）一律回到第一行，不停在中间那行
            previewIndex = 0
            return@LaunchedEffect
        }
        previewIndex = 0
        // 第一行先停 2 秒，之后每 0.5 秒切下一行
        delay(2_000)
        while (isActive) {
            delay(500)
            val size = latestPreviewLines.value.size
            if (size > 0) previewIndex = (previewIndex + 1) % size
        }
    }
    val previewLine = previewLines.getOrNull(previewIndex)

    // 宽度按「所处容器」判，不再只看折叠/展开：
    // - 在工具流批次里：外层已经全宽，这里恒全宽，折叠也不回半宽；
    // - 独立思考块：思考进行中与工具条等宽（全宽），结束后收回半宽；
    // - 展开态一律全宽（和工具条同宽）。
    // 外层批次卡片感知不到内层的展开（单思考块没有摘要按钮），
    // 所以宽度必须由这一层自己算，交给外层就会「点开了还是半屏」。
    val fullWidth = state.expandState == ReasoningCardState.Expanded || inToolStream || loading
    Box(
        modifier = Modifier.fillMaxWidth(if (fullWidth) 1f else 0.5f),
    ) {
    ControlledChainOfThoughtStep(
        expanded = state.expandState == ReasoningCardState.Expanded,
        onExpandedChange = { state.onExpandedChange(it, loading) },
        // 单思考块比工具行更紧凑：上下内边距 8dp → 3dp，配合上面压紧的两行文字
        verticalPadding = 3.dp,
        icon = {
            Icon(
                imageVector = HugeIcons.Idea01,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.secondary,
            )
        },
        label = {
            if (showThinkingTitle) {
                ReasoningTitle(title = thinkingTitle!!)
            } else {
                // 两行：第一行「思考 · N 秒」，第二行只放预览（单行截断、跟随推进）。
                // 行距比默认更紧：单思考块太高会把正文挤下去，这里按「约矮两成」压过。
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Text(
                        text = stringResource(
                            R.string.deep_thinking_seconds,
                            // 整数秒：小数位每秒都在变，看着抖
                            state.duration.inWholeSeconds.toFloat()
                        ),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = chatFontFamily,
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                        ),
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.shimmer(isLoading = loading),
                    )
                    if (previewLine != null) {
                        Text(
                            text = previewLine,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = chatFontFamily,
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                            ),
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        extra = {
            if (showThinkingTitle && state.duration > 0.seconds) {
                Text(
                    text = state.duration.inWholeSeconds.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = chatFontFamily),
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.shimmer(isLoading = loading),
                )
            }
        },
        collapsedAdaptiveWidth = collapsedAdaptiveWidth,
        contentVisible = state.expandState != ReasoningCardState.Collapsed,
        content = {
            ReasoningContent(
                reasoning = reasoning,
                assistant = assistant,
                expandState = state.expandState,
                scrollState = state.scrollState,
                fadeHeight = fadeHeight,
                loading = loading,
            )
        },
    )
    }
}


@Composable
private fun ReasoningTitle(title: String) {
    val chatFontFamily = LocalTextStyle.current.fontFamily
    AnimatedContent(
        targetState = title,
        transitionSpec = {
            (slideInVertically { height -> height } + fadeIn()).togetherWith(
                slideOutVertically { height -> -height } + fadeOut()
            )
        }
    ) {
        Text(
            text = it,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = chatFontFamily),
            color = MaterialTheme.colorScheme.secondary,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .shimmer(true),
        )
    }
}
