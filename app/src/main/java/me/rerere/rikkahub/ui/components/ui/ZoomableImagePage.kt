package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter

/** 双击放大到的倍率（相对「屏幕等宽」基准） */
private const val DOUBLE_TAP_SCALE = 2f

/** 手动缩放的上限 */
private const val MAX_IMAGE_SCALE = 5f

/** 手动缩放的下限：允许缩到比屏幕窄，不再强制撑满宽度 */
private const val MIN_IMAGE_SCALE = 0.5f

/**
 * 全屏图片查看器里的单张图片页。
 *
 * 交互对齐常见 SNS：
 * - 初始按屏幕宽度铺满（「屏幕等宽」），高度按原图比例，长图可上下拖动；
 * - 单击：触发 [onSingleTap]（关闭查看器）；
 * - 双击：以点击处为中心放大 [DOUBLE_TAP_SCALE]，再双击回到屏幕等宽；
 * - 双指缩放、单指拖动（放大后任意方向）；
 * - 未放大时横向手势不消费，留给外层 Pager 翻页。
 *
 * @param model 图片地址（Coil 可识别的任意来源）
 * @param onSingleTap 单击回调，通常是关闭查看器
 */
@Composable
internal fun ZoomableImagePage(
    model: String,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 容器（屏幕）尺寸，用于计算缩放基准与拖动边界
    var container by remember { mutableStateOf(IntSize.Zero) }
    // 原图高宽比（height / width），加载成功后才有值
    var imageAspect by remember(model) { mutableFloatStateOf(0f) }
    // 缩放倍率：1f 表示「屏幕等宽」
    var scale by remember(model) { mutableFloatStateOf(1f) }
    var offset by remember(model) { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current

    // 图片按屏幕等宽铺开后的高度（px），可能远高于屏幕
    val baseHeightPx = container.width * imageAspect

    // 先用 painter 发起加载、拿原图尺寸。
    // 如果等 AsyncImage 的 onSuccess 才设置 imageAspect，就会出现
    // 「AsyncImage 等 aspect、aspect 等 AsyncImage」的死锁，页面永远黑屏。
    val sizePainter = rememberAsyncImagePainter(model)
    val sizeState = sizePainter.state
    LaunchedEffect(sizeState.value) {
        val success = sizeState.value as? AsyncImagePainter.State.Success ?: return@LaunchedEffect
        val image = success.result.image
        if (image.width > 0) {
            imageAspect = image.height.toFloat() / image.width.toFloat()
        }
    }

    // 图片始终居中显示；缩放与平移都不做边界限制，用户可以自由拖到任意位置


    Box(
        // 居中：默认左上对齐会把横图顶到屏幕最上面
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { container = it }
            .pointerInput(model) {
                // 单击关闭；双击在「屏幕等宽」与 2x 之间切换
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tap ->
                        if (scale > 1.01f) {
                            // 回到初始的「屏幕等宽」
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            // 以点击处为锚点：让手指下的那个像素在缩放前后保持不动
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val anchor = tap - center
                            scale = DOUBLE_TAP_SCALE
                            offset = -anchor * (DOUBLE_TAP_SCALE - 1f)
                        }
                    },
                )
            }
            .pointerInput(model) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        // 双指缩放 + 单指自由拖动（不限制方向，也不强制撑满宽度）。
                        // 单指时 zoomChange=1、ancher 项互相抵消，等价于纯平移。
                        val nextScale =
                            (scale * zoomChange).coerceIn(MIN_IMAGE_SCALE, MAX_IMAGE_SCALE)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val anchor = event.calculateCentroid(useCurrent = false) - center
                        val factor = nextScale / scale
                        offset = (offset - anchor) * factor + anchor + panChange
                        scale = nextScale
                        event.changes.forEach { it.consume() }
                    }
                }
            }
    ) {
        // 比例未知时给个加载指示；拿到尺寸后再按屏幕等宽布局
        if (imageAspect <= 0f) {
            androidx.compose.material3.CircularProgressIndicator(
                color = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.align(androidx.compose.ui.Alignment.Center),
            )
        } else if (container.width > 0) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .requiredHeight(with(density) { baseHeightPx.toDp() })
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                onSuccess = { state ->
                    val image = state.result.image
                    if (image.width > 0) {
                        imageAspect = image.height.toFloat() / image.width.toFloat()
                    }
                },
            )
        }
    }
}
