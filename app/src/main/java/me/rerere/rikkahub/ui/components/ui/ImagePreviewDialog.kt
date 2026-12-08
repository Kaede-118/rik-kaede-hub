package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Download01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.files.FilesManager
import org.koin.compose.koinInject

/**
 * 全屏图片查看器（SNS 风格）。
 *
 * 交互交给 [ZoomableImagePage]：初始屏幕等宽、单击退出、双击 2x、单指拖动、双指缩放；
 * 多图时左右滑动翻页。底部保留保存按钮与调用方自定义操作。
 *
 * 保存结果直接显示在查看器内部：Dialog 是独立窗口，全局 toast 会被它盖住。
 *
 * @param images 图片地址列表
 * @param initialPage 打开时定位到第几张
 * @param actions 底部操作栏里的额外按钮，参数是当前页
 * @param onDismissRequest 关闭回调
 */
@Composable
fun ImagePreviewDialog(
    images: List<String>,
    initialPage: Int = 0,
    actions: @Composable RowScope.(page: Int) -> Unit = {},
    onDismissRequest: () -> Unit,
) {
    if (images.isEmpty()) return
    val context = LocalContext.current
    val resources = LocalResources.current
    val filesManager: FilesManager = koinInject()
    val lifecycleOwner = LocalLifecycleOwner.current
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, images.lastIndex),
    ) { images.size }

    // 保存状态与结果提示（显示在 Dialog 内部，不会被盖住）
    var saving by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(2000)
            hint = null
        }
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // 80% 黑：比纯黑柔和，能透出下层界面
                .background(Color.Black.copy(alpha = 0.8f)),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                // 放大/拖动由图片自己接管，未放大时水平滑动才翻页
                beyondViewportPageCount = 1,
            ) { page ->
                ZoomableImagePage(
                    model = images[page],
                    onSingleTap = onDismissRequest,
                )
            }

            // 多图时给出页码，方便知道还有几张
            if (images.size > 1) {
                Text(
                    text = "${pagerState.currentPage + 1}/${images.size}",
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 16.dp),
                )
            }

            // 保存中 / 已保存 / 失败：都显示在查看器内部
            val displayHint = if (saving) resources.getString(R.string.image_preview_saving) else hint
            displayHint?.let { text ->
                Text(
                    text = text,
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 72.dp)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(1f)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    enabled = !saving,
                    onClick = {
                        lifecycleOwner.lifecycleScope.launch {
                            saving = true
                            hint = null
                            runCatching {
                                filesManager.saveMessageImage(context, images[pagerState.currentPage])
                            }.onSuccess {
                                hint = resources.getString(R.string.image_preview_saved)
                            }.onFailure {
                                it.printStackTrace()
                                hint = it.message ?: it.toString()
                            }
                            saving = false
                        }
                    },
                ) {
                    Icon(HugeIcons.Download01, null, tint = Color.White)
                }
                actions(pagerState.currentPage)
            }
        }
    }
}
