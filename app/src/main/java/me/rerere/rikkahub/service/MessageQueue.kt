package me.rerere.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.rerere.ai.ui.ReplyRef
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.localFileUrls
import kotlin.uuid.Uuid

data class QueuedMessage(
    val id: Uuid = Uuid.random(),
    val parts: List<UIMessagePart>,
    val answer: Boolean = true,
    val isEditing: Boolean = false,
    // Optional in-memory observer; null result means the queued message was withdrawn.
    val reply: CompletableDeferred<String?>? = null,
    /** 这条待发消息引用了哪条历史消息；null 表示普通消息 */
    val replyTo: ReplyRef? = null,
)

data class MessageQueueState(
    val messages: List<QueuedMessage> = emptyList(),
    val paused: Boolean = false,
    /**
     * 已经在当前生成回合中途插入、但本轮还没生成完的消息。
     *
     * 与 [messages] 分开：它们不再是「待发送」，只是给界面一个「本轮已插入」的提示。
     */
    val steering: List<QueuedMessage> = emptyList(),
)

internal fun unreferencedQueuedAttachmentUrls(
    previous: QueuedMessage,
    conversations: List<Conversation>,
    pendingMessages: List<QueuedMessage>,
): Set<String> {
    val retainedParts = conversations.flatMap { conversation ->
        conversation.messageNodes.flatMap { node -> node.messages.flatMap { it.parts } }
    } + pendingMessages.flatMap { it.parts }
    return previous.parts.localFileUrls() - retainedParts.localFileUrls()
}

/** Pending input is kept outside conversation history until dispatched. */
class MessageQueuePausedException : IllegalStateException()

class MessageQueue {
    private val mutableState = MutableStateFlow(MessageQueueState())
    val state = mutableState.asStateFlow()

    @Synchronized
    fun enqueue(
        parts: List<UIMessagePart>,
        answer: Boolean = true,
        reply: CompletableDeferred<String?>? = null,
        replyTo: ReplyRef? = null,
    ) {
        if (parts.isEmptyInputMessage()) {
            reply?.complete(null)
            return
        }
        mutableState.value = state.value.copy(
            messages = state.value.messages + QueuedMessage(
                parts = parts.toList(),
                answer = answer,
                reply = reply,
                replyTo = replyTo,
            ),
        )
    }

    @Synchronized
    fun takeNext(): QueuedMessage? {
        val current = state.value
        if (current.paused) return null
        val next = current.messages.firstOrNull()?.takeUnless { it.isEditing } ?: return null
        mutableState.value = current.copy(messages = current.messages.drop(1))
        return next
    }

    /**
     * 取一条可以在当前生成回合中途插入的消息。
     *
     * 顺序仍然先来后到，但会跳过正在编辑的条目和带 [QueuedMessage.reply] 观察者的语音消息：
     * 语音要自己的回复通道，混进当前回合会让它的 deferred 永远等不到结果。
     */
    @Synchronized
    fun takeNextSteerable(): QueuedMessage? {
        val current = state.value
        if (current.paused) return null
        val target = current.messages.firstOrNull { !it.isEditing && it.reply == null } ?: return null
        mutableState.value = current.copy(
            messages = current.messages.filterNot { it.id == target.id },
            steering = current.steering + target,
        )
        return target
    }

    /** 本轮生成结束：清掉「已插入」提示（消息本身已经写进对话） */
    @Synchronized
    fun clearSteering() {
        if (state.value.steering.isEmpty()) return
        mutableState.value = state.value.copy(steering = emptyList())
    }

    /** 取出指定排队消息（「立即插话」要先把它从原位置摘出来） */
    @Synchronized
    fun takeById(id: Uuid): QueuedMessage? {
        val current = state.value
        val target = current.messages.find { it.id == id } ?: return null
        mutableState.value =
            current.copy(messages = current.messages.filterNot { it.id == id })
        return target
    }

    /** 放到队首：立即插话要先于其他排队消息派发 */
    @Synchronized
    fun prepend(message: QueuedMessage) {
        val current = state.value
        mutableState.value = current.copy(
            messages = listOf(message) + current.messages.filterNot { it.id == message.id },
        )
    }

    @Synchronized
    fun remove(id: Uuid): QueuedMessage? {
        val removed = state.value.messages.find { it.id == id } ?: return null
        mutableState.value =
            state.value.copy(messages = state.value.messages.filterNot { it.id == id })
        removed.reply?.complete(null)
        return removed
    }

    @Synchronized
    fun beginEdit(id: Uuid): QueuedMessage? {
        val message = state.value.messages.find { it.id == id && !it.isEditing } ?: return null
        mutableState.value = state.value.copy(
            messages = state.value.messages.map { if (it.id == id) it.copy(isEditing = true) else it },
        )
        return message
    }

    @Synchronized
    fun finishEdit(id: Uuid, parts: List<UIMessagePart>? = null): QueuedMessage? {
        if (parts != null && parts.isEmptyInputMessage()) return null
        val previous = state.value.messages.find { it.id == id } ?: return null
        mutableState.value = state.value.copy(
            messages = state.value.messages.map {
                if (it.id == id) it.copy(
                    parts = parts?.toList() ?: it.parts,
                    isEditing = false
                ) else it
            },
        )
        // 取消编辑只释放占位，不能清理原附件。
        return previous.takeIf { parts != null }
    }

    @Synchronized
    fun pause() {
        mutableState.value = state.value.copy(paused = true)
        state.value.messages.forEach { it.reply?.completeExceptionally(MessageQueuePausedException()) }
    }

    fun failReplyWaiters(message: String) {
        state.value.messages.forEach {
            it.reply?.completeExceptionally(IllegalStateException(message))
        }
    }

    @Synchronized
    fun resume() {
        mutableState.value = state.value.copy(paused = false)
    }
}
