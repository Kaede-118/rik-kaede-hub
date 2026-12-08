package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.rikkahub.data.ai.tasks.BackgroundTaskManager
import me.rerere.rikkahub.data.db.entity.BackgroundTaskEntity
import org.koin.compose.koinInject

/** 界面上保留的已结束任务数量 */
private const val FINISHED_TASK_HISTORY = 5

/**
 * 顶栏后台任务入口。
 *
 * 有任务在跑时图标转圈并带数量；点开是底部面板，列出运行中与最近完成的任务，
 * 点某一条看详情（shell 是终端输出，AI 子任务是生成结果）。历史只留 5 个。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackgroundTaskIndicator(
    manager: BackgroundTaskManager = koinInject(),
) {
    val tasks by manager.tasksFlow(24).collectAsStateWithLifecycle(initialValue = emptyList())
    val running = tasks.filter { it.status == "RUNNING" }
    val finished = tasks.filter { it.status != "RUNNING" }.take(FINISHED_TASK_HISTORY)

    val scope = rememberCoroutineScope()
    var showSheet by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    // 运行中每秒重绘一次，用来刷新「已运行 3分12秒」
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running.isEmpty()) {
        while (running.isNotEmpty()) {
            clock = System.currentTimeMillis()
            delay(1000)
        }
    }

    IconButton(onClick = { showSheet = true }) {
        if (running.isNotEmpty()) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            }
        } else {
            Icon(HugeIcons.Clock01, contentDescription = "后台任务")
        }
    }

    if (showSheet) {
        ModalBottomSheet(onDismissRequest = { showSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (running.isEmpty()) "后台任务" else "${running.size} 个后台任务",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (running.isEmpty() && finished.isEmpty()) {
                    Text(
                        text = "没有后台任务。可以让 AI 用 bg_start 起一个。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                running.forEach { task ->
                    TaskRow(
                        task = task,
                        now = clock,
                        onOpen = { detailId = task.id },
                        onStop = { scope.launch { manager.cancel(task.id) } },
                    )
                }
                if (finished.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "已结束 ${finished.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    finished.forEach { task ->
                        TaskRow(
                            task = task,
                            now = clock,
                            onOpen = { detailId = task.id },
                            onStop = null,
                        )
                    }
                }
            }
        }
    }

    detailId?.let { id ->
        BackgroundTaskDetailDialog(
            taskId = id,
            manager = manager,
            onDismiss = { detailId = null },
        )
    }
}

@Composable
private fun TaskRow(
    task: BackgroundTaskEntity,
    now: Long,
    onOpen: () -> Unit,
    onStop: (() -> Unit)?,
) {
    val running = task.status == "RUNNING"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (running) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                HugeIcons.Clock01,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.outline,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title.ifBlank { task.payload },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = "${typeText(task.type)} · ${statusText(task.status)} · ${durationText(task.startedAt, task.finishedAt, now)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onStop != null) {
            IconButton(onClick = onStop, modifier = Modifier.size(28.dp)) {
                Icon(
                    HugeIcons.Cancel01,
                    contentDescription = "停止",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * 任务详情：shell 显示终端风格的输出，AI 子任务显示生成结果。
 * 运行中每秒拉一次最新日志并自动滚到底部。
 */
@Composable
private fun BackgroundTaskDetailDialog(
    taskId: String,
    manager: BackgroundTaskManager,
    onDismiss: () -> Unit,
) {
    var task by remember(taskId) { mutableStateOf<BackgroundTaskEntity?>(null) }
    LaunchedEffect(taskId) {
        while (true) {
            task = manager.status(taskId)
            if (task?.status != "RUNNING") break
            delay(1000)
        }
    }
    // remember 必须在提前 return 之前，避免组合结构在 null → 有值时跳位
    val detailScope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val current = task ?: return
    val body = current.result?.takeIf { it.isNotBlank() } ?: current.log
    LaunchedEffect(body.length) {
        // 输出追加时贴到底部，像看终端一样
        scroll.animateScrollTo(scroll.maxValue)
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = current.title.ifBlank { current.payload },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "${typeText(current.type)} · ${statusText(current.status)} · ${durationText(current.startedAt, current.finishedAt, System.currentTimeMillis())}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "命令：${current.payload}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                HorizontalDivider()
                Text(
                    text = body.ifBlank { "（暂无输出）" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(scroll),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = {
            if (current.status == "RUNNING") {
                TextButton(onClick = {
                    detailScope.launch { manager.cancel(current.id) }
                }) { Text("停止") }
            }
        },
    )
}

private fun typeText(type: String): String = when (type) {
    "SHELL" -> "命令"
    "AGENT" -> "AI 子任务"
    else -> type
}

private fun statusText(status: String): String = when (status) {
    "RUNNING" -> "运行中"
    "DONE" -> "已完成"
    "FAILED" -> "失败"
    "CANCELLED" -> "已取消"
    else -> status
}

/** 把起止时间格式化成「3分12秒」；运行中按当前时间算 */
private fun durationText(start: Long?, end: Long?, now: Long): String {
    val from = start ?: return "-"
    val ms = ((end ?: now) - from).coerceAtLeast(0)
    val seconds = ms / 1000
    return when {
        seconds < 60 -> "${seconds}秒"
        seconds < 3600 -> "${seconds / 60}分${seconds % 60}秒"
        else -> "${seconds / 3600}时${(seconds % 3600) / 60}分"
    }
}
