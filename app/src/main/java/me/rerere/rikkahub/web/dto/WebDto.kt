package me.rerere.rikkahub.web.dto

import kotlinx.serialization.Serializable
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.ModelSnapshot
import me.rerere.ai.ui.ReplyRef
import me.rerere.ai.ui.UIMessageAnnotation
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.model.MessageNode

// ========== Request DTOs ==========

@Serializable
data class SendMessageRequest(
    val parts: List<UIMessagePart>,
    // 新会话首条消息归入的文件夹；已存在的会话忽略
    val folderId: String? = null,
    /** 这条消息引用了哪条历史消息；WebUI 右键「引用」时带上 */
    val replyTo: ReplyRef? = null,
)

@Serializable
data class RegenerateRequest(
    val messageId: String
)

@Serializable
data class ToolApprovalRequest(
    val toolCallId: String,
    val approved: Boolean,
    val reason: String = "",
    val answer: String? = null,
)

@Serializable
data class EditMessageRequest(
    val parts: List<UIMessagePart>
)

@Serializable
data class ForkConversationRequest(
    val messageId: String
)

@Serializable
data class SelectMessageNodeRequest(
    val selectIndex: Int
)

@Serializable
data class MoveConversationRequest(
    val assistantId: String
)

@Serializable
data class UpdateConversationTitleRequest(
    val title: String
)

@Serializable
data class UpdateConversationInjectionsRequest(
    val modeInjectionIds: List<String>,
    val lorebookIds: List<String>,
)

// 只更新传了值的字段；会话开始前这些修改落在助手上
@Serializable
data class UpdateConversationConfigRequest(
    val chatModelId: String? = null,
    val reasoningLevel: ReasoningLevel? = null,
    val mcpServerIds: List<String>? = null,
    val enableWebSearch: Boolean? = null,
    val builtInSearch: Boolean? = null,
)

@Serializable
data class CreateFolderRequest(
    val name: String
)

@Serializable
data class RenameFolderRequest(
    val name: String
)

@Serializable
data class MoveConversationToFolderRequest(
    // null 表示移出文件夹（未归类）
    val folderId: String? = null
)

@Serializable
data class UpdateAssistantRequest(
    val assistantId: String
)

@Serializable
data class UpdateAssistantModelRequest(
    val assistantId: String,
    val modelId: String,
)

@Serializable
data class UpdateAssistantReasoningLevelRequest(
    val assistantId: String,
    val reasoningLevel: ReasoningLevel,
)

@Serializable
data class UpdateAssistantMcpServersRequest(
    val assistantId: String,
    val mcpServerIds: List<String>,
)

@Serializable
data class UpdateAssistantInjectionsRequest(
    val assistantId: String,
    val modeInjectionIds: List<String>,
    val lorebookIds: List<String>,
    val quickMessageIds: List<String> = emptyList(),
)

@Serializable
data class UpdateSearchEnabledRequest(
    val assistantId: String,
    val enabled: Boolean,
)

@Serializable
data class UpdateSearchServiceRequest(
    val index: Int,
)

@Serializable
data class UpdateBuiltInToolRequest(
    val modelId: String,
    val tool: String,
    val enabled: Boolean,
)

@Serializable
data class UpdateFavoriteModelsRequest(
    val modelIds: List<String>,
)

@Serializable
data class WebAuthTokenRequest(
    val password: String,
)

// ========== Response DTOs ==========

@Serializable
data class ConversationListDto(
    val id: String,
    val assistantId: String,
    val title: String,
    val isPinned: Boolean,
    val folderId: String? = null,
    val createAt: Long,
    val updateAt: Long,
    val isGenerating: Boolean = false
)

@Serializable
data class FolderDto(
    val id: String,
    val assistantId: String,
    val name: String,
    val sortIndex: Int,
    val createAt: Long,
)

@Serializable
data class PagedResult<T>(
    val items: List<T>,
    val nextOffset: Int? = null,
    val hasMore: Boolean = nextOffset != null
)

@Serializable
data class UploadedFileDto(
    val id: Long,
    val url: String,
    val fileName: String,
    val mime: String,
    val size: Long
)

@Serializable
data class UploadFilesResponseDto(
    val files: List<UploadedFileDto>
)

/** 排队中 / 已插入本轮的输入（Web 端只用来提示，不支持编辑） */
@Serializable
data class QueuedMessageDto(
    val id: String,
    val text: String,
    val hasAttachments: Boolean = false,
)

@Serializable
data class ConversationDto(
    val id: String,
    val assistantId: String,
    val title: String,
    val messages: List<MessageNodeDto>,
    val chatSuggestions: List<String>,
    val isPinned: Boolean,
    val customSystemPrompt: String? = null,
    val modeInjectionIds: List<String> = emptyList(),
    val lorebookIds: List<String> = emptyList(),
    val config: ConversationConfig? = null,
    val workspaceCwd: String? = null,
    val folderId: String? = null,
    val createAt: Long,
    val updateAt: Long,
    val isGenerating: Boolean = false,
    /** 生成中排队、等本轮结束后发送的消息 */
    val queuedMessages: List<QueuedMessageDto> = emptyList(),
    /** 已经插进当前生成回合的消息（模型下一步就能看到） */
    val steeringMessages: List<QueuedMessageDto> = emptyList(),
)

@Serializable
data class MessageNodeDto(
    val id: String,
    val messages: List<MessageDto>,
    val selectIndex: Int
)

