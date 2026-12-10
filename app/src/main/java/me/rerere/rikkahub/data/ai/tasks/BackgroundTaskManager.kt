package me.rerere.rikkahub.data.ai.tasks

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.dao.BackgroundTaskDAO
import me.rerere.rikkahub.data.db.entity.BackgroundTaskEntity
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.service.ChatService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/** 后台任务类型：shell 命令 / AI 子任务 */
enum class BackgroundTaskType { SHELL, AGENT }

/** 后台任务状态 */
enum class BackgroundTaskStatus { RUNNING, DONE, FAILED, CANCELLED }

/**
 * 后台任务执行器。
 *
 * 设计对标 DSH 的 job：工具只负责派活并拿到 id，任务在本进程的协程里继续跑；
 * 状态、日志、结果都落库，所以 App 重启后还能按 id 查历史（未完成的会被标记为中断）。
 * 任务结束时把结果注入会话，并让模型接着生成。
 */
/** 子任务固定使用的系统提示词：独立、只完成交给它的事、看不到主窗对话 */
private val SUBAGENT_SYSTEM_PROMPT = """
You are a standalone background subtask. You cannot see the main conversation unless the task text quotes it.
Complete only the instruction you were given, keep tools use to what is needed, and reply with a concise result the caller can read directly.
Do not roleplay, do not adopt any persona, and do not ask the user questions — return the answer instead.
""".trimIndent()

