package me.rerere.rikkahub.ui.components.ai

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.emoji.EmojiManager
import me.rerere.rikkahub.data.model.EmojiEntry
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.ToastType
import org.koin.compose.koinInject
import java.io.File

/**
 * 输入框上方的表情面板。
 *
 * 从输入栏的表情按钮向上展开（而不是盖住整个屏幕），保持聊天内容可见。
 * 点一下即选中：输入框为空时调用方直接发送，非空时调用方把占位符插到光标处。
 *
 * @param onPick    选中某个表情
 * @param onDismiss 关闭面板
 */
@Composable
fun EmojiPickerPanel(
    onPick: (EmojiEntry) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = LocalSettings.current
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val settingsStore: SettingsStore = koinInject()
    val scope = rememberCoroutineScope()
    val manager = remember { EmojiManager(context, settingsStore) }
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<EmojiEntry?>(null) }
    val emojis = remember(settings.emojis) { settings.emojis.sortedBy { it.addedAt } }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 8.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.emoji_picker_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                )
                IconButton(onClick = { showAddDialog = true }) {
                    Icon(
                        imageVector = HugeIcons.Add01,
                        contentDescription = stringResource(R.string.emoji_picker_add),
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = HugeIcons.Cancel01,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (emojis.isEmpty()) {
                Text(
                    text = stringResource(R.string.emoji_picker_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.heightIn(max = 260.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(emojis, key = { it.fileName }) { entry ->
                        EmojiCell(
                            entry = entry,
                            onClick = { onPick(entry) },
                            onLongClick = { pendingDelete = entry },
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        EmojiAddDialog(
            onDismiss = { showAddDialog = false },
            onSubmitBytes = { name, bytes, mime ->
                scope.launch {
                    manager.addFromBytes(name, bytes, mime).fold(
                        onSuccess = { entry ->
                            toaster.show(
                                context.getString(R.string.emoji_toast_added, entry.name),
                                type = ToastType.Success,
                            )
                            showAddDialog = false
                        },
                        onFailure = { error ->
                            toaster.show(
                                error.message ?: context.getString(R.string.emoji_toast_invalid),
                                type = ToastType.Error,
                            )
                        },
                    )
                }
            },
            onSubmitUrl = { name, url ->
                scope.launch {
                    manager.addFromUrl(name, url).fold(
                        onSuccess = { entry ->
                            toaster.show(
                                context.getString(R.string.emoji_toast_added, entry.name),
                                type = ToastType.Success,
                            )
                            showAddDialog = false
                        },
                        onFailure = { error ->
                            toaster.show(
                                error.message ?: context.getString(R.string.emoji_toast_invalid),
                                type = ToastType.Error,
                            )
                        },
                    )
                }
            },
        )
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.emoji_delete)) },
            text = { Text(entry.name) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        manager.delete(entry.name)
                        toaster.show(
                            context.getString(R.string.emoji_toast_deleted, entry.name),
                            type = ToastType.Normal,
                        )
                    }
                }) { Text(stringResource(R.string.emoji_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/** 面板里的单个表情：点一下选中，长按删除 */
@Composable
private fun EmojiCell(
    entry: EmojiEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    val file = remember(entry.fileName) {
        File(context.filesDir, EmojiManager.DIR_NAME + "/" + entry.fileName)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp),
    ) {
        AsyncImage(
            model = file,
            contentDescription = entry.name,
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp)),
        )
        Text(
            text = entry.name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 添加表情的对话框：名字 + 两种来源（相册 / URL）。
 *
 * @param onSubmitBytes 相册选图后回调（名字、字节、MIME）
 * @param onSubmitUrl   填了 URL 时回调（名字、URL）
 */
@Composable
private fun EmojiAddDialog(
    onDismiss: () -> Unit,
    onSubmitBytes: (String, ByteArray, String?) -> Unit,
    onSubmitUrl: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (bytes == null) {
                    toaster.show(
                        context.getString(R.string.emoji_toast_invalid),
                        type = ToastType.Error,
                    )
                } else {
                    val fallback = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                        ?: "emoji"
                    onSubmitBytes(name.ifBlank { fallback }, bytes, context.contentResolver.getType(uri))
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.emoji_add_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(32) },
                    label = { Text(stringResource(R.string.emoji_add_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it.trim() },
                    label = { Text(stringResource(R.string.emoji_add_url)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = {
                    pickImage.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }) {
                    Text(stringResource(R.string.emoji_add_pick))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && url.isNotBlank(),
                onClick = { onSubmitUrl(name.trim(), url.trim()) },
            ) { Text(stringResource(R.string.emoji_add_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
