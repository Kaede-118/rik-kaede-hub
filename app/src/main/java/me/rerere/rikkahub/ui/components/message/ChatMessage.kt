package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessageAnnotation
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyUIMessage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.hugeicons.stroke.Video01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.AssistantAffectScope
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.model.TRANSPARENT_BUBBLE as TRANSPARENT_BUBBLE_SENTINEL
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkahub.ui.components.richtext.buildMarkdownPreviewHtml
import me.rerere.rikkahub.ui.components.ui.ChainOfThought
import me.rerere.rikkahub.ui.components.ui.Favicon
import me.rerere.rikkahub.ui.components.ui.FaviconRow
import me.rerere.rikkahub.ui.components.ui.toComposeColor
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.data.emoji.EmojiManager
import me.rerere.rikkahub.ui.components.message.tools.toolDisplayName
import me.rerere.rikkahub.data.model.EmojiPlaceholder
import me.rerere.rikkahub.data.model.EmojiSegment
import me.rerere.rikkahub.ui.components.message.extractVideoCallArchiveSessionId
import me.rerere.rikkahub.ui.components.message.VideoCallArchiveCard
import me.rerere.rikkahub.ui.context.LocalWorkspaceId
import me.rerere.rikkahub.ui.theme.LocalChatFontFamily
import me.rerere.rikkahub.ui.theme.LocalMaterialMode
import me.rerere.rikkahub.ui.theme.isGlass
import me.rerere.rikkahub.ui.theme.isTranslucent
import me.rerere.rikkahub.ui.theme.liquidGlassFill
import me.rerere.rikkahub.ui.theme.liquidGlassHighlight
import me.rerere.rikkahub.ui.theme.rememberChatFontFamily
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.openUrl
import me.rerere.rikkahub.utils.toMessageTimeString
import me.rerere.rikkahub.utils.urlDecode
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import kotlinx.datetime.toInstant
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ui.charts.ChartCard
import me.rerere.ui.charts.ChartSpec
import me.rerere.ui.webview.WebViewContentCache
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import me.rerere.rikkahub.data.st.regex.RegexPlacement
import me.rerere.rikkahub.data.st.regex.RegexScript
import me.rerere.rikkahub.data.st.regex.mergeActiveRegexScripts
import me.rerere.rikkahub.data.st.runtime.TavernRuntimeManager
import me.rerere.rikkahub.ui.components.richtext.rememberStRegexedText
import kotlin.uuid.Uuid

