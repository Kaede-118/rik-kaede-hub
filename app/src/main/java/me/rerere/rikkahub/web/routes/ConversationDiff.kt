package me.rerere.rikkahub.web.routes

import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.web.dto.ConversationDto
import me.rerere.rikkahub.web.dto.MessageNodeDto

internal data class NodeDiff(
    val nodeIndex: Int,
    val node: MessageNodeDto
)

/**
 * 基于原始 [Conversation] 的单节点 diff。
 *
 * 和上面的 DTO 版本判定逻辑一致，但**不要求先把整份会话转成 DTO**——
 * 这正是 SSE 稀疏的根因：每来一个 chunk 就 toDto() 一次（长会话上 MB），
 * combine 被拖慢，StateFlow 随即把中间值合并掉。
 * 用原始对象比较，只在真的要发 node_update 时才转那一个节点。
 */
internal data class RawNodeDiff(
    val nodeIndex: Int,
    val node: MessageNode
)

internal fun Conversation.singleNodeDiffOrNull(current: Conversation): RawNodeDiff? {
    if (id != current.id || assistantId != current.assistantId || createAt != current.createAt) {
        return null
    }

    if (
        title != current.title ||
        chatSuggestions != current.chatSuggestions ||
        isPinned != current.isPinned ||
        customSystemPrompt != current.customSystemPrompt ||
        modeInjectionIds != current.modeInjectionIds ||
        lorebookIds != current.lorebookIds ||
        config != current.config ||
        workspaceCwd != current.workspaceCwd ||
        folderId != current.folderId
    ) {
        return null
    }

    if (messageNodes.size > current.messageNodes.size) {
        return null
    }

    var changedIndex = -1
    val maxSize = maxOf(messageNodes.size, current.messageNodes.size)
    for (index in 0 until maxSize) {
        val previousNode = messageNodes.getOrNull(index)
        val currentNode = current.messageNodes.getOrNull(index)
        if (previousNode == currentNode) continue

        if (changedIndex != -1) {
            return null
        }
        changedIndex = index
    }

    if (changedIndex == -1) {
        return null
    }

    val changedNode = current.messageNodes.getOrNull(changedIndex) ?: return null
    return RawNodeDiff(nodeIndex = changedIndex, node = changedNode)
}

internal fun ConversationDto.singleNodeDiffOrNull(current: ConversationDto): NodeDiff? {
    if (id != current.id || assistantId != current.assistantId || createAt != current.createAt) {
        return null
    }

    if (
        title != current.title ||
        chatSuggestions != current.chatSuggestions ||
        isPinned != current.isPinned ||
        customSystemPrompt != current.customSystemPrompt ||
        modeInjectionIds != current.modeInjectionIds ||
        lorebookIds != current.lorebookIds ||
        config != current.config ||
        workspaceCwd != current.workspaceCwd ||
        folderId != current.folderId
    ) {
        return null
    }

    if (messages.size > current.messages.size) {
        return null
    }

    var changedIndex = -1
    val maxSize = maxOf(messages.size, current.messages.size)
    for (index in 0 until maxSize) {
        val previousNode = messages.getOrNull(index)
        val currentNode = current.messages.getOrNull(index)
        if (previousNode == currentNode) continue

        if (changedIndex != -1) {
            return null
        }
        changedIndex = index
    }

    if (changedIndex == -1) {
        return null
    }

    val changedNode = current.messages.getOrNull(changedIndex) ?: return null
    return NodeDiff(nodeIndex = changedIndex, node = changedNode)
}