class BackgroundTaskManager(
    private val dao: BackgroundTaskDAO,
    private val appScope: AppScope,
    private val settingsStore: SettingsStore,
) : KoinComponent {

    // 懒注入：ChatService 装配工具时会间接依赖本类，构造期取它会形成循环
    private val chatService: ChatService by inject()

    private val jobs = ConcurrentHashMap<String, Job>()
    private val buffers = ConcurrentHashMap<String, StringBuilder>()
    private val lastFlush = ConcurrentHashMap<String, Long>()

    /** 等待信号：任务结束时完成，task_wait 靠它阻塞 */
    private val signals = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    /** 单次日志落库的最小间隔，避免每读一段都写盘 */
    private val flushIntervalMs = 400L

    /** 结果注入时截断的字符数 */
    private val injectLimit = 8000

    /** 启动一条 shell 命令，立刻返回任务 id */
    suspend fun startShell(conversationId: Uuid?, command: String, title: String?): String {
        val id = newId()
        val now = System.currentTimeMillis()
        val entity = BackgroundTaskEntity(
            id = id,
            type = BackgroundTaskType.SHELL.name,
            title = title?.trim()?.takeIf { it.isNotEmpty() } ?: command.take(60),
            payload = command,
            conversationId = conversationId?.toString(),
            status = BackgroundTaskStatus.RUNNING.name,
            createdAt = now,
            startedAt = now,
        )
        dao.upsert(entity)
        buffers[id] = StringBuilder()
        launchTracked(id) { runShell(id, command) }
        return id
    }

    /**
     * 启动一个 AI 子任务，立刻返回任务 id。
     *
     * @param withContext 是否带上本会话最近 12 条消息。默认 false——子任务应是独立会话，
     *   否则会把主窗的历史（包括工具调用记录）带进去，既串味又费 token。
     */
    suspend fun startAgent(
        conversationId: Uuid,
        prompt: String,
        title: String?,
        withContext: Boolean = false,
    ): String {
        val id = newId()
        val now = System.currentTimeMillis()
        val entity = BackgroundTaskEntity(
            id = id,
            type = BackgroundTaskType.AGENT.name,
            title = title?.trim()?.takeIf { it.isNotEmpty() } ?: prompt.take(60),
            payload = prompt,
            conversationId = conversationId.toString(),
            status = BackgroundTaskStatus.RUNNING.name,
            createdAt = now,
            startedAt = now,
        )
        dao.upsert(entity)
        buffers[id] = StringBuilder()
        launchTracked(id) { runAgent(id, conversationId, prompt, withContext) }
        return id
    }

    suspend fun status(id: String): BackgroundTaskEntity? = dao.get(id)

    /**
     * 取日志的增量部分。
     * @return 从 [offset] 开始的新增文本，以及新的 offset
     */
    suspend fun log(id: String, offset: Int): Pair<String, Int> {
        val task = dao.get(id) ?: return "" to offset
        val safeOffset = offset.coerceIn(0, task.log.length)
        return task.log.substring(safeOffset) to task.log.length
    }

    suspend fun result(id: String): BackgroundTaskEntity? = dao.get(id)

    /** 最近任务流：顶栏图标和列表面板观察它，任务状态变化会自动刷新 */
    fun tasksFlow(limit: Int = 20): kotlinx.coroutines.flow.Flow<List<BackgroundTaskEntity>> =
        dao.recentFlow(limit)

    suspend fun recent(limit: Int = 20): List<BackgroundTaskEntity> =
        withContext(Dispatchers.IO) { dao.recent(limit) }

    /**
     * 等待任务结束，最多等 [timeoutMs] 毫秒。
     * 超时返回 false，调用方（模型）可以先去干别的，之后再等。
     */
    suspend fun await(id: String, timeoutMs: Long): Boolean {
        val task = dao.get(id) ?: return true
        if (task.status != BackgroundTaskStatus.RUNNING.name) return true
        val signal = signals.getOrPut(id) { CompletableDeferred() }
        return withTimeoutOrNull(timeoutMs.coerceIn(1_000L, 600_000L)) {
            signal.await()
            true
        } ?: false
    }

    /** 用户「插话」信号：发新消息时唤醒正在等的 bg_wait（任务本身不取消） */
    private val userMessageSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /** bg_wait 的三种结局：完成 / 超时 / 被用户插话打断 */
    sealed interface WaitOutcome {
        data object Finished : WaitOutcome
        data object TimedOut : WaitOutcome
        data object InterruptedByUser : WaitOutcome
    }

    /**
     * 用户发了新消息：唤醒所有正在 bg_wait 的等待点。
     *
     * 只结束「这次等待」，不取消后台任务、也不取消整轮；调用方拿到
     * [WaitOutcome.InterruptedByUser] 后按中性结果返回，agent loop 继续处理新消息。
     */
    fun notifyUserMessage() {
        userMessageSignal.tryEmit(Unit)
    }

    /**
     * 等待任务结果，同时监听用户插话。
     *
     * 三选一先到先得：任务完成 → [WaitOutcome.Finished]；用户发消息 →
     * [WaitOutcome.InterruptedByUser]；超时 → [WaitOutcome.TimedOut]。
     */
    suspend fun awaitOutcome(id: String, timeoutMs: Long): WaitOutcome {
        val task = dao.get(id) ?: return WaitOutcome.Finished
        if (task.status != BackgroundTaskStatus.RUNNING.name) return WaitOutcome.Finished
        val signal = signals.getOrPut(id) { CompletableDeferred() }
        return withTimeoutOrNull(timeoutMs.coerceIn(1_000L, 600_000L)) {
            coroutineScope {
                val finished = async {
                    signal.await()
                    WaitOutcome.Finished
                }
                val interrupted = async {
                    userMessageSignal.first()
                    WaitOutcome.InterruptedByUser
                }
                val outcome = select<WaitOutcome> {
                    finished.onAwait { it }
                    interrupted.onAwait { it }
                }
                finished.cancel()
                interrupted.cancel()
                outcome
            }
        } ?: WaitOutcome.TimedOut
    }

    /** 取消任务：shell 直接杀进程，AI 取消协程 */
    suspend fun cancel(id: String): Boolean {
        val job = jobs.remove(id) ?: return false
        job.cancel()
        val task = dao.get(id) ?: return true
        if (task.status == BackgroundTaskStatus.RUNNING.name) {
            dao.finish(
                id = id,
                status = BackgroundTaskStatus.CANCELLED.name,
                finishedAt = System.currentTimeMillis(),
                exitCode = null,
                result = "已取消",
                log = buffers[id]?.toString().orEmpty(),
            )
        }
        return true
    }

    /**
     * 启动时恢复：把上次没跑完的任务标记为中断，并补注入已完成但没进会话的结果。
     */
    suspend fun recoverOnStartup() {
        withContext(Dispatchers.IO) {
            dao.running().forEach { task ->
                dao.finish(
                    id = task.id,
                    status = BackgroundTaskStatus.FAILED.name,
                    finishedAt = System.currentTimeMillis(),
                    exitCode = null,
                    result = "应用重启，任务已中断",
                    log = task.log,
                )
            }
            dao.pendingInjection().forEach { task ->
                injectResult(task)
            }
        }
    }

    private fun newId(): String = "bg" + Uuid.random().toString().replace("-", "").take(10)

    private fun launchTracked(id: String, block: suspend () -> Unit) {
        val job = appScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                appendLog(id, "[error] " + (e.message ?: "") + "\n")
                finish(id, BackgroundTaskStatus.FAILED, null, e.message ?: "unknown error")
            } finally {
                jobs.remove(id)
            }
        }
        jobs[id] = job
    }

    /** 执行 shell 命令，边跑边把输出写进日志 */
    private suspend fun runShell(id: String, command: String) {
        var exitCode: Int? = null
        var error: String? = null
        try {
            val process = ProcessBuilder("sh", "-c", command).start()
            coroutineScope {
                val out = launch { pump(process.inputStream, id) }
                val err = launch { pump(process.errorStream, id) }
                exitCode = process.waitFor()
                out.join()
                err.join()
            }
        } catch (e: Exception) {
            error = e.message
        }
        if (error == null && exitCode == 0) {
            finish(id, BackgroundTaskStatus.DONE, exitCode, null)
        } else {
            finish(id, BackgroundTaskStatus.FAILED, exitCode, error ?: "命令退出码 ${exitCode}")
        }
    }

    /** 执行 AI 子任务：用当前会话的助手设定跑一轮生成 */
    private suspend fun runAgent(
        id: String,
        conversationId: Uuid,
        prompt: String,
        withContext: Boolean,
    ) {
        val settings = settingsStore.awaitLoaded()
        val conversation = chatService.getConversationFlow(conversationId).value
        // 子任务不继承主窗助手的人设与记忆：它只该完成被交给的那件事
        val assistant = settings.getAssistantOf(conversation).copy(
            systemPrompt = SUBAGENT_SYSTEM_PROMPT,
            enableMemory = false,
            enableMemoryRag = false,
            useGlobalMemory = false,
        )
        // 默认独立生成：不带主窗历史；显式要求时也只给最近 12 条
        val history = if (withContext) conversation.currentMessages.takeLast(12) else emptyList()
        val answer = chatService.generateForAssistant(
            assistant = assistant,
            settings = settings,
            prompt = prompt,
            history = history,
            conversationId = conversationId,
        )
        appendLog(id, answer)
        finish(id, BackgroundTaskStatus.DONE, 0, null)
    }

    private suspend fun pump(stream: InputStream, id: String) {
        val chunk = ByteArray(4096)
        stream.use { input ->
            while (true) {
                val read = input.read(chunk)
                if (read <= 0) break
                appendLog(id, String(chunk, 0, read))
            }
        }
    }

    private suspend fun appendLog(id: String, text: String) {
        if (text.isEmpty()) return
        synchronized(this) {
            buffers[id]?.append(text)
        }
        val now = System.currentTimeMillis()
        val previous = lastFlush[id] ?: 0L
        if (now - previous < flushIntervalMs) return
        lastFlush[id] = now
        dao.updateLog(id, buffers[id]?.toString().orEmpty())
    }

    private suspend fun finish(
        id: String,
        status: BackgroundTaskStatus,
        exitCode: Int?,
        error: String?,
    ) {
        val log = buffers[id]?.toString().orEmpty()
        val result = error ?: log.takeLast(injectLimit)
        dao.finish(
            id = id,
            status = status.name,
            finishedAt = System.currentTimeMillis(),
            exitCode = exitCode,
            result = result,
            log = log,
        )
        // 唤醒可能在 task_wait 里等着的模型
        signals.remove(id)?.complete(Unit)
        val task = dao.get(id) ?: return
        injectResult(task)
    }

    /** 把结果注入会话并让模型继续生成；没有会话或已注入过就跳过 */
    private suspend fun injectResult(task: BackgroundTaskEntity) {
        if (task.injected) return
        val conversationId = task.conversationId
            ?.let { runCatching { Uuid.parse(it) }.getOrNull() }
            ?: return
        dao.markInjected(task.id)
        // 类型与状态用中文，避免界面上出现 SHELL / DONE 这种英文枚举
        val typeLabel = when (task.type) {
            BackgroundTaskType.SHELL.name -> "命令"
            BackgroundTaskType.AGENT.name -> "AI 子任务"
            else -> task.type
        }
        val statusLabel = when (task.status) {
            BackgroundTaskStatus.DONE.name -> "已完成"
            BackgroundTaskStatus.FAILED.name -> "失败"
            BackgroundTaskStatus.CANCELLED.name -> "已取消"
            BackgroundTaskStatus.RUNNING.name -> "运行中"
            else -> task.status
        }
        val summary = buildString {
            // 首行写死身份标记：这是系统事件，不是用户发来的消息
            appendLine("【系统事件】后台任务 ${task.id} $statusLabel（$typeLabel）。")
            appendLine("（这是后台任务的结果，不是用户的发言；需要完整输出请用 bg_result。）")
            task.title.takeIf { it.isNotBlank() }?.let { appendLine("标题：$it") }
            task.result?.takeIf { it.isNotBlank() }?.let {
                appendLine("结果：")
                append(it)
            }
        }
        chatService.injectBackgroundTaskResult(
            conversationId = conversationId,
            toolCallId = "bgtask_${task.id}",
            toolName = me.rerere.rikkahub.data.ai.tools.BACKGROUND_TASK_TOOL_NAME,
            title = task.title.ifBlank { task.payload.take(40) },
            statusText = statusLabel,
            text = summary,
        )
    }
}
