package me.rerere.rikkahub.web.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException

/**
 * 局域网消息注入请求。
 *
 * [session] 为 null 或 "latest" 时落到最近更新的会话；
 * [address] 交给模型当回连方式，[note] 是给模型的附加说明。
 */
@Serializable
data class LanMessageRequest(
    val session: String? = null,
    val from: String? = null,
    val address: String? = null,
    val title: String? = null,
    val summary: String? = null,
    val text: String = "",
    val note: String? = null,
    /** `reply`（默认）唤起一轮；`none` 只入库，不触发模型 */
    val expect: String? = null,
)

/**
 * 局域网消息接口：别的设备/进程往会话里投一条消息，并自动触发一轮回复。
 */
fun Route.lanMessageRoutes(
    chatService: ChatService,
    conversationRepo: ConversationRepository,
) {
    post("/messages/lan") {
        val request = call.receive<LanMessageRequest>()
        if (request.text.isBlank()) {
            throw BadRequestException("text is required")
        }

        val conversationId = resolveSession(conversationRepo, request.session)
        chatService.injectLanMessage(
            conversationId = conversationId,
            from = request.from?.trim()?.takeIf { it.isNotEmpty() } ?: "unknown",
            text = request.text,
            address = request.address?.trim()?.takeIf { it.isNotEmpty() },
            title = request.title?.trim()?.takeIf { it.isNotEmpty() },
            summary = request.summary?.trim()?.takeIf { it.isNotEmpty() },
            note = request.note?.trim()?.takeIf { it.isNotEmpty() },
            expect = when (request.expect?.trim()?.lowercase()) {
                "none" -> "none"
                else -> "reply"
            },
        )
        call.respond(HttpStatusCode.Accepted, mapOf("ok" to true))
    }
}

/** 解析目标会话：显式 id 优先，否则取最近更新的那一个 */
private suspend fun resolveSession(repo: ConversationRepository, session: String?): Uuid {
    val raw = session?.trim()
    if (!raw.isNullOrEmpty() && raw != "latest") {
        return runCatching { Uuid.parse(raw) }
            .getOrElse { throw BadRequestException("invalid session id") }
    }
    return repo.getLatestConversationId() ?: throw NotFoundException("no conversation available")
}