@Composable
fun ChatMessage(
    node: MessageNode,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    model: Model? = null,
    assistant: Assistant? = null,
    // 会话级注入 ID（页面能拿到时传入，正则预设组靠它激活）
    extraModeInjectionIds: Set<Uuid> = emptySet(),
    lastMessage: Boolean = false,
    // 消息深度：0 = 最新一条，向前递增。正则脚本（尤其前端卡的 HTML 注入）
    // 用 minDepth/maxDepth 限定生效范围，必须传真实值，否则 maxDepth 失效、
    // 历史消息会被重复注入 HTML。
    messageDepth: Int = 0,
    onFork: () -> Unit,
    onRegenerate: () -> Unit,
    /** 长按菜单里选了「引用」：把这条消息交给上层做输入框引用条 */
    /** 引用回调：第二个参数是正文 part 在 message.parts 里的下标（null = 整条消息） */
    onQuoteMessage: ((UIMessage, Int?) -> Unit)? = null,
    /** 点引用条跳到被引用的那条消息；为 null 时引用条不可点 */
    onJumpToMessage: ((Uuid) -> Unit)? = null,
    onImpersonate: (() -> Unit)? = null,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onUpdate: (MessageNode) -> Unit,
    onRequestMultiSelect: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onTranslate: ((UIMessage, Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    /** 会话累计到本条消息为止的总成本（元）；拿不到时为空 */
    conversationCost: Double? = null,
    /** 原生模式（NATIVE）传 false：不建 WebView，卡片按纯文本显示。 */
    renderCards: Boolean = true,
    /** 是否允许左滑引用（多选模式下关掉，让位给点选遮罩） */
    enableSwipeQuote: Boolean = true,
    /** 是否显示气泡下方的操作条（复制/编辑/重生成/更多）；中转站这类只读列表传 false */
    showActionBar: Boolean = true,
    /** 长按菜单只留精简项；同样给只读列表用 */
    minimalActions: Boolean = false,
    /** 精简菜单里的「打开文件 / 打开所在文件夹」 */
    onOpenFile: (() -> Unit)? = null,
    onOpenFolder: (() -> Unit)? = null,
) {
    val message = node.messages[node.selectIndex]
    val fullSettings = LocalSettings.current
    val settings = fullSettings.displaySetting
    val knownEmojiNames = remember(fullSettings.emojis) {
        fullSettings.emojis.map { it.name }.toSet()
    }
    val chatFontFamily = LocalChatFontFamily.current ?: rememberChatFontFamily(settings)
    val textStyle = LocalTextStyle.current.copy(
        fontSize = LocalTextStyle.current.fontSize * settings.fontSizeRatio,
        lineHeight = LocalTextStyle.current.lineHeight * settings.fontSizeRatio,
        fontFamily = chatFontFamily
    )
    var showActionsSheet by remember { mutableStateOf(false) }
    var showSelectCopySheet by remember { mutableStateOf(false) }
    val navController = LocalNavController.current
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            // 长按整条消息 → 操作面板（文本区域仍优先给选择）
            .combinedClickable(
                onClick = {},
                onLongClick = { showActionsSheet = true },
            ),
        horizontalAlignment = if (message.role == MessageRole.USER) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // 生成中且还没有正文：等待态必须贴在工具块/正文下面。
        // 统计行生成中会占位 48dp，等待态一旦排在它后面，就会出现一大段空白，
        // 看起来像是工具块被甩去贴着上面的用户消息。
        val showWaitingPlaceholder = loading &&
            message.role == MessageRole.ASSISTANT &&
            message.parts.none { it is UIMessagePart.Text }

        if (!message.parts.isEmptyUIMessage()) {
            val isUserMessage = message.role == MessageRole.USER
            val segments = remember(message.parts) { message.parts.toChatSegments() }
            val contentSegments = segments.filterIsInstance<ChatSegment.Content>()
            val allSteps = segments.filterIsInstance<ChatSegment.Tools>().flatMap { it.steps }

            // SNS 式分段：每段正文单独一条「头像 + 署名 + 时间 + 气泡」，连续工具压成一行
            CompositionLocalProvider(
                LocalTextStyle provides textStyle,
                LocalWorkspaceId provides assistant?.workspaceId?.toString(),
            ) {
                // 一条消息带 3 张以上图片时只显示第一张，后面用「+N」展开，免得刷屏
                val totalImages = message.parts.count { it is UIMessagePart.Image }
                var imagesExpanded by remember { mutableStateOf(false) }
                // 当前渲染到第几张图片（按消息里出现的顺序，折叠时据此只放行第一张）
                var imageOrdinal = 0

                segments.forEachIndexed { segIndex, segment ->
                    // 提问单独成一组（只有一步，不会折叠），保证问题一直看得见
                    if (segment is ChatSegment.AskUser) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            if (!isUserMessage) Spacer(Modifier.width(50.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                ChainOfThought(
                                    modifier = Modifier.animateContentSize(),
                                    steps = listOf(ThinkingStep.ToolStep(segment.tool)),
                                ) { step ->
                                    if (step is ThinkingStep.ToolStep) {
                                        ChatMessageToolStep(
                                            tool = step.tool,
                                            loading = loading && !step.tool.isExecuted,
                                            assistant = assistant,
                                            onToolAnswer = onToolAnswer,
                                            generationActive = loading,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (segment is ChatSegment.Tools) {
                        // 只有工具、没有正文的助手消息（比如被插话打断）：补头像 + 名字，
                        // 否则这条消息在视觉上没有归属
                        // 只在「消息已结束、又没有正文」时补头（被插话打断的悬空工具块）；
                        // 生成中由等待态带头像，这里补了会在正文出现后突然消失
                        if (!isUserMessage && contentSegments.isEmpty() && segIndex == 0 && !loading) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ChatMessageAssistantAvatar(
                                    message = message,
                                    loading = loading,
                                    model = model,
                                    assistant = assistant,
                                )
                                ChatMessageAuthorName(
                                    message = message,
                                    model = model,
                                    assistant = assistant,
                                    nickname = settings.userNickname,
                                )
                            }
                        }
                        // 与正文同缩进：左侧留出头像宽度，避免摘要行顶到最左
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            if (!isUserMessage) Spacer(Modifier.width(50.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                // 这一批工具后面还没有正文 → 说明是当前正在跑的批次，
                                // 直接逐条展开显示；等正文出现后自动折叠回一行摘要
                                val hasContentAfter = segments
                                    .drop(segIndex + 1)
                                    .any { it is ChatSegment.Content }
                                MessageToolsSummary(
                                    steps = segment.steps,
                                    loading = loading,
                                    assistant = assistant,
                                    model = model,
                                    onToolApproval = onToolApproval,
                                    onToolAnswer = onToolAnswer,
                                    startExpanded = loading && !hasContentAfter,
                                )
                            }
                        }
                    } else {
                        val content = segment as ChatSegment.Content
                        // 多图折叠：折叠时只渲染第一张图，其余图片不参与布局
                        val isImagePart = content.part is UIMessagePart.Image
                        val currentImageOrdinal =
                            if (isImagePart) imageOrdinal.also { imageOrdinal += 1 } else null
                        if (isImagePart && totalImages >= 3 && !imagesExpanded && currentImageOrdinal != 0) {
                            return@forEachIndexed
                        }
                        // 两种排版：
                        // - 默认：气泡贴边，头像只出现在对方那一侧
                        // - 三列：头像 | 气泡 | 头像，气泡被夹在中间，不会横跨到对方头像下方
                        val threeColumn = settings.threeColumnBubble
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = if (threeColumn) {
                                Arrangement.Start
                            } else if (isUserMessage) {
                                Arrangement.End
                            } else {
                                Arrangement.Start
                            },
                        ) {
                            if (threeColumn) {
                                // 左列固定宽度：助手头像放这里，用户消息留空
                                Box(modifier = Modifier.width(BUBBLE_SIDE_COLUMN_WIDTH)) {
                                    if (!isUserMessage) {
                                        ChatMessageAssistantAvatar(
                                            message = message,
                                            model = model,
                                            assistant = assistant,
                                            loading = loading,
                                        )
                                    }
                                }
                            } else if (!isUserMessage) {
                                ChatMessageAssistantAvatar(
                                    message = message,
                                    model = model,
                                    assistant = assistant,
                                    loading = loading,
                                )
                                Spacer(Modifier.width(8.dp))
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = if (isUserMessage) Alignment.End else Alignment.Start,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ChatMessageAuthorName(
                                        message = message,
                                        model = model,
                                        assistant = assistant,
                                        nickname = settings.userNickname,
                                        timestampMs = if (isUserMessage) {
                                            // 用户消息用创建时间，跟下方操作条保持一致
                                            message.createdAt.toInstant(
                                                kotlinx.datetime.TimeZone.currentSystemDefault()
                                            ).toEpochMilliseconds()
                                        } else {
                                            // 助手消息每段用自己首次出现的真实时间
                                            message.partTimestamps.getOrNull(content.index)
                                                ?.takeIf { it > 0 }
                                                ?: message.createdAt.toInstant(
                                                    kotlinx.datetime.TimeZone.currentSystemDefault()
                                                ).toEpochMilliseconds()
                                        },
                                    )

                                }



                                // 引用条只挂在消息的第一个正文段上，不能每段都画一遍。
                                // 不能按 part 索引判断：带 reasoning 的消息正文在 index 1，那样永远画不出来。
                                if (content === contentSegments.firstOrNull()) {
                                    message.replyTo?.let { reply ->
                                        ChatMessageQuote(
                                            reply = reply,
                                            onJump = onJumpToMessage?.let { jump ->
                                                { jump(reply.messageId) }
                                            },
                                        )
                                    }
                                }

                                val partBlock: @Composable () -> Unit = {
                                    MessagePartsBlock(
                                    assistant = assistant,
                                    extraModeInjectionIds = extraModeInjectionIds,
                                    messageDepth = messageDepth,
                                    role = message.role,
                                    parts = listOf(content.part),
                                    annotations = message.annotations,
                                    loading = loading,
                                    isStreamingMessage = loading && message.finishedAt == null,
                                    model = model,
                                    onToolApproval = onToolApproval,
                                    onToolAnswer = onToolAnswer,
                                    onUserMessageClick = if (message.role == MessageRole.USER) onEdit else null,
                                    onUserMessageLongClick = { showActionsSheet = true },
                                    renderCards = renderCards,
                                        messageKey = node.id.toString(),
                                    )
                                }
                                // 手势下沉到单个正文气泡：只有被滑的这一段位移，
                                // 思考条 / 操作条 / 用量条这些兄弟节点不动。
                                val partIndexForQuote = message.parts
                                    .indexOfFirst { it === content.part }
                                    .takeIf { it >= 0 }
                                if (content.part is UIMessagePart.Text && onQuoteMessage != null) {
                                    SwipeToQuoteBox(
                                        enabled = enableSwipeQuote,
                                        alignEnd = isUserMessage,
                                        onQuote = { onQuoteMessage?.invoke(message, partIndexForQuote) },
                                    ) {
                                        partBlock()
                                    }
                                } else {
                                    partBlock()
                                }

                                // 多图折叠的「+N / 收起」入口：折叠时第一张图后面显示 +N，
                                // 展开后原来的 +N 位置和最后一张图后面都显示「收起」
                                if (isImagePart && totalImages >= 3) {
                                    val isFirstImage = currentImageOrdinal == 0
                                    val isLastImage = currentImageOrdinal == totalImages - 1
                                    when {
                                        imagesExpanded && (isFirstImage || isLastImage) -> {
                                            ChatMessageImageToggleChip(
                                                text = "收起",
                                                onClick = { imagesExpanded = false },
                                            )
                                        }

                                        !imagesExpanded && isFirstImage -> {
                                            ChatMessageImageToggleChip(
                                                text = "+" + (totalImages - 1),
                                                onClick = { imagesExpanded = true },
                                            )
                                        }
                                    }
                                }
                            }

                            if (threeColumn) {
                                // 右列固定宽度：用户头像放这里，助手消息留空。
                                // 两边都占住，气泡才真正被夹在中间。
                                Box(modifier = Modifier.width(BUBBLE_SIDE_COLUMN_WIDTH)) {
                                    if (isUserMessage) {
                                        ChatMessageUserAvatar(
                                            message = message,
                                            avatar = settings.userAvatar,
                                            nickname = settings.userNickname,
                                        )
                                    }
                                }
                            } else if (isUserMessage) {
                                Spacer(Modifier.width(8.dp))
                                ChatMessageUserAvatar(
                                    message = message,
                                    avatar = settings.userAvatar,
                                    nickname = settings.userNickname,
                                )
                            }
                        }
                    }
                }

                message.translation?.let { translation ->
                    CollapsibleTranslationText(
                        content = translation,
                        onClickCitation = {}
                    )
                }
            }
        }

        // 等待态紧跟助手内容（工具块/正文之后）：必须排在统计行占位之前，
        // 否则生成中会空出 48dp，工具块看起来就不贴着助手气泡了
        if (showWaitingPlaceholder) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.Start,
            ) {
                ChatMessageAssistantAvatar(
                    message = message,
                    model = model,
                    assistant = assistant,
                    loading = loading,
                )
                Spacer(Modifier.width(8.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // 只留署名，不写「正在撰写」之类文字，视觉上安静一点
                    ChatMessageAuthorName(
                        message = message,
                        model = model,
                        assistant = assistant,
                        nickname = settings.userNickname,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 气泡里只放省略号动画
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            WaitingDots(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                        // 「等待模型响应」只指请求发出到开始出 token 这段；
                        // 已经在思考/调工具时不算，文字放气泡外
                        val waitingForModel = message.parts.none {
                            it is UIMessagePart.Reasoning || it is UIMessagePart.Tool
                        }
                        if (waitingForModel) {
                            Text(
                                text = stringResource(R.string.chat_phase_waiting_response),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }
        }

        if (!message.parts.isEmptyUIMessage()) {
            // 生成中只有已经出正文才显示操作行，免得它挤在思考/省略号上面
            val hasTextContent = message.parts.any {
                it is UIMessagePart.Text && it.text.isNotBlank()
            }
            // 后台任务结果、局域网注入的消息都不挂操作条：它们既不能编辑也不该重试，
            // 复制出来只有一行 [工具] xxx；到达时间在发送者那一行仍然显示。
            val isInjectedTaskResult = message.parts.isNotEmpty() && message.parts.all {
                it is UIMessagePart.Tool &&
                    (it.toolName == "background_task" || it.toolName == "lan_message")
            }
            val showActions = when {
                !showActionBar -> false
                isInjectedTaskResult -> false
                loading -> hasTextContent
                else -> !message.parts.isEmptyUIMessage()
            }

            val motionScheme = MaterialTheme.motionScheme
            AnimatedVisibility(
                visible = showActions,
                enter = slideInVertically(motionScheme.defaultSpatialSpec()) { it / 2 } +
                    fadeIn(motionScheme.defaultEffectsSpec()),
                exit = slideOutVertically(motionScheme.fastSpatialSpec()) { it / 2 } +
                    fadeOut(motionScheme.fastEffectsSpec())
            ) {
                Column(
                    modifier = Modifier
                        // 撑满父宽度：左缘按气泡缩进，右缘不受气泡那一栏的边界限制
                        .fillMaxWidth()
                        .animateContentSize()
                        // 操作条与气泡左缘对齐（助手侧有头像/侧栏占位）
                        .padding(start = if (settings.threeColumnBubble) BUBBLE_SIDE_COLUMN_WIDTH else 50.dp)
                ) {
                    ChatMessageActionButtons(
                        message = message,
                        onlyEdit = lastMessage && loading && !message.parts.isEmptyUIMessage(),
                        alignEnd = message.role == MessageRole.USER,
                        onRegenerate = onRegenerate,
                        onEdit = onEdit,
                        onImpersonate = onImpersonate,
                        node = node,
                        onUpdate = onUpdate,
                        onOpenActionSheet = {
                            showActionsSheet = true
                        },
                        onTranslate = onTranslate,
                        onClearTranslation = onClearTranslation
                    )
                }
            }

            EditedFilesList(
                parts = message.parts,
                assistant = assistant,
            )

            ProvideTextStyle(textStyle) {
                ChatMessageNerdLine(
                message = message,
                conversationCost = conversationCost,
                generating = loading,
                // 用量行同样与气泡左缘对齐，不要顶到屏幕边
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (settings.threeColumnBubble) BUBBLE_SIDE_COLUMN_WIDTH else 50.dp),
            )
            }
        }

    }
    if (showActionsSheet) {
        ChatMessageActionsSheet(
            // 只读列表只要复制和删除；复制沿用调用方传进来的 onShare（中转站里它就是「复制」）
            minimal = minimalActions,
            onCopy = if (minimalActions) onShare else null,
            onInject = if (minimalActions) onImpersonate else null,
            onOpen = if (minimalActions) onOpenFile else null,
            onOpenFolder = if (minimalActions) onOpenFolder else null,
            message = message,
            onEdit = onEdit,
            onDelete = onDelete,
            onShare = onShare,
            onFork = onFork,
            model = model,
            onMultiSelect = onRequestMultiSelect,
            onSelectAndCopy = {
                showSelectCopySheet = true
            },
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            // 操作条上的「引用」引用整条消息（第一段正文），不放 part 索引
            onQuote = onQuoteMessage?.let { callback -> { callback(message, null) } },
            // 长按菜单不再提供「网页视图预览」：它的用途可以忽略，
            // 点开只是把正文渲染一遍，反而多一层导航。
            onDismissRequest = {
                showActionsSheet = false
            }
        )
    }

    if (showSelectCopySheet) {
        ChatMessageCopySheet(
            message = message,
            onDismissRequest = {
                showSelectCopySheet = false
            }
        )
    }
}

/**
 * 多图消息的「+N / 收起」小胶囊。
 *
 * 折叠态只显示第一张图，胶囊显示剩余张数；展开后同一位置与最后一张图后面各放一个「收起」。
 */
/**
 * 等待态省略号：三个点按 150ms 相位错开依次亮起，900ms 一轮。
 *
 * 原来是写死的 "•••"，在「模型还没吐第一个字」的那几秒里看起来像界面卡死了。
 * 只动透明度、不动布局尺寸，所以不会引起气泡宽度跳动。
 */
@Composable
private fun WaitingDots(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "waiting-dots")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            Text(
                text = "•",
                modifier = Modifier.alpha(transition.waitingDotAlpha(index)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 单个点的呼吸曲线：0~150ms 由暗到亮，150~300ms 由亮回暗，其余时间保持暗。
 * [index] 决定相位偏移，三个点因此看起来是「依次亮起」而不是一起闪。
 */
@Composable
private fun InfiniteTransition.waitingDotAlpha(index: Int): Float =
    animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 900
                0.25f at 0
                1f at 150
                0.25f at 300
            },
            initialStartOffset = StartOffset(index * 150),
        ),
        label = "waiting-dot-$index",
    ).value

@Composable
private fun ChatMessageImageToggleChip(
    text: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

// 思考链折叠时默认保留的尾部步骤数
private const val COLLAPSED_VISIBLE_STEPS = 2

/** 提问工具的 toolName；必须单独成段，不能跟着工具组折叠（否则用户看不到问题） */
private const val ASK_USER_TOOL_NAME = "ask_user"

/** 三列布局里左右两侧头像列的宽度 */
private val BUBBLE_SIDE_COLUMN_WIDTH = 50.dp

@OptIn(FlowPreview::class)
/** 手机端 SNS 分段：一段正文，或一组连续的工具调用 */
private sealed interface ChatSegment {
    data class Content(val part: UIMessagePart, val index: Int) : ChatSegment
    data class Tools(val steps: List<ThinkingStep>) : ChatSegment
    /**
     * 提问工具单独成段。
     *
     * 它混在工具组里时，步骤一多就会跟着折叠，用户看不到问题、也就没法回答；
     * 单独包成一组（只有一步）就不会折叠。
     */
    data class AskUser(val tool: UIMessagePart.Tool) : ChatSegment
}

/** 按渲染顺序把 parts 切成段（复用 groupMessageParts 的分组规则） */
private fun List<UIMessagePart>.toChatSegments(): List<ChatSegment> =
    groupMessageParts().flatMap { block ->
        when (block) {
            is MessagePartBlock.ContentBlock -> listOf(ChatSegment.Content(block.part, block.index))
            is MessagePartBlock.ChartBlock -> listOf(ChatSegment.Content(block.tool, block.index))
            is MessagePartBlock.LanMessageBlock -> listOf(ChatSegment.Content(block.tool, block.index))
            is MessagePartBlock.ThinkingBlock -> buildList<ChatSegment> {
                val rest = mutableListOf<ThinkingStep>()
                // 后台任务工具带了 note：那是模型写给用户看的说明，单独成段当正文，
                // 否则整条消息只剩折叠的工具条，看上去是空的
                block.steps.forEach { step ->
                    val tool = (step as? ThinkingStep.ToolStep)?.tool
                    // 提问必须一直可见，不能被折叠：抽出来单独成段
                    if (tool != null && tool.toolName == ASK_USER_TOOL_NAME) {
                        add(ChatSegment.AskUser(tool))
                        return@forEach
                    }
                    rest.add(step)
                    val note = tool?.backgroundTaskNote()
                    if (note != null) {
                        add(ChatSegment.Content(UIMessagePart.Text(note), block.steps.indexOf(step)))
                    }
                }
                if (rest.isNotEmpty()) add(ChatSegment.Tools(rest))
            }
        }
    }

/** bg_start / bg_wait 的 note：模型写给用户看的一句话说明 */
private fun UIMessagePart.Tool.backgroundTaskNote(): String? {
    if (toolName != "bg_start" && toolName != "bg_wait") return null
    return runCatching {
        inputAsJson().jsonObject["note"]?.jsonPrimitive?.content
    }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}

/** 一行摘要文本：思考（×N）· 工具名 ×N，按出现顺序 */
private fun summarizeThinkingSteps(steps: List<ThinkingStep>, loading: Boolean): String {
    val chips = mutableListOf<String>()
    var thinkingCount = 0
    val order = mutableListOf<String>()
    val counts = mutableMapOf<String, Int>()

    steps.forEach { step ->
        when (step) {
            is ThinkingStep.ReasoningStep -> thinkingCount += 1
            is ThinkingStep.ToolStep -> {
                val label = toolDisplayName(step.tool.toolName, step.tool.input)
                if (!counts.containsKey(label)) order.add(label)
                counts[label] = (counts[label] ?: 0) + 1
            }

            is ThinkingStep.ServerToolStep -> {
                val label = toolDisplayName(step.tool.toolName, step.tool.input)
                if (!counts.containsKey(label)) order.add(label)
                counts[label] = (counts[label] ?: 0) + 1
            }
        }
    }

    if (thinkingCount > 0) {
        val label = if (loading) "思考中" else "思考"
        chips.add(if (thinkingCount > 1) label + " ×" + thinkingCount else label)
    }
    order.forEach { label ->
        val count = counts[label] ?: 1
        chips.add(if (count > 1) label + " ×" + count else label)
    }
    return chips.joinToString(" · ")
}

/**
 * 一批工具调用。
 *
 * 折叠时只占一行摘要（「思考 ×2 · 计算器」），点开直接是全部步骤，不再二次折叠；
 * 等待审批的步骤必须展开显示，否则用户看不到审批按钮。
 */
@Composable
private fun MessageToolsSummary(
    steps: List<ThinkingStep>,
    loading: Boolean,
    assistant: Assistant?,
    model: Model?,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)?,
    onToolAnswer: ((toolCallId: String, String) -> Unit)?,
    /** 点实时状态直接展开时用 */
    startExpanded: Boolean = false,
) {
    if (steps.isEmpty()) return
    val summary = remember(steps, loading) { summarizeThinkingSteps(steps, loading) }
    // 只有一步思考时，直接用原生的「思考了 x 秒」步骤，点一次就能看正文
    val singleReasoning = steps.size == 1 && steps[0] is ThinkingStep.ReasoningStep
    val settings = LocalSettings.current
    val isReasoningOnlyBlock = steps.fastAll { it is ThinkingStep.ReasoningStep }
    ChainOfThought(
        // 只有「单思考块」固定占正文一半宽：它的秒数每 50ms 刷新一次，
        // 自适应宽度会跟着「思考了 1 秒 / 2 秒」来回抽，边缘左右跳。
        // 多步骤/工具块保持原来的自适应行为。
        modifier = Modifier.animateContentSize(),
        // 不要给单思考块限宽。
        //
        // 限宽本来是为了「秒数每 50ms 刷新导致卡片边缘抽动」，但单思考块的展开是
        // **步骤级**的（ChainOfThought 自己没有折叠按钮、expanded 恒为 false），
        // 限宽会一直生效，展开后正文就被挤在半个屏宽里。
        // 固定全宽同样能防抽动（宽度不再随内容变化），还能和其他工具条对齐。
        // 单思考块不参与限宽：它的展开是内层状态，外层卡片感知不到，
        // 一限就变成「点开了还是半屏」。多步骤批次才用 0.5f（点开时外层知道）。
        // 卡片本身恒全宽，半宽/全宽全部由里面的思考块自己按容器判断：
        // 卡片再收一半，内层就变成「半屏的半屏」，反而对不齐工具条
        collapsedWidthFraction = 1f,
        steps = steps,
        summaryText = if (singleReasoning) null else summary,
        initiallyExpanded = startExpanded,
        collapsedAdaptiveWidth = !singleReasoning,
        cardColors = CardDefaults.cardColors(
            containerColor = customBubbleColor(
                custom = settings.displaySetting.thinkingBubbleColor,
                fallback = MaterialTheme.colorScheme.surfaceContainerHigh,
                alpha = settings.displaySetting.bubbleOpacity,
            ),
        ),
    ) { step ->
        when (step) {
            is ThinkingStep.ReasoningStep -> {
                key(step.reasoning.createdAt) {
                    ChatMessageReasoningStep(
                        reasoning = step.reasoning,
                        model = model,
                        assistant = assistant,
                        // 折叠态跟着批次的半屏宽走，不再自适应，避免宽度跳动
                        collapsedAdaptiveWidth = false,
                        // 批次里夹着工具就是工具流：外层全宽，思考块恒全宽
                        inToolStream = !isReasoningOnlyBlock,
                    )
                }
            }

            is ThinkingStep.ToolStep -> {
                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                    ChatMessageToolStep(
                        tool = step.tool,
                        loading = loading && !step.tool.isExecuted,
                        assistant = assistant,
                        onToolApproval = onToolApproval,
                        onToolAnswer = onToolAnswer,
                        generationActive = loading,
                        // 同批里后面还有没跑完的工具 → 视为「下一步已经开始」
                        nextStepStarted = steps.any { other ->
                            other is ThinkingStep.ToolStep &&
                                other.tool !== step.tool &&
                                !other.tool.isExecuted
                        },
                    )
                }
            }

            is ThinkingStep.ServerToolStep -> {
                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                    ChatMessageServerToolStep(tool = step.tool)
                }
            }
        }
    }
}

@Composable
private fun MessagePartsBlock(
    assistant: Assistant?,
    extraModeInjectionIds: Set<Uuid> = emptySet(),
    messageDepth: Int,
    role: MessageRole,
    model: Model?,
    parts: List<UIMessagePart>,
    annotations: List<UIMessageAnnotation>,
    loading: Boolean,
    // 仅当这条消息本身还在生成时为 true，历史消息恒为 false
    isStreamingMessage: Boolean = false,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onUserMessageClick: (() -> Unit)? = null,
    // 用户气泡自己消费了点击，长按必须由气泡自己转给消息操作面板
    onUserMessageLongClick: (() -> Unit)? = null,
    messageKey: String = "",
    renderCards: Boolean = true,
) {
    val context = LocalContext.current
    // 消息输出HapticFeedback
    val hapticFeedback = LocalHapticFeedback.current
    val settings = LocalSettings.current
    val partsState by rememberUpdatedState(parts)

    val handleClickCitation: (String) -> Unit = remember {
        handler@{ citationId ->
            partsState.forEach { part ->
                if (part is UIMessagePart.Tool && part.toolName == "search_web" && part.isExecuted) {
                    val outputText = part.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                    val items =
                        runCatching { JsonInstant.parseToJsonElement(outputText).jsonObject["items"]?.jsonArray }.getOrNull()
                            ?: return@forEach
                    items.forEach { item ->
                        val id = item.jsonObject["id"]?.jsonPrimitive?.content ?: return@forEach
                        val url = item.jsonObject["url"]?.jsonPrimitive?.content ?: return@forEach
                        if (citationId == id) {
                            context.openUrl(url)
                            return@handler
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(settings.displaySetting) {
        snapshotFlow { partsState }
            .debounce(50.milliseconds)
            .collect { parts ->
                if (parts.isNotEmpty() && loading && settings.displaySetting.enableMessageGenerationHapticEffect) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                }
            }
    }

    // Render parts in original order (group thinking/tool as chain-of-thought)
    val groupedParts = remember(parts) { parts.groupMessageParts() }

    // 三源合并的 ST 正则（全局 + 预设内嵌 + 卡内嵌）：显示层在此统一收口
    val stRegexScripts = remember(
        assistant?.id,
        assistant?.regexes,
        assistant?.tavernData,
        settings.globalRegexes,
        settings.modeInjections,
        settings.huadengSettings.tavernPresets,
        extraModeInjectionIds,
    ) {
        mergeActiveRegexScripts(settings, assistant, extraModeInjectionIds)
    }
    val stUserName = remember(settings.personas, settings.activePersonaId, settings.displaySetting.userNickname) {
        settings.personas.firstOrNull { it.id == settings.activePersonaId }?.name
            ?: settings.displaySetting.userNickname.ifBlank { "User" }
    }
    groupedParts.fastForEach { block ->
        when (block) {
            is MessagePartBlock.ThinkingBlock -> {
                if (block.steps.isNotEmpty()) {
                    val isReasoningOnlyBlock = block.steps.fastAll { it is ThinkingStep.ReasoningStep }
                    // 等待审批的工具不能折叠起来，否则用户看不到审批按钮，这一轮会一直卡在等待审批
                    val firstPendingIndex = block.steps.indexOfFirst { it is ThinkingStep.ToolStep && it.tool.isPending }
                    val collapsedVisibleCount = if (firstPendingIndex == -1) {
                        COLLAPSED_VISIBLE_STEPS
                    } else {
                        maxOf(COLLAPSED_VISIBLE_STEPS, block.steps.size - firstPendingIndex)
                    }
                    ChainOfThought(
                        modifier = Modifier.animateContentSize(),
                        steps = block.steps,
                        collapsedVisibleCount = collapsedVisibleCount,
                        collapsedAdaptiveWidth = isReasoningOnlyBlock,
                        cardColors = CardDefaults.cardColors(
                            containerColor = customBubbleColor(
                                custom = settings.displaySetting.thinkingBubbleColor,
                                fallback = MaterialTheme.colorScheme.surfaceContainerHigh,
                                alpha = settings.displaySetting.bubbleOpacity,
                            ),
                        ),
                    ) { step ->
                        when (step) {
                            is ThinkingStep.ReasoningStep -> {
                                key(step.reasoning.createdAt) {
                                    ChatMessageReasoningStep(
                                        reasoning = step.reasoning,
                                        model = model,
                                        assistant = assistant,
                                        collapsedAdaptiveWidth = isReasoningOnlyBlock,
                                        inToolStream = !isReasoningOnlyBlock,
                                    )
                                }
                            }

                            is ThinkingStep.ToolStep -> {
                                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                                    ChatMessageToolStep(
                                        tool = step.tool,
                                        loading = loading && !step.tool.isExecuted,
                                        assistant = assistant,
                                        onToolApproval = onToolApproval,
                                        onToolAnswer = onToolAnswer,
                                    )
                                }
                            }

                            is ThinkingStep.ServerToolStep -> {
                                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                                    ChatMessageServerToolStep(tool = step.tool)
                                }
                            }
                        }
                    }
                }
            }

            is MessagePartBlock.ChartBlock -> key(block.index) {
                val spec = remember(block.tool.input) { ChartSpec.fromJson(block.tool.inputAsJson()) }
                spec?.let { ChartCard(spec = it) }
            }

            is MessagePartBlock.LanMessageBlock -> key(block.index) {
                ChatMessageLanMessage(tool = block.tool)
            }

            is MessagePartBlock.ContentBlock -> key(block.index) {
                when (val part = block.part) {
                    is UIMessagePart.Text -> {
                        // 按传入的文本渲染（表情切块后每段单独走一遍同样的气泡逻辑）
                        val renderText: @Composable (String) -> Unit = { segmentText ->
                            if (role == MessageRole.USER) {
                                val materialMode = LocalMaterialMode.current
                                val isGlassBubble = materialMode.isGlass
                                val userBubbleColor = customBubbleColor(
                                    custom = settings.displaySetting.userBubbleColor,
                                    fallback = MaterialTheme.colorScheme.primaryContainer,
                                    alpha = settings.displaySetting.bubbleOpacity,
                                )
                                Surface(
                                    // 头像已经挪到内容区外侧，这里不再需要为头像让位
                                    modifier = Modifier
                                        .animateContentSize()
                                        .themeBubbleBorder(
                                            color = settings.displaySetting.bubbleBorderColor,
                                            width = settings.displaySetting.bubbleBorderWidth,
                                            shadowColor = settings.displaySetting.bubbleShadowColor,
                                            shadowWidth = settings.displaySetting.bubbleShadowWidth,
                                            cornerRadius = settings.displaySetting.bubbleCornerRadius,
                                        ),
                                    shape = RoundedCornerShape(settings.displaySetting.bubbleCornerRadius.dp),
                                    color = when {
                                        isGlassBubble -> Color.Transparent
                                        materialMode.isTranslucent -> userBubbleColor.copy(alpha = userBubbleColor.alpha * 0.72f)
                                        else -> userBubbleColor
                                    },
                                ) {
                                    Box(
                                        modifier = Modifier.combinedClickable(
                                            onClick = { onUserMessageClick?.invoke() },
                                            onLongClick = { onUserMessageLongClick?.invoke() },
                                        )
                                    ) {
                                        BubbleBackgroundImage(
                                            path = settings.displaySetting.userBubbleImagePath,
                                            overlayColor = if (settings.displaySetting.bubbleImageOverlayEnabled) {
                                                customBubbleColor(
                                                    custom = settings.displaySetting.userBubbleColor,
                                                    fallback = MaterialTheme.colorScheme.primaryContainer,
                                                    alpha = 0.55f,
                                                )
                                            } else null,
                                            contentScale = bubbleContentScale(
                                                settings.displaySetting.bubbleBackgroundSize
                                            ),
                                            modifier = Modifier.matchParentSize(),
                                        )
                                        if (isGlassBubble) {
                                            Box(
                                                modifier = Modifier
                                                    .matchParentSize()
                                                    .liquidGlassFill(
                                                        tint = customBubbleColor(
                                                            custom = settings.displaySetting.userBubbleColor,
                                                            fallback = MaterialTheme.colorScheme.primaryContainer,
                                                            alpha = 1f,
                                                        )
                                                    )
                                                    .liquidGlassHighlight()
                                            )
                                        } else if (materialMode.isTranslucent) {
                                            Box(
                                                modifier = Modifier
                                                    .matchParentSize()
                                                    .liquidGlassHighlight(intensity = 0.6f)
                                            )
                                        }
                                        Column(modifier = Modifier.padding(6.dp)) {
                                            MarkdownBlock(
                                                content = displayStRegexedText(
                                                    raw = segmentText,
                                                    scripts = stRegexScripts,
                                                    assistant = assistant,
                                                    scope = AssistantAffectScope.USER,
                                                    placement = RegexPlacement.USER_INPUT,
                                                    depth = messageDepth,
                                                    userName = stUserName,
                                                    loading = loading,
                                                ),
                                                onClickCitation = handleClickCitation,
                                                renderCards = renderCards,
                                                messageKey = messageKey,
                                                // 生成中的半截 HTML 不交给 WebView，
                                                // 否则会渲染出残缺网页、观感像卡死
                                                                                                                isStreaming = isStreamingMessage,
                                            )
                                        }
                                    }
                                }
                            } else {
                                if (settings.displaySetting.showAssistantBubble) {
                                    val materialMode = LocalMaterialMode.current
                                    val isGlassBubble = materialMode.isGlass
                                    val assistantBubbleColor = customBubbleColor(
                                        custom = settings.displaySetting.assistantBubbleColor,
                                        fallback = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        alpha = settings.displaySetting.bubbleOpacity,
                                    )
                                    Surface(
                                        modifier = Modifier
                                            .animateContentSize()
                                            .themeBubbleBorder(
                                                color = settings.displaySetting.bubbleBorderColor,
                                                width = settings.displaySetting.bubbleBorderWidth,
                                                shadowColor = settings.displaySetting.bubbleShadowColor,
                                                shadowWidth = settings.displaySetting.bubbleShadowWidth,
                                                cornerRadius = settings.displaySetting.bubbleCornerRadius,
                                            ),
                                        shape = RoundedCornerShape(settings.displaySetting.bubbleCornerRadius.dp),
                                        color = when {
                                            isGlassBubble -> Color.Transparent
                                            materialMode.isTranslucent -> assistantBubbleColor.copy(alpha = assistantBubbleColor.alpha * 0.72f)
                                            else -> assistantBubbleColor
                                        },
                                    ) {
                                        Box {
                                            BubbleBackgroundImage(
                                                path = settings.displaySetting.assistantBubbleImagePath,
                                                overlayColor = if (settings.displaySetting.bubbleImageOverlayEnabled) {
                                                    customBubbleColor(
                                                        custom = settings.displaySetting.assistantBubbleColor,
                                                        fallback = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                        alpha = 0.55f,
                                                    )
                                                } else null,
                                                contentScale = bubbleContentScale(
                                                    settings.displaySetting.bubbleBackgroundSize
                                                ),
                                                modifier = Modifier.matchParentSize(),
                                            )
                                            if (isGlassBubble) {
                                                Box(
                                                    modifier = Modifier
                                                        .matchParentSize()
                                                        .liquidGlassFill(
                                                            tint = customBubbleColor(
                                                                custom = settings.displaySetting.assistantBubbleColor,
                                                                fallback = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                                alpha = 1f,
                                                            )
                                                        )
                                                        .liquidGlassHighlight()
                                                )
                                            } else if (materialMode.isTranslucent) {
                                                Box(
                                                    modifier = Modifier
                                                        .matchParentSize()
                                                        .liquidGlassHighlight(intensity = 0.6f)
                                                )
                                            }
                                            Column(modifier = Modifier.padding(6.dp)) {
                                                MarkdownBlock(
                                                    content = displayStRegexedText(
                                                        raw = segmentText,
                                                        scripts = stRegexScripts,
                                                        assistant = assistant,
                                                        scope = AssistantAffectScope.ASSISTANT,
                                                        placement = RegexPlacement.AI_OUTPUT,
                                                        depth = messageDepth,
                                                        userName = stUserName,
                                                        loading = loading,
                                                    ),
                                                    onClickCitation = handleClickCitation,
                                                    renderCards = renderCards,
                                                    messageKey = messageKey,
                                                                                                    isStreaming = isStreamingMessage,
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    MarkdownBlock(
                                        content = displayStRegexedText(
                                            raw = segmentText,
                                            scripts = stRegexScripts,
                                            assistant = assistant,
                                            scope = AssistantAffectScope.ASSISTANT,
                                            placement = RegexPlacement.AI_OUTPUT,
                                            depth = messageDepth,
                                            userName = stUserName,
                                            loading = loading,
                                        ),
                                        onClickCitation = handleClickCitation,
                                        renderCards = renderCards,
                                        messageKey = messageKey,
                                        // 生成中不渲染卡片：正文里的 <article> 之类
                                        // 会被判成卡片，而它是半截的
                                                                                        isStreaming = isStreamingMessage,
                                        modifier = Modifier
                                            .animateContentSize()
                                    )
                                }
                            }
                        }

                        // 流式生成期间不启用 SelectionContainer：Markdown 在不断重渲染，
                        // 内部可选择的 Text 会频繁注册/注销，与 Compose 选择工具栏在绘制阶段
                        // 对 selectable 列表的排序产生并发修改，导致 ConcurrentModificationException。
                        // 生成结束后内容稳定，再启用文本选择。
                        // 视频通话存档卡片：[VIDEO_CALL_ARCHIVE:<id>] 标记用专用卡片渲染
                        val archiveSessionId = remember(part.text) {
                            extractVideoCallArchiveSessionId(part.text)
                        }
                        // 只有真实存在的表情才切段；代码块里的占位符原样保留
                        val knownEmojiNames = remember(settings.emojis) {
                            settings.emojis.map { it.name }.toSet()
                        }
                        val emojiSegments = remember(part.text, knownEmojiNames) {
                            EmojiPlaceholder.parse(part.text, knownEmojiNames)
                        }
                        val hasEmoji = emojiSegments.any { it is EmojiSegment.Emoji }
                        if (archiveSessionId != null) {
                            VideoCallArchiveCard(sessionId = archiveSessionId)
                        } else if (hasEmoji) {
                            // 正文按占位符切段：文本段各自一个气泡，表情图独立于气泡之外
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = if (role == MessageRole.USER) Alignment.End else Alignment.Start,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                emojiSegments.forEachIndexed { index, segment ->
                                    when (segment) {
                                        is EmojiSegment.Text -> {
                                            val visible = segment.text.trim()
                                            if (visible.isNotEmpty()) {
                                                key(index) {
                                                    // 气泡里的文本不允许直接选中：长按留给操作菜单
                                                    renderText(visible)
                                                }
                                            }
                                        }

                                        is EmojiSegment.Emoji -> key(index) {
                                            ChatMessageEmoji(
                                                name = segment.name,
                                                alignEnd = role == MessageRole.USER,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            // 气泡里的文本不允许直接选中：长按留给操作菜单
                            renderText(part.text)
                        }
                    }
                    is UIMessagePart.Video -> {
                        ChatMessageMediaTile(
                            icon = HugeIcons.Video01,
                            onClick = { context.openLocalFile(part.url) },
                        )
                    }

                    is UIMessagePart.Audio -> {
                        ChatMessageMediaTile(
                            icon = HugeIcons.MusicNote03,
                            onClick = { context.openLocalFile(part.url) },
                        )
                    }

                    is UIMessagePart.Image -> {
                        val isImageLoading =
                            part.url.isBlank() || part.url.matches(Regex("^data:image/[^;]*;base64,\\s*$"))
                        if (isImageLoading) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(MaterialTheme.shapes.large)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .shimmer(isLoading = true)
                            )
                        } else {
                            // 缩略图按原图比例完整显示：宽度约占半屏，超长图只限高、不裁切
                            val halfScreenHeight =
                                (LocalConfiguration.current.screenHeightDp / 2).dp
                            ZoomableAsyncImage(
                                model = part.url,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.TopCenter,
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.large)
                                    .fillMaxWidth(0.5f)
                                    .heightIn(max = halfScreenHeight)
                            )
                        }
                    }

                    is UIMessagePart.Document -> {
                        ChatMessageFileChip(
                            text = part.fileName,
                            onClick = { context.openLocalFile(part.url) },
                            icon = {
                                when (part.mime) {
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> {
                                        Icon(
                                            painter = painterResource(R.drawable.docx),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    "application/pdf" -> {
                                        Icon(
                                            painter = painterResource(R.drawable.pdf),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    else -> {
                                        Icon(
                                            imageVector = HugeIcons.File02,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            },
                        )
                    }

                    else -> {
                        // Skip unknown part types (e.g., deprecated ToolCall, ToolResult, Search)
                    }
                }
            }
        }
    }

    // Annotations (always rendered at the end)
    if (annotations.isNotEmpty()) {
        ChatMessageCitations(annotations = annotations)
    }
}

private val BubbleCorner = 24.dp
private val BubbleTailCorner = 6.dp
private val BubblePressedCorner = 12.dp

/**
 * 消息气泡：大圆角，靠头像一侧的顶角收紧；可点击时按下其余圆角也跟着收紧
 */
@Composable
private fun ChatMessageBubble(
    role: MessageRole,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressProgress by animatePressProgress(interactionSource)
    val corner = lerp(BubbleCorner, BubblePressedCorner, pressProgress)
    val shape = if (role == MessageRole.USER) {
        RoundedCornerShape(topStart = corner, topEnd = BubbleTailCorner, bottomEnd = corner, bottomStart = corner)
    } else {
        RoundedCornerShape(topStart = BubbleTailCorner, topEnd = corner, bottomEnd = corner, bottomStart = corner)
    }
    val contentColor = contentColorFor(color)
    Box(
        modifier = modifier
            .clipDrawing(shape)
            .background(color)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interactionSource, indication = ripple(), onClick = onClick)
                } else {
                    Modifier
                },
            )
            // MarkdownBlock 自带 4dp 的水平内边距
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

/**
 * 只裁剪绘制内容，不像 [clip] 那样把形状设成图层轮廓。
 *
 * 四个角半径不同时图层轮廓是 Path，Compose 判断触摸点是否落在轮廓内时用 Path 求交，
 * 坐标超过 8192px 后 float 精度不够，求交结果为空，长消息下半部分（例如展开的长代码块）就收不到触摸了。
 */
private fun Modifier.clipDrawing(shape: Shape): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    onDrawWithContent {
        clipPath(path) { this@onDrawWithContent.drawContent() }
    }
}

@Composable
private fun ChatMessageCitations(annotations: List<UIMessageAnnotation>) {
    var expand by remember { mutableStateOf(false) }
    val urls = remember(annotations) {
        annotations.mapNotNull { annotation ->
            when (annotation) {
                is UIMessageAnnotation.UrlCitation -> annotation.url
                UIMessageAnnotation.CharacterCardData, UIMessageAnnotation.ExampleMessage, UIMessageAnnotation.Hidden -> null
            }
        }
    }
    Column(
        modifier = Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChatMessageFileChip(
            text = stringResource(R.string.citations_count, annotations.size),
            onClick = { expand = !expand },
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = { FaviconRow(urls = urls, size = 18.dp) },
        )
        if (expand) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                ProvideTextStyle(
                    MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        annotations.fastForEachIndexed { index, annotation ->
                            when (annotation) {
                                is UIMessageAnnotation.UrlCitation -> {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Favicon(annotation.url, modifier = Modifier.size(20.dp))
                                        Text(
                                            text = buildAnnotatedString {
                                                append("${index + 1}. ")
                                                withLink(LinkAnnotation.Url(annotation.url)) {
                                                    append(annotation.title.urlDecode())
                                                }
                                            }
                                        )
                                    }
                                }

                                is UIMessageAnnotation.CharacterCardData -> Unit
                                is UIMessageAnnotation.ExampleMessage -> Unit
                                is UIMessageAnnotation.Hidden -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 聊天外观自定义：气泡颜色覆盖（未设置时回退主题色，统一叠加气泡不透明度）。
 */
@Composable
private fun customBubbleColor(
    custom: Long?,
    fallback: Color,
    alpha: Float,
): Color {
    val base = custom?.toComposeColor() ?: fallback
    // 主题显式声明的气泡背景为 transparent 时，不能再用 bubbleOpacity 把 alpha 顶回去，
    // 否则作者刻意做的"文字浮在背景上"会被糊成一块实色气泡。
    if (custom != null && custom == TRANSPARENT_BUBBLE_SENTINEL) return base
    return base.copy(alpha = alpha)
}

/**
 * 气泡背景图：路径为空时不绘制；叠加遮罩颜色可空。
 * 放在 [BoxScope.matchParentSize] 内，不影响气泡按内容测量尺寸。
 */
@Composable
private fun BubbleBackgroundImage(
    path: String,
    overlayColor: Color?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    if (path.isBlank()) return
    AsyncImage(
        model = path,
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier,
    )
    if (overlayColor != null) {
        Box(modifier = modifier.background(overlayColor))
    }
}

/**
 * 把主题里的 background-size 映射为 Compose 的 ContentScale。
 *
 * 官方主题普遍写 `.mes_block::before { width:100%; height:200px; background-size:cover }`，
 * 元素本身是固定高度的小条；而本地气泡高度由文字撑开，长消息会变成很高的条。
 * 此时若仍无条件 Crop，图片就被纵向拉伸——这正是「拉伸得太长、非常难看」的来源。
 * 因此默认改为 Fit（等比完整显示、不裁不拉），仅在主题明确要求时裁切。
 */
private fun bubbleContentScale(size: String?): ContentScale =
    if (size?.contains("cover", ignoreCase = true) == true) ContentScale.Crop else ContentScale.Fit

/**
 * 气泡外框与阴影：对齐官方 `--SmartThemeBorderColor` + `border` 简写、
 * `--SmartThemeShadowColor` + `--shadowWidth`。
 *
 * 实测 553 个主题里气泡边框出现 307 次（1px 110、2px 41）、阴影 337 次，
 * 是仅次于圆角与底图的视觉特征。Compose 的 Surface 不带边框/阴影参数，
 * 这里用 Modifier 按相同圆角绘制，保证边框贴合圆角形状。
 */
private fun Modifier.themeBubbleBorder(
    color: Long?,
    width: Float,
    shadowColor: Long?,
    shadowWidth: Float,
    cornerRadius: Float,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius.dp)
    var m = this
    if (shadowColor != null && shadowWidth > 0f) {
        // 官方阴影是 `0 Ny blur`，向下偏移；这里同样下移，保持观感一致
        m = m.shadow(
            elevation = shadowWidth.dp,
            shape = shape,
            ambientColor = Color(shadowColor.toInt()),
            spotColor = Color(shadowColor.toInt()),
        )
    }
    if (color != null && width > 0f) {
        m = m.border(width = width.dp, color = Color(color.toInt()), shape = shape)
    }
    return m
}

// 显示层 ST 正则收口：输出作为 MarkdownBlock 的 content，先于其内部 splitMixedMessagePieces
@Composable
private fun displayStRegexedText(
    raw: String,
    scripts: List<RegexScript>,
    assistant: Assistant?,
    scope: AssistantAffectScope,
    placement: Int,
    depth: Int,
    userName: String,
    loading: Boolean,
): String {
    // 流式期间整条重算会卡，生成结束后再一次性生效
    if (loading) return raw
    return rememberStRegexedText(
        text = raw,
        scripts = scripts,
        assistant = assistant,
        scope = scope,
        placement = placement,
        depth = depth,
        userName = userName,
        conversationId = TavernRuntimeManager.activeConversationId,
    )
}

/**
 * 消息正文里的一个表情。
 *
 * 表情图片存在应用私有目录，按设置里的元数据查文件名后直接用 Coil 加载；
 * 找不到对应名字时退回显示原始占位符文本，避免内容凭空消失。
 *
 * @param name     占位符里的表情名
 * @param alignEnd 用户消息右对齐，助手消息左对齐
 */
@Composable
private fun ChatMessageEmoji(name: String, alignEnd: Boolean) {
    val settings = LocalSettings.current
    val context = LocalContext.current
    val entry = settings.emojis.firstOrNull { it.name.equals(name, ignoreCase = true) }
    if (entry == null) {
        Text(
            text = EmojiPlaceholder.placeholder(name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
        )
        return
    }
    val file = remember(entry.fileName) {
        java.io.File(context.filesDir, EmojiManager.DIR_NAME + "/" + entry.fileName)
    }
    // 软渲染场景（导出长图、WebView 内）画不了 hardware bitmap，必须显式关掉
    val request = remember(file) {
        ImageRequest.Builder(context)
            .data(file)
            .allowHardware(false)
            .crossfade(false)
            .build()
    }
    // 和图片附件一样：点表情也能进全屏查看器
    var showViewer by remember { mutableStateOf(false) }
    AsyncImage(
        model = request,
        contentDescription = name,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxWidth(0.5f)
            .heightIn(max = 240.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { showViewer = true },
    )
    if (showViewer) {
        me.rerere.rikkahub.ui.components.ui.ImagePreviewDialog(
            images = listOf(file.absolutePath),
            onDismissRequest = { showViewer = false },
        )
    }
}
