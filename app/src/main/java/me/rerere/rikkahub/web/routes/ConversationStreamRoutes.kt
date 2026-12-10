package me.rerere.rikkahub.web.routes

import io.ktor.server.routing.Route
import io.ktor.server.sse.heartbeat
import io.ktor.server.sse.sse
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.service.ChatService
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/** 全局自增事件序号：客户端带 since 断点续传 */
private val subscriptionSeq = AtomicLong(0)
/** 断线重连时最多回放的最近事件条数 */
private const val SUBSCRIPTION_REPLAY_LIMIT = 200
private val subscriptionRing = ArrayDeque<Pair<Long, String>>()
private val subscriptionRingLock = Any()

/**
 * 只读订阅流：`GET /api/stream?session=<uuid>&since=<seq>`。
 *
 * 把该会话「每一条变化的正文」按 seq 顺序推给订阅方（手机端显示成旁注气泡 / 外部会话面板），
 * **不写任何 message 列表**，因此不会干扰正在跑的工具循环。
 *
 * 只推 assistant 的正文文本：reasoning（思考）段不推——那部分又长又吵，订阅方只想知道进展。
 * 断线重连时带 since，会把缓冲里序号更大的事件补发一遍（缓冲 200 条）。
 */
fun Route.subscriptionStreamRoutes(chatService: ChatService) {
    sse("/stream") {
        heartbeat {
            period = 15.seconds
        }

        val sessionParam = call.request.queryParameters["session"]?.trim().orEmpty()
        val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
        val conversationId = sessionParam
            .takeIf { it.isNotBlank() && it != "latest" }
            ?.let { runCatching { Uuid.parse(it) }.getOrNull() }

        if (conversationId == null) {
            send(data = "{\"error\":\"session is required (uuid)\"}", event = "error")
            return@sse
        }

        // 断线重连：先把 since 之后缓冲的事件补发
        val replay = synchronized(subscriptionRingLock) {
            subscriptionRing.filter { it.first > since }.map { it.second }
        }
        // 回放统一按 assistant 帧发，具体事件类型在 data.event 里
        replay.forEach { json -> send(data = json, event = "assistant") }

        var lastMessageId: Uuid? = null
        var lastText = ""
        var lastFinished = false
        chatService.getConversationEventsFlow(conversationId).collect { conversation ->
            val node = conversation.messageNodes
                .lastOrNull { it.currentMessage.role == MessageRole.ASSISTANT }
            val message = node?.currentMessage ?: return@collect
            val text = message.parts
                .filterIsInstance<UIMessagePart.Text>()
                .joinToString("") { it.text }
            // 正文没变就不推：reasoning 变化不触发，避免把思考过程也刷出去
            if (message.id == lastMessageId && text == lastText) return@collect
            lastMessageId = message.id
            lastText = text
            lastFinished = false

            val seq = subscriptionSeq.incrementAndGet()
            val json = buildJsonObject {
                put("seq", seq)
                put("event", "assistant") // 事件名对齐 dsh-lan-bridge
                put("session", conversationId.toString())
                put("messageId", message.id.toString())
                put("text", text)
            }.toString()

            synchronized(subscriptionRingLock) {
                subscriptionRing.addLast(seq to json)
                while (subscriptionRing.size > SUBSCRIPTION_REPLAY_LIMIT) {
                    subscriptionRing.removeFirst()
                }
            }
            send(data = json, event = "assistant")

            // 一轮结束补 turn_end（对齐桥的语义），订阅方据此收尾
            if (message.finishedAt != null && !lastFinished) {
                lastFinished = true
                val endSeq = subscriptionSeq.incrementAndGet()
                val endJson = buildJsonObject {
                    put("seq", endSeq)
                    put("event", "turn_end")
                    put("session", conversationId.toString())
                    put("messageId", message.id.toString())
                }.toString()
                synchronized(subscriptionRingLock) {
                    subscriptionRing.addLast(endSeq to endJson)
                    while (subscriptionRing.size > SUBSCRIPTION_REPLAY_LIMIT) {
                        subscriptionRing.removeFirst()
                    }
                }
                send(data = endJson, event = "turn_end")
            }
        }
    }
}