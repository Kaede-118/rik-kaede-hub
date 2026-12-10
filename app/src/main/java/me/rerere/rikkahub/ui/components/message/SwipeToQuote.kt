package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlin.math.abs
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Message01

/** 左滑露出的最大距离 */
private val SwipeToQuoteMaxOffset = 72.dp
/** 松手时判定「触发引用」的进度阈值（0~1） */
private const val SwipeToQuoteTriggerRatio = 0.62f

/**
 * 消息「左滑引用」手势容器。
 *
 * 手指向左拖，消息跟着左移并在右侧露出「引用」图标；滑过阈值后松手触发 [onQuote]，
 * 无论是否触发都会弹回原位（消息不离开列表）。
 *
 * **方向是硬约束**：只接管「向左」。首帧移动方向向右时不消费事件，手势交给父级
 * `ModalNavigationDrawer`，否则右滑打开会话列表会失效（之前用 `draggable(Horizontal)`
 * 会把两个方向都吃掉，正是这个原因）。
 *
 * 位移用普通 state 存、松手时另起 [Animatable] 驱动回弹：拖动时直接写 state、不经过协程，
 * 松手动画就不会被残留的 snapTo 取消。
 *
 * @param onQuote 触发引用时的回调（把这条消息塞进输入框的引用条）
 * @param modifier 外层修饰符
 * @param enabled 为 false 时不接管手势，直接渲染 [content]（多选模式、无引用能力时）
 * @param alignEnd 为 true 时内容贴右（用户气泡）；手势层是 fillMaxWidth 的 Box，
 *   不给对齐参数会把 wrapContent 的气泡顶到左上，表现为「头像在右、气泡在左」。
 * @param content 消息本体
 */
@Composable
fun SwipeToQuoteBox(
    onQuote: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    alignEnd: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }

    val density = LocalDensity.current
    val maxOffsetPx = with(density) { SwipeToQuoteMaxOffset.toPx() }
    val triggerPx = maxOffsetPx * SwipeToQuoteTriggerRatio
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val touchSlop = LocalViewConfiguration.current.touchSlop

    // 当前位移（<= 0）。拖动时直接改它；松手后由 bounceJob 动画回 0
    var offset by remember { mutableFloatStateOf(0f) }
    var bounceJob by remember { mutableStateOf<Job?>(null) }
    // 本次手势是否归我们：首帧判断方向，向右则整段都不消费
    var claimed by remember { mutableStateOf(false) }

    /** 回弹并把「是否触发引用」的判断做掉 */
    fun settle() {
        val shouldQuote = offset <= -triggerPx
        if (shouldQuote) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val from = offset
        bounceJob?.cancel()
        bounceJob = scope.launch {
            Animatable(from).animateTo(0f, spring(stiffness = 900f)) { offset = value }
        }
        if (shouldQuote) onQuote()
    }

    Box(modifier = modifier) {
        // 背景层：图标固定在右侧，随滑动进度淡入并轻微放大
        Box(
            modifier = Modifier.matchParentSize().padding(end = 20.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            val progress = (-offset / maxOffsetPx).coerceIn(0f, 1f)
            Icon(
                imageVector = HugeIcons.Message01,
                contentDescription = "引用",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .alpha(progress)
                    .graphicsLayer {
                        val scale = 0.75f + 0.25f * progress
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }

        // 前景层：消息本体，跟随手指平移。
        // 手势层必须撑满整行才有足够的判定区域，内容按 alignEnd 自己贴边
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = offset }
                .pointerInput(maxOffsetPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var totalX = 0f
                        var totalY = 0f
                        var claimed = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = change.positionChange().x
                            totalX += dx
                            totalY += change.positionChange().y
                            if (!claimed) {
                                // 方向判定：横向位移超过 slop 才决定归属。
                                // 判定为「向右」时直接放弃整段手势，一次都不 consume，
                                // 父级 ModalNavigationDrawer 才能照常打开侧边栏。
                                if (abs(totalX) > touchSlop && abs(totalX) > abs(totalY)) {
                                    if (totalX < 0f) claimed = true else return@awaitEachGesture
                                }
                            }
                            if (claimed) {
                                change.consume()
                                bounceJob?.cancel()
                                bounceJob = null
                                offset = (offset + dx).coerceIn(-maxOffsetPx, 0f)
                            }
                        }
                        if (claimed) settle()
                    }
                },
            // 手势层撑满整行，内容自己贴边：用户气泡靠右，助手气泡靠左
            contentAlignment = if (alignEnd) Alignment.TopEnd else Alignment.TopStart,
        ) {
            content()
        }
    }
}