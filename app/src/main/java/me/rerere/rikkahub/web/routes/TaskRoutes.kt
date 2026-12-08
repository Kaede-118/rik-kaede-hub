package me.rerere.rikkahub.web.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.tasks.BackgroundTaskManager
import me.rerere.rikkahub.data.db.entity.BackgroundTaskEntity
import org.koin.java.KoinJavaComponent

/** 后台任务在 Web 端的展示形态 */
@Serializable
data class BackgroundTaskDto(
    val id: String,
    val type: String,
    val title: String,
    val payload: String,
    val status: String,
    val createdAt: Long,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val exitCode: Int? = null,
    val result: String? = null,
    val log: String = "",
    val conversationId: String? = null,
)

private fun BackgroundTaskEntity.toDto() = BackgroundTaskDto(
    id = id,
    type = type,
    title = title,
    payload = payload,
    status = status,
    createdAt = createdAt,
    startedAt = startedAt,
    finishedAt = finishedAt,
    exitCode = exitCode,
    result = result,
    log = log,
    conversationId = conversationId,
)

/**
 * 后台任务接口：顶栏图标轮询列表，点开详情再拉单条完整日志。
 *
 * 懒取管理器，避免为了一个路由去改 startWebServer 的签名。
 */
fun Route.taskRoutes() {
    val manager: BackgroundTaskManager by lazy {
        KoinJavaComponent.get(BackgroundTaskManager::class.java)
    }

    get("/tasks") {
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 20
        call.respond(manager.recent(limit).map { it.toDto() })
    }

    post("/tasks/{id}/cancel") {
        val id = call.parameters["id"].orEmpty()
        call.respond(mapOf("cancelled" to manager.cancel(id)))
    }

    get("/tasks/{id}") {
        val id = call.parameters["id"].orEmpty()
        val task = manager.status(id)
        if (task == null) {
            call.respond(HttpStatusCode.NotFound, mapOf("error" to "task not found"))
        } else {
            call.respond(task.toDto())
        }
    }
}
