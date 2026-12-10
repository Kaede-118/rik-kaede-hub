package me.rerere.rikkahub.ui.pages.inbox

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.ui.components.message.ChatMessage
import me.rerere.rikkahub.ui.components.message.LocalAssistantAvatarOverride
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Camera01
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.Image01
import me.rerere.hugeicons.stroke.CheckmarkCircle02
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.transfer.MediaIndex
import me.rerere.rikkahub.data.transfer.PeerClient
import me.rerere.rikkahub.data.transfer.TransferDirection
import me.rerere.rikkahub.data.transfer.TransferKind
import me.rerere.rikkahub.data.transfer.TransferRecord
import me.rerere.rikkahub.data.transfer.TransferStatus
import me.rerere.rikkahub.data.transfer.TransferStorage
import me.rerere.rikkahub.data.transfer.TransferStore
import me.rerere.rikkahub.service.ChatService
import org.koin.compose.koinInject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 中转站：长得像聊天窗的直传记录页。
 *
 * 底栏拍照 / 图片 / 文件 / 文字四个入口，选完直接走传输，不需要先打字；
 * 气泡按发送方分左右（电脑发来靠左、手机发出靠右），长按出菜单，
 * 第一项永远是「复制」（文本复制内容、文件复制路径），和聊天页的操作习惯一致。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val chatService: ChatService = koinInject()
    val conversationRepo: ConversationRepository = koinInject()
    // 报到要带访问口令：电脑端拿它换 JWT 才能反向发消息
    val settingsStore: me.rerere.rikkahub.data.datastore.SettingsStore = koinInject()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        TransferStore.ensureLoaded(context)
        // 补扫历史文件：加媒体库登记之前收到的那些，相册里一直看不到，
        // 打开一次中转站就顺手登记上（扫描是异步的，不阻塞界面）
        val files = TransferStore.records.value
            .mapNotNull { it.savedPath ?: it.sourcePath }
            .map { File(it) }
            .filter { it.isFile }
        if (files.isNotEmpty()) MediaIndex.rescan(context, *files.toTypedArray())
    }
    val records by TransferStore.records.collectAsStateWithLifecycle()

    var draft by remember { mutableStateOf("") }
    var showPeerDialog by remember { mutableStateOf(false) }
    // 待删除记录：二次确认，可选是否连文件一起删
    var pendingDelete by remember { mutableStateOf<TransferRecord?>(null) }
    var deleteFileToo by remember { mutableStateOf(false) }

    /** 把选中的 URI 落盘到 Download，再作为「手机发出」的记录发给电脑 */
    fun sendUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            uris.forEach { uri ->
                val name = displayName(context, uri)
                val saved = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        TransferStorage.saveStream(input, name)
                    }
                }.getOrNull()
                if (saved != null) {
                    MediaIndex.rescan(context, saved)
                    PeerClient.send(context, saved)
                } else {
                    Toast.makeText(context, "读取失败：" + name, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { sendUris(it) }
    // 跟聊天页的图片按钮一致：走系统文件选择器（Documents UI），不用自带的照片选择器
    // （那个在部分 ROM 上要预加载整个相册，点开要卡好几秒）
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { sendUris(it) }

    // 拍照：拍完写进缓存再按普通文件发出去
    var cameraTarget by remember { mutableStateOf<File?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = cameraTarget
        if (ok && file != null && file.length() > 0) {
            scope.launch {
                // 相机写的是 cacheDir（相册看不见），先抄一份进下载目录再发出去
                val saved = runCatching {
                    file.inputStream().use { TransferStorage.saveStream(it, file.name) }
                }.getOrNull() ?: file
                MediaIndex.rescan(context, saved)
                PeerClient.send(context, saved, file.name)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    // 标题下带一行「连的是谁」：不然点了发送没反应时完全看不出到底连上没有
                    val peer = remember(showPeerDialog) {
                        me.rerere.rikkahub.data.transfer.PeerDiscovery.cached(context) ?: "还没找到电脑"
                    }
                    Column {
                        Text("中转站")
                        Text(
                            text = peer,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Text("‹", style = MaterialTheme.typography.titleLarge) }
                },
                actions = {
                    // 电脑地址与 token：手机主动报到和发送都用这一份
                    IconButton(onClick = { showPeerDialog = true }) {
                        Text("电脑", style = MaterialTheme.typography.labelMedium)
                    }
                },
            )
        },
        bottomBar = {
            TransferInputBar(
                draft = draft,
                onDraftChange = { draft = it },
                onSendText = { text ->
                    if (text.isNotBlank()) {
                        scope.launch { PeerClient.sendText(context, text.trim()) }
                        draft = ""
                    }
                },
                onCamera = {
                    val file = File(context.cacheDir, "camera_" + System.currentTimeMillis() + ".jpg")
                    cameraTarget = file
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                    takePicture.launch(uri)
                },
                onImages = { pickImages.launch(arrayOf("image/*")) },
                onFiles = { pickFiles.launch(arrayOf("*/*")) },
            )
        },
    ) { padding ->
        pendingDelete?.let { target ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("删除这条记录？") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(target.fileName, style = MaterialTheme.typography.bodyMedium)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { deleteFileToo = !deleteFileToo },
                        ) {
                            androidx.compose.material3.Checkbox(
                                checked = deleteFileToo,
                                onCheckedChange = { deleteFileToo = it },
                            )
                            Text("同时删除文件")
                        }
                    }
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        TransferStore.remove(context, target.id)
                        if (deleteFileToo) {
                            val path = target.savedPath ?: target.sourcePath
                            if (path != null) {
                                runCatching { File(path).delete() }
                                // 对已删除的路径扫描一次，媒体库里不会留下打不开的缩略图
                                MediaIndex.rescan(context, File(path))
                            }
                            deleteFileToo = false
                        }
                        pendingDelete = null
                    }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { pendingDelete = null; deleteFileToo = false }) {
                        Text("取消")
                    }
                },
            )
        }
        if (showPeerDialog) {
            PeerSettingsDialog(
                context = context,
                onDismiss = { showPeerDialog = false },
                onSaved = { url, token ->
                    PeerClient.setPeer(context, url, token)
                    showPeerDialog = false
                    scope.launch {
                        PeerClient.notifyHello(
                            context = context,
                            port = 8080,
                            selfToken = settingsStore.settingsFlow.value.webServerAccessPassword,
                        )
                    }
                },
            )
        }
        if (records.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "把文件丢进来，两边自动同步",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            // 跟聊天窗一样：早的在上、最新的在最下面
            val grouped = remember(records) {
                records.groupBy { dayLabel(it.createdAtMs) }
                    .entries
                    .sortedBy { entry -> entry.value.minOfOrNull { it.createdAtMs } ?: 0L }
            }
            // 消息按时间正序排，新的一条追加在底部：跟着滚到底，否则发完看不到变化
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            val totalItems = grouped.size + records.size
            LaunchedEffect(records.firstOrNull()?.id) {
                if (totalItems > 0) listState.animateScrollToItem(totalItems - 1)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                grouped.forEach { (day, items) ->
                    item(key = "sep-" + day) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                text = day,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 6.dp),
                            )
                        }
                    }
                    itemsIndexed(
                        items = items.sortedBy { it.createdAtMs },
                        key = { _, record -> record.id },
                    ) { itemIndex, record ->
                        TransferMessageRow(
                            record = record,
                            depth = items.lastIndex - itemIndex,
                            onCopy = { copyRecord(context, record) },
                            onInject = {
                                scope.launch {
                                    val conversationId = conversationRepo.getLatestConversationId()
                                    if (conversationId == null) {
                                        Toast.makeText(context, "还没有对话", Toast.LENGTH_SHORT).show()
                                    } else {
                                        chatService.injectLanMessage(
                                            conversationId = conversationId,
                                            from = "inbox",
                                            text = describeRecord(record),
                                            expect = "none",
                                        )
                                        Toast.makeText(context, "已注入会话", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onOpen = { openRecord(context, record) },
                            onDelete = { pendingDelete = record },
                            onOpenFolder = { openRecordFolder(context, record) },
                            onRetry = {
                                val path = record.sourcePath
                                if (record.kind == TransferKind.TEXT) {
                                    record.text?.let { scope.launch { PeerClient.sendText(context, it) } }
                                } else if (path != null) {
                                    scope.launch { PeerClient.send(context, File(path), record.fileName) }
                                } else {
                                    Toast.makeText(context, "没有源文件，无法重传", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 电脑地址与 token 的设置弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeerSettingsDialog(
    context: Context,
    onDismiss: () -> Unit,
    onSaved: (String, String?) -> Unit,
) {
    var url by remember { mutableStateOf(PeerClient.peerUrl(context).orEmpty()) }
    var token by remember { mutableStateOf(PeerClient.peerToken(context).orEmpty()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { onSaved(url.trim(), token.trim().ifEmpty { null }) }) {
                Text("保存")
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("取消") }
        },
        title = { Text("电脑地址") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 自动扫描记住的地址：留空时会先试它，再扫同网段
                Text(
                    text = "上次找到：" + (me.rerere.rikkahub.data.transfer.PeerDiscovery.cached(context) ?: "还没有"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    placeholder = { Text("http://192.168.1.100:8081") },
                    label = { Text("电脑端地址") },
                )
                TextField(
                    value = token,
                    onValueChange = { token = it },
                    singleLine = true,
                    placeholder = { Text("电脑端没设 token 就留空") },
                    label = { Text("token") },
                )
            }
        },
    )
}

/** 一条气泡：文本或文件，按发送方分左右，带状态与长按菜单 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TransferBubble(
    record: TransferRecord,
    onCopy: () -> Unit,
    onInject: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
) {
    val fromPhone = record.direction == TransferDirection.SENT
    var menuOpen by remember { mutableStateOf(false) }
    val bubbleColor = if (fromPhone) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (fromPhone) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        Box {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = bubbleColor,
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true }),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (fromPhone) "手机" else (record.peerLabel.ifBlank { "电脑" }),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = timeLabel(record.createdAtMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    when (record.kind) {
                        TransferKind.TEXT -> Text(
                            text = record.text.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                        )

                        TransferKind.FILE -> {
                            val file = record.savedPath?.let { File(it) }
                            val isImage = file != null && looksLikeImage(file.name)
                            if (isImage) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = record.fileName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(160.dp).clip(RoundedCornerShape(8.dp)),
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (!isImage) {
                                    Icon(
                                        imageVector = HugeIcons.File02,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column {
                                    Text(
                                        text = record.fileName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = formatSize(record.sizeBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    when (record.status) {
                        TransferStatus.SENDING -> LinearProgressIndicator(
                            progress = { record.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        TransferStatus.FAILED -> Text(
                            text = "失败：" + (record.error ?: "") + " · 长按重传",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )

                        TransferStatus.SUCCESS -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.CheckmarkCircle02,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "已送达",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // 长按菜单：第一项永远是「复制」——文本复制内容，文件复制路径
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("复制") },
                    onClick = { menuOpen = false; onCopy() },
                )
                DropdownMenuItem(
                    text = { Text("注入到会话") },
                    onClick = { menuOpen = false; onInject() },
                )
                if (record.kind == TransferKind.FILE) {
                    DropdownMenuItem(
                        text = { Text("打开") },
                        onClick = { menuOpen = false; onOpen() },
                    )
                }
                if (record.status == TransferStatus.FAILED) {
                    DropdownMenuItem(
                        text = { Text("重传") },
                        onClick = { menuOpen = false; onRetry() },
                    )
                }
                DropdownMenuItem(
                    text = { Text("删除记录") },
                    onClick = { menuOpen = false; onDelete() },
                )
            }
        }

    }
}

/**
 * 一条传输记录 = 一条消息，直接交给聊天页的 ChatMessage 渲染。
 *
 * 这样字号、行距、圆角、时间戳、左右对齐、连续消息分组全部与聊天窗一致，
 * 中转站不再自己造一套气泡样式。
 */
@Composable
private fun TransferMessageRow(
    record: TransferRecord,
    depth: Int,
    onCopy: () -> Unit,
    onInject: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onOpenFolder: () -> Unit,
) {
    val message = remember(record) { record.toUiMessage() }
    val node = remember(message) { message.toMessageNode() }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        // 电脑发来的那条是合成的 ASSISTANT 消息（没有 model/assistant），
        // 聊天页原本不会给它画头像，这里换成黑白电脑图标
        CompositionLocalProvider(LocalAssistantAvatarOverride provides { ComputerAvatar() }) {
            ChatMessage(
                node = node,
                lastMessage = depth == 0,
                messageDepth = depth,
                onFork = {},
                // 失败的那条点「重新生成」＝重传，语义正好对上
                onRegenerate = { if (record.status == TransferStatus.FAILED) onRetry() },
                onEdit = onOpen,
                onShare = onCopy,
                onDelete = onDelete,
                onUpdate = {},
                onImpersonate = onInject,
                onOpenFile = onOpen,
                onOpenFolder = onOpenFolder,
                enableSwipeQuote = false,
                // 中转站是只读记录：不要操作条，长按只留「复制 + 删除」
                showActionBar = false,
                minimalActions = true,
            )
        }

        // 传输状态角标：进度 / 失败 / 已送达，跟着消息一起、按发送方贴边
        val fromPhone = record.direction == TransferDirection.SENT
        Row(
            modifier = Modifier.fillMaxWidth().padding(
                start = if (fromPhone) 0.dp else 50.dp,
                end = if (fromPhone) 50.dp else 0.dp,
            ),
            horizontalArrangement = if (fromPhone) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (record.status) {
                TransferStatus.SENDING -> {
                    LinearProgressIndicator(
                        progress = { record.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    Text(
                        text = (record.progress * 100).toInt().toString() + "%",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }

                TransferStatus.FAILED -> Text(
                    text = "失败：" + (record.error ?: "") + " · 长按可重传",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )

                TransferStatus.SUCCESS -> Text(
                    text = "已送达",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }

            // 文本才有复制按钮：文件没有「文本」可复制，长按菜单里那条对文件是复制路径
            if (record.kind == TransferKind.TEXT) {
                IconButton(onClick = onCopy, modifier = Modifier.size(26.dp)) {
                    Icon(
                        imageVector = HugeIcons.Copy01,
                        contentDescription = "复制",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

/** 中转站里「电脑」这一侧的头像：深色圆底 + 黑白电脑图标 */
@Composable
private fun ComputerAvatar() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.size(42.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text = "🖥️", style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** 传输记录 → UIMessage：文本走 Text，图片走 Image，其它文件走 Document（聊天页的文件卡） */
private fun TransferRecord.toUiMessage(): UIMessage {
    val role = if (direction == TransferDirection.SENT) MessageRole.USER else MessageRole.ASSISTANT
    // 发出去的文件只有 sourcePath（本地路径），收到的才有 savedPath；两者都要能预览
    val localPath = savedPath ?: sourcePath
    val parts: List<UIMessagePart> = when {
        kind == TransferKind.TEXT -> listOf(UIMessagePart.Text(text.orEmpty()))
        localPath == null -> listOf(UIMessagePart.Text(describeRecord(this)))
        // 必须带 file:// scheme：点文件卡走 openLocalFile，裸路径会抛 Uri lacks 'file' scheme
        looksLikeImage(fileName) -> listOf(UIMessagePart.Image(url = "file://" + localPath))
        else -> listOf(
            UIMessagePart.Document(
                url = "file://" + localPath,
                fileName = fileName,
                mime = guessMime(fileName),
            ),
        )
    }
    val createdAt = java.time.Instant.ofEpochMilli(createdAtMs)
        .atZone(java.time.ZoneId.systemDefault())
        .toLocalDateTime()
    return UIMessage(
        role = role,
        parts = parts,
        createdAt = kotlinx.datetime.LocalDateTime(
            createdAt.year, createdAt.monthValue, createdAt.dayOfMonth,
            createdAt.hour, createdAt.minute, createdAt.second,
        ),
    )
}

/** 按扩展名猜 MIME，够 Document 卡片显示图标用 */
private fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.getDefault())) {
    "pdf" -> "application/pdf"
    "txt", "md", "log" -> "text/plain"
    "json" -> "application/json"
    "zip" -> "application/zip"
    "mp4" -> "video/mp4"
    "mp3", "m4a", "wav" -> "audio/mpeg"
    else -> "application/octet-stream"
}

/** 底部输入栏：文字 + 拍照 / 图片 / 文件 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransferInputBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    onSendText: (String) -> Unit,
    onCamera: () -> Unit,
    onImages: () -> Unit,
    onFiles: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        // 两行：上面输入框 + 发送，下面拍照 / 图片 / 文件三个入口
        // （入口放下面，单手打字时手指不会被图标挤到、也不会误触）
        Column(
            // imePadding：输入法弹出时整条输入栏跟着上移，别被键盘盖住
            modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 输入区照聊天页：圆角胶囊 + 内嵌提示文字，不再是 TextField 的方块
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = draft,
                            onValueChange = onDraftChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { onSendText(draft) }),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { innerTextField ->
                                if (draft.isEmpty()) {
                                    Text(
                                        text = "发文字给电脑",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                innerTextField()
                            },
                        )
                    }
                }
                androidx.compose.material3.TextButton(
                    onClick = { onSendText(draft) },
                    enabled = draft.isNotBlank(),
                ) { Text("发送") }
            }

            // 三个入口平铺整行（SpaceEvenly），不要挤在左边
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                IconButton(onClick = onCamera) {
                    Icon(HugeIcons.Camera01, contentDescription = "拍照", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onImages) {
                    Icon(HugeIcons.Image01, contentDescription = "图片", modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onFiles) {
                    Icon(HugeIcons.File02, contentDescription = "文件", modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** 复制：文本复制内容，文件复制它的绝对路径 */
private fun copyRecord(context: Context, record: TransferRecord) {
    val text = if (record.kind == TransferKind.TEXT) record.text.orEmpty() else (record.savedPath ?: record.fileName)
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("transfer", text))
    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
}

/** 点气泡：文件就打开（图片走系统查看器） */
private fun openRecord(context: Context, record: TransferRecord) {
    if (record.kind == TransferKind.TEXT) return
    val path = record.savedPath ?: return
    val file = File(path)
    if (!file.isFile) {
        Toast.makeText(context, "文件已不在", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    val mime = context.contentResolver.getType(uri) ?: "*/*"
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
}

/** 打开文件所在目录：走系统文件管理器的 DocumentsUI；失败则复制路径兜底 */
private fun openRecordFolder(context: Context, record: TransferRecord) {
    val path = record.savedPath ?: record.sourcePath
    if (path == null) {
        Toast.makeText(context, "没有本地文件", Toast.LENGTH_SHORT).show()
        return
    }
    val relative = path.removePrefix("/storage/emulated/0/").substringBeforeLast('/')
    if (relative.isEmpty()) {
        Toast.makeText(context, path, Toast.LENGTH_LONG).show()
        return
    }
    val encoded = android.net.Uri.encode(relative)
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(
            android.net.Uri.parse("content://com.android.externalstorage.documents/document/primary%3A" + encoded),
            "vnd.android.document/directory",
        )
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val ok = runCatching { context.startActivity(intent) }.isSuccess
    if (!ok) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("folder", path.substringBeforeLast('/')))
        Toast.makeText(context, "已复制目录路径", Toast.LENGTH_SHORT).show()
    }
}

/** 注入会话用的那行说明 */
private fun describeRecord(record: TransferRecord): String {
    if (record.kind == TransferKind.TEXT) return "💬 " + record.text.orEmpty().take(80)
    return "📎 " + record.fileName + "（" + formatSize(record.sizeBytes) + "）· " + (record.savedPath ?: "")
}

private fun displayName(context: Context, uri: Uri): String {
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    return name?.takeIf { it.isNotBlank() } ?: "file"
}

private fun looksLikeImage(name: String): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.getDefault())
    return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
}

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> bytes.toString() + " B"
    bytes < 1024 * 1024 -> (bytes / 1024).toString() + " KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

private fun timeLabel(ms: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

private fun dayLabel(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(ms))
