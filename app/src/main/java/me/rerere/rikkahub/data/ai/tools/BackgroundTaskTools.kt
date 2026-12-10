package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tasks.BackgroundTaskManager
import java.time.Instant
import kotlin.uuid.Uuid

/**
 * 后台任务工具：派活、等待、查询、取消。
 *
 * 与 DSH 的 job 工具对齐——bg_start 立即返回 id，bg_wait 最多等一小段时间，
 * 超时后模型可以先去干别的再回来等；任务结束也会自动注入本会话并继续生成。
 */
/** 后台任务结果注入用的工具名：历史里表现为一条工具条气泡，请求期转成 system 文本 */
const val BACKGROUND_TASK_TOOL_NAME = "background_task"

fun createBackgroundTaskTools(
    manager: BackgroundTaskManager,
    conversationId: Uuid,
): List<Tool> = listOf(
    Tool(
        name = "bg_start",
        description = """
            Start a long-running task in the background on the phone and return its id immediately.
            type=shell: command is run with sh -c. type=agent: prompt is handed to a sub-agent that runs a full
            generation with the current assistant's settings.
            Use bg_wait to collect the result, or bg_status / bg_log / bg_result to poll by id.
            When the task finishes its result is also injected into this conversation automatically.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("type", stringSchema("shell or agent"))
                    put("command", stringSchema("Shell command when type=shell, e.g. 'ls -la /sdcard/Download'"))
                    put("prompt", stringSchema("Complete instructions for the sub-agent when type=agent"))
                    put("title", stringSchema(
                        "Short name of this task, shown as the tool row title. " +
                            "Use a concrete noun phrase within 24 characters, e.g. '跑一遍单元测试' or '整理 Downloads'. Required."
                    ))
                    put("context", stringSchema("For type=agent: none (default, standalone subtask) or recent (also pass the last 12 messages of this conversation)"))
                },
                required = listOf("type", "title")
            )
        },
        execute = { args ->
            val type = args.string("type").lowercase()
            // title 就是任务名：既是工具条标题，也是后台任务列表里显示的名字
            // （以前 note 和 title 语义重复，2026-12-11 合并成 title）
            val title = args.string("title").trim()
                .ifBlank { args.string("command").trim() }
                .ifBlank { args.string("prompt").trim() }
                .take(60)
            val id = when (type) {
                "shell" -> manager.startShell(conversationId, args.string("command"), title)
                "agent" -> manager.startAgent(
                    conversationId = conversationId,
                    prompt = args.string("prompt"),
                    title = title,
                    withContext = (args.jsonObject["context"] as? JsonPrimitive)?.contentOrNull == "recent",
                )
                else -> error("type must be shell or agent")
            }
            toolOutput {
                put("task_id", id)
                put("status", "RUNNING")
                put("title", title)
                put("message", "后台任务已启动，可以用 bg_wait 取结果；等待超时不会取消任务。")
            }
        }
    ),
    Tool(
        name = "bg_wait",
        description = """
            Wait up to timeout_ms for a background task to finish.
            Returns finished=true with the result when it completes, or finished=false when the timeout hits —
            in that case the task is still running and you can do something else, then wait again.
            If the user sends a new message while you wait, this turn is stopped early; the task itself keeps running,
            so just call bg_wait again (or bg_log) later instead of assuming it failed.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("id", stringSchema("Task id returned by bg_start"))
                    put("timeout_ms", buildJsonObject {
                        put("type", "integer")
                        put("description", "Max wait in milliseconds (1000-600000, default 60000)")
                    })
                    put("title", stringSchema(
                        "Short title of this wait, shown as the tool row title. " +
                            "One sentence about what you are waiting for, e.g. '等单元测试跑完'. Required."
                    ))
                },
                required = listOf("id", "title")
            )
        },
        execute = { args ->
            val id = args.string("id")
            // 和 bg_start 一样用 title：等待说明就是工具条标题
            val title = args.string("title").trim()
            val timeout = (args.jsonObject["timeout_ms"] as? JsonPrimitive)?.content?.toLongOrNull()
                ?: 60_000L
            // 等待点同时监听「用户插话」：用户一发消息就结束等待并中性返回，
            // 不取消后台任务，也不把整轮打掉——agent loop 接着处理他这条消息。
            val outcome = manager.awaitOutcome(id, timeout)
            val task = manager.status(id)
            val message = when (outcome) {
                BackgroundTaskManager.WaitOutcome.Finished -> "任务已结束，结果见 result。"
                BackgroundTaskManager.WaitOutcome.TimedOut ->
                    "这次等待没等到新输出，任务还在跑；稍后再 bg_wait，或用 bg_log 看进度。"
                BackgroundTaskManager.WaitOutcome.InterruptedByUser ->
                    "用户插话了，本轮先停下等待；任务仍在后台跑，之后用 bg_wait 或 bg_log 继续取。"
            }
            toolOutput {
                put("task_id", id)
                put("title", title)
                put("finished", outcome == BackgroundTaskManager.WaitOutcome.Finished)
                put("status", task?.status ?: "UNKNOWN")
                put("message", message)
                task?.result?.takeIf { it.isNotBlank() }?.let { put("result", it.take(8000)) }
            }
        }
    ),
    Tool(
        name = "bg_status",
        description = "Get the current status, exit code and timing of a background task.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject { put("id", stringSchema("Task id")) },
                required = listOf("id")
            )
        },
        execute = { args ->
            val id = args.string("id")
            val task = manager.status(id)
            toolOutput {
                if (task == null) {
                    put("error", "task $id not found")
                } else {
                    put("task_id", task.id)
                    put("type", task.type)
                    put("title", task.title)
                    put("status", task.status)
                    task.exitCode?.let { put("exit_code", it) }
                    put("created_at", Instant.ofEpochMilli(task.createdAt).toString())
                    task.finishedAt?.let { put("finished_at", Instant.ofEpochMilli(it).toString()) }
                }
            }
        }
    ),
    Tool(
        name = "bg_log",
        description = "Read new output of a background task since the given byte offset. Use it to watch progress.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("id", stringSchema("Task id"))
                    put("offset", buildJsonObject {
                        put("type", "integer")
                        put("description", "Character offset returned by the previous call; omit or 0 to read from the start")
                    })
                },
                required = listOf("id")
            )
        },
        execute = { args ->
            val id = args.string("id")
            val offset = (args.jsonObject["offset"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
            val (text, next) = manager.log(id, offset)
            toolOutput {
                put("task_id", id)
                put("offset", next)
                put("text", text.take(8000))
            }
        }
    ),
    Tool(
        name = "bg_result",
        description = "Read the final result of a finished background task.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject { put("id", stringSchema("Task id")) },
                required = listOf("id")
            )
        },
        execute = { args ->
            val id = args.string("id")
            val task = manager.result(id)
            toolOutput {
                if (task == null) {
                    put("error", "没有找到任务 $id")
                } else {
                    put("task_id", task.id)
                    put("status", task.status)
                    val statusText = when (task.status) {
                        "DONE" -> "已完成"
                        "FAILED" -> "失败"
                        "CANCELLED" -> "已取消"
                        else -> "运行中"
                    }
                    put("message", "任务状态：$statusText")
                    task.result?.takeIf { it.isNotBlank() }?.let { put("result", it.take(8000)) }
                    task.exitCode?.let { put("exit_code", it) }
                }
            }
        }
    ),
    Tool(
        name = "bg_cancel",
        description = "Cancel a running background task.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject { put("id", stringSchema("Task id")) },
                required = listOf("id")
            )
        },
        execute = { args ->
            val id = args.string("id")
            val cancelled = manager.cancel(id)
            toolOutput {
                put("task_id", id)
                put("cancelled", cancelled)
            }
        }
    ),
    Tool(
        name = "bg_list",
        description = "List the most recent background tasks with their status.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("limit", buildJsonObject {
                        put("type", "integer")
                        put("description", "How many tasks to return (default 10, max 50)")
                    })
                },
                required = emptyList()
            )
        },
        execute = { args ->
            val limit = ((args.jsonObject["limit"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 10)
                .coerceIn(1, 50)
            // suspend 调用必须先拿到结果，buildJsonArray 的 lambda 不是协程体
            val tasks = manager.recent(limit)
            toolOutput {
                put("tasks", kotlinx.serialization.json.buildJsonArray {
                    tasks.forEach { task ->
                        add(buildJsonObject {
                            put("task_id", task.id)
                            put("type", task.type)
                            put("title", task.title)
                            put("status", task.status)
                            put("created_at", Instant.ofEpochMilli(task.createdAt).toString())
                        })
                    }
                })
            }
        }
    ),
)

private fun stringSchema(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
}

private fun kotlinx.serialization.json.JsonElement.string(key: String): String =
    (jsonObject[key] as? JsonPrimitive)?.contentOrNull ?: error("$key is required")

private fun toolOutput(builder: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): List<UIMessagePart> =
    listOf(UIMessagePart.Text(buildJsonObject(builder).toString()))
