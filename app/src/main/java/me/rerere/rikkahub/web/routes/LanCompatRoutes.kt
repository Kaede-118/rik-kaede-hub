package me.rerere.rikkahub.web.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/** `/api/chat` 同步等待上限：超过就转后台返回 202（常量便于调） */
private const val CHAT_SYNC_WAIT_MS = 30_000L
/** 等待期间轮询生成状态的间隔 */
private const val CHAT_POLL_INTERVAL_MS = 250L
/** 幂等键 / 轮次记录的保留时长 */
private const val COMPAT_TURN_TTL_MS = 3_600_000L

/**
 * 统一发消息请求：字段名与 `dsh-lan-bridge` 的 `POST /api/chat` 对齐。
 *
 * [expect] 是 RKH 特有：`reply` 唤起一轮、`none` 只入库。
 * [idempotencyKey] 相同则复用同一个 turnId，不会重复投递。
 */
@Serializable
data class UnifiedChatRequest(
    val message: String = "",
    val session: String? = null,
    val source: String? = null,
    val expect: String? = null,
    val async: Boolean? = null,
    val idempotencyKey: String? = null,
)

private data class CompatTurn(val turnId: String, val conversationId: Uuid, val createdAt: Long)

/**
 * 与局域网桥对称的接口集合。
 *
 * - `POST /api/chat`：发消息。202 = 已受理（不是失败，客户端不要重试）；
 *   同步最多等 [CHAT_SYNC_WAIT_MS]，超时就静默转后台并回固定句式 `hint`。
 * - `GET /api/history?session=&since=`：按 seq 补拉 user/assistant 文本。
 * - `GET /api/latest`：解析最近活跃会话。
 */
fun Route.lanCompatRoutes(
    chatService: ChatService,
    conversationRepo: ConversationRepository,
) {
    val turns = ConcurrentHashMap<String, CompatTurn>()
    val idempotency = ConcurrentHashMap<String, String>()

    post("/chat") {
        val request = call.receive<UnifiedChatRequest>()
        val text = request.message.trim()
        if (text.isEmpty()) throw BadRequestException("message is required")
        val conversationId = resolveCompatSession(conversationRepo, request.session)

        val now = System.currentTimeMillis()
        turns.entries.removeIf { now - it.value.createdAt > COMPAT_TURN_TTL_MS }
        val idempotencyKey = request.idempotencyKey?.trim()?.takeIf { it.isNotEmpty() }
        val existingTurnId = idempotencyKey?.let { idempotency[it] }
        val turnId = existingTurnId
            ?: ("turn-" + java.util.UUID.randomUUID().toString().replace("-", "").take(12))

        if (existingTurnId == null) {
            if (idempotencyKey != null) idempotency[idempotencyKey] = turnId
            turns[turnId] = CompatTurn(turnId, conversationId, now)
            chatService.injectLanMessage(
                conversationId = conversationId,
                from = request.source?.trim()?.takeIf { it.isNotEmpty() } ?: "bridge",
                text = text,
                expect = if (request.expect?.trim()?.lowercase() == "none") "none" else "reply",
            )
        }

        // 同步最多等 N 秒；超时就当「已受理」返回，客户端拿 turnId 继续取。
        if (existingTurnId == null && request.async != true) {
            val deadline = System.currentTimeMillis() + CHAT_SYNC_WAIT_MS
            while (System.currentTimeMillis() < deadline && chatService.isGenerating(conversationId)) {
                delay(CHAT_POLL_INTERVAL_MS)
            }
        }
        val stillRunning = chatService.isGenerating(conversationId)
        val body = buildJsonObject {
            put("accepted", true)
            put("turnId", turnId)
            put("session", conversationId.toString())
            put("stillRunning", stillRunning)
            if (stillRunning) {
                // 固定句式：模型只认这一句，别在这里加额外的调教说明（每轮都会进上下文）
                put("hint", "这轮还在跑已转后台，turnId=" + turnId + "，用 bg_wait 或 bg_log 继续取")
            }
        }
        call.respond(if (stillRunning) HttpStatusCode.Accepted else HttpStatusCode.OK, body)
    }

    get("/latest") {
        val id = conversationRepo.getLatestConversationId()
            ?: throw NotFoundException("no conversation available")
        val conversation = conversationRepo.getConversationById(id)
            ?: throw NotFoundException("conversation not found")
        call.respond(
            buildJsonObject {
                put("id", id.toString())
                put("title", conversation.title)
                put("updateAt", conversation.updateAt.toEpochMilli())
            },
        )
    }

    get("/history") {
        val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
        val conversationId = resolveCompatSession(conversationRepo, call.request.queryParameters["session"])
        val conversation = conversationRepo.getConversationById(conversationId)
            ?: throw NotFoundException("conversation not found")
        val from = "rkh:" + conversationId.toString().replace("-", "").take(8)
        val items = buildJsonArray {
            conversation.messageNodes.forEachIndexed { index, node ->
                val seq = (index + 1).toLong()
                if (seq <= since) return@forEachIndexed
                val message = node.currentMessage
                val text = message.parts
                    .filterIsInstance<UIMessagePart.Text>()
                    .joinToString("\n") { it.text }
                    .trim()
                if (text.isEmpty()) return@forEachIndexed
                add(
                    buildJsonObject {
                        put("from", from)
                        put("seq", seq)
                        put("role", if (message.role == MessageRole.USER) "user" else "assistant")
                        put("text", text)
                    },
                )
            }
        }
        call.respond(buildJsonObject { put("items", items) })
    }
}

/** 解析目标会话：显式 id 优先，否则取最近更新的那一个 */
private suspend fun resolveCompatSession(repo: ConversationRepository, session: String?): Uuid {
    val raw = session?.trim()
    if (!raw.isNullOrEmpty() && raw != "latest") {
        return runCatching { Uuid.parse(raw) }
            .getOrElse { throw BadRequestException("invalid session id") }
    }
    return repo.getLatestConversationId() ?: throw NotFoundException("no conversation available")
}