@Serializable
data class MessageDto(
    val id: String,
    val role: String,
    val parts: List<UIMessagePart>,
    val annotations: List<UIMessageAnnotation> = emptyList(),
    val createdAt: String,
    val finishedAt: String? = null,
    val modelId: String? = null,
    val modelSnapshot: ModelSnapshot? = null,
    val usage: TokenUsage? = null,
    val generationTimeMs: Long? = null,
    // usage 是多步累计值，lastUsage 是最后一次请求自己的
    val lastUsage: TokenUsage? = null,
    val stepCount: Int? = null,
    // 首步首 token 延迟（毫秒），非流式或旧消息为空
    val ttftMs: Long? = null,
    val translation: String? = null,
    val isContextCheckpoint: Boolean = false,
    /** 各 part 首次出现时间（毫秒），与 parts 等长；Web 端分段显示发送时间用 */
    val partTimestamps: List<Long> = emptyList(),
    /** 这条消息引用了哪条历史消息；WebUI 的引用卡片靠它渲染 */
    val replyTo: ReplyRef? = null,
)

@Serializable
data class ForkConversationResponse(
    val conversationId: String
)

@Serializable
data class MessageSearchResultDto(
    val nodeId: String,
    val messageId: String,
    val conversationId: String,
    val title: String,
    val updateAt: Long,
    val snippet: String,
)

@Serializable
data class WebAuthTokenResponse(
    val token: String,
    val expiresAt: Long,
)

// ========== Error Response ==========

/**
 * 统一错误响应。
 *
 * 正常请求一律返回数据本身，只有出错才回这个结构；
 * 不要把所有请求都回「请查看文档」——调用方会分不清成功失败，重试逻辑会乱。
 *
 * @param error 兼容旧客户端的原始消息（与 [message] 相同）
 * @param code HTTP 状态码
 * @param message 人类可读的说明
 * @param doc_url 对应文档入口，出错时可以直接指过去
 */
@Serializable
data class ErrorResponse(
    val error: String,
    val code: Int,
    val message: String = error,
    val doc_url: String = "/api",
)

// ========== SSE Event DTOs ==========

@Serializable
data class ConversationUpdateEvent(
    val type: String = "update",
    val conversation: ConversationDto
)

@Serializable
data class ConversationSnapshotEvent(
    val type: String = "snapshot",
    val seq: Long,
    val conversation: ConversationDto,
    val serverTime: Long = System.currentTimeMillis()
)

@Serializable
data class ConversationNodeUpdateEvent(
    val type: String = "node_update",
    val seq: Long,
    val conversationId: String,
    val nodeId: String,
    val nodeIndex: Int,
    val node: MessageNodeDto,
    val updateAt: Long,
    val isGenerating: Boolean,
    val serverTime: Long = System.currentTimeMillis()
)

@Serializable
data class GenerationDoneEvent(
    val type: String = "done",
    val conversationId: String
)

@Serializable
data class ErrorEvent(
    val type: String = "error",
    val message: String
)

@Serializable
data class ConversationListInvalidateEvent(
    val type: String = "invalidate",
    val assistantId: String,
    val timestamp: Long
)

@Serializable
data class FolderListEvent(
    val assistantId: String,
    val folders: List<FolderDto>,
)

// ========== Conversion Extensions ==========

fun Conversation.toListDto(isGenerating: Boolean = false) = ConversationListDto(
    id = id.toString(),
    assistantId = assistantId.toString(),
    title = title,
    isPinned = isPinned,
    folderId = folderId?.toString(),
    createAt = createAt.toEpochMilli(),
    updateAt = updateAt.toEpochMilli(),
    isGenerating = isGenerating
)

fun me.rerere.rikkahub.data.model.Folder.toDto() = FolderDto(
    id = id.toString(),
    assistantId = assistantId.toString(),
    name = name,
    sortIndex = sortIndex,
    createAt = createAt.toEpochMilli(),
)

fun Conversation.toDto(
    isGenerating: Boolean = false,
    queuedMessages: List<QueuedMessageDto> = emptyList(),
    steeringMessages: List<QueuedMessageDto> = emptyList(),
) = ConversationDto(
    id = id.toString(),
    assistantId = assistantId.toString(),
    title = title,
    // 记忆注入块是给模型看的 system 消息，WebUI 不显示、也不必传（首份约 23KB）
    messages = messageNodes.filterNot { it.currentMessage.isMemoryNote }.map { it.toDto() },
    chatSuggestions = chatSuggestions,
    isPinned = isPinned,
    customSystemPrompt = customSystemPrompt,
    modeInjectionIds = modeInjectionIds.map { it.toString() },
    lorebookIds = lorebookIds.map { it.toString() },
    config = config,
    workspaceCwd = workspaceCwd,
    folderId = folderId?.toString(),
    createAt = createAt.toEpochMilli(),
    updateAt = updateAt.toEpochMilli(),
    isGenerating = isGenerating,
    queuedMessages = queuedMessages,
    steeringMessages = steeringMessages,
)

fun MessageNode.toDto() = MessageNodeDto(
    id = id.toString(),
    messages = messages.map { it.toDto() },
    selectIndex = selectIndex
)

fun UIMessage.toDto() = MessageDto(
    id = id.toString(),
    role = role.name,
    parts = parts,
    annotations = annotations,
    createdAt = createdAt.toString(),
    finishedAt = finishedAt?.toString(),
    modelId = modelId?.toString(),
    modelSnapshot = modelSnapshot,
    usage = usage,
    generationTimeMs = generationTimeMs,
    lastUsage = lastUsage,
    stepCount = stepCount,
    ttftMs = ttftMs,
    translation = translation,
    isContextCheckpoint = isContextCheckpoint,
    partTimestamps = partTimestamps,
    replyTo = replyTo,
)
