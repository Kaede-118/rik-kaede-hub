package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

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
    // 容器（屏幕）尺寸：用来决定图片是居中还是顶端对齐
    var container by remember { mutableStateOf(IntSize.Zero) }
    // 图片排版后的尺寸（屏幕宽 × 原图比例），加载成功后才有值
    var content by remember(model) { mutableStateOf(IntSize.Zero) }
    // 缩放倍率：1f 表示「屏幕等宽」
    var scale by remember(model) { mutableFloatStateOf(1f) }
    var offset by remember(model) { mutableStateOf(Offset.Zero) }
    // 加载状态：只有真的在加载才转圈，失败就报错并可重试
    var loading by remember(model) { mutableStateOf(true) }
    var errorText by remember(model) { mutableStateOf<String?>(null) }
    // 重试计数：变化时重建 AsyncImage，等于重新发起一次请求
    var reloadKey by remember(model) { mutableIntStateOf(0) }

    // 比屏幕矮就居中；比屏幕高（长图 / 长截图）就顶端对齐，从第一屏开始看
    val fitsScreen = content.height > 0 && content.height <= container.height

    Box(
        contentAlignment = if (fitsScreen) Alignment.Center else Alignment.TopCenter,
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
                        // 单指时 zoomChange=1、anchor 项互相抵消，等价于纯平移。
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
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // 关键：解除父容器的屏高限制，图片高度直接由「宽度 + 原图比例」撑出来。
                // 旧实现要先用一个单独的不限尺寸请求拿到宽高比、再按比例给高度，
                // 比例信号一旦没回传（大图、解码异常、状态漏传）页面就只会一直转圈，
                // 现在展示不再依赖宽高比，加载成功就一定能画出来。
                .wrapContentHeight(unbounded = true)
                .onSizeChanged { content = it }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        ) {
            // reloadKey 变化 → 组合重建 → AsyncImage 重新发起请求（失败重试用）
            key(reloadKey) {
                AsyncImage(
                    model = model,
                    contentDescription = null,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth(),
                    onLoading = { loading = true },
                    onSuccess = {
                        loading = false
                        errorText = null
                    },
                    onError = { state ->
                        loading = false
                        errorText = state.result.throwable.message ?: "图片加载失败"
                    },
                )
            }
        }

        // 转圈只在真正加载时出现；画出来之后立刻消失
        if (loading) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        // 失败时给错误与重试，而不是让用户对着转圈猜（以前就是无限转圈）
        errorText?.let { message ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Text(
                    text = "图片加载失败",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = message,
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    onClick = {
                        errorText = null
                        loading = true
                        reloadKey += 1
                    },
                ) {
                    Text("点按重试", color = Color.White)
                }
            }
        }
    }
}
