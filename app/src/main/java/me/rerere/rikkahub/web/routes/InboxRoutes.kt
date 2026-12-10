package me.rerere.rikkahub.web.routes

import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.inbox.InboxStore
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import java.io.File
import kotlin.uuid.Uuid

/** 单个中转站文件 */
@Serializable
data class InboxItemDto(
    val name: String,
    /** 相对路径，如 `inbox/20261210/shot.png` */
    val relative: String,
    val size: Long,
    val modifiedAt: Long,
)

/** 注入请求：把中转站里的某个文件注入到指定会话（只写路径） */
@Serializable
data class InboxInjectRequest(
    val session: String? = null,
    val relative: String = "",
)

/**
 * 文件中转站接口。
 *
 * - `GET /api/inbox/list`：列出文件
 * - `POST /api/inbox/upload`：multipart 上传（field 名 file，可多个）
 * - `DELETE /api/inbox?path=`：删除中转站内文件（只允许 inbox 下）
 * - `POST /api/inbox/inject`：把文件路径注入会话（expect=none，不触发回复）
 */
fun Route.inboxRoutes(
    chatService: ChatService,
    conversationRepo: ConversationRepository,
) {
    route("/inbox") {
        get("/list") {
            val items = InboxStore.list().map { file ->
                InboxItemDto(
                    name = file.name,
                    relative = InboxStore.relativePath(file),
                    size = file.length(),
                    modifiedAt = file.lastModified(),
                )
            }
            call.respond(mapOf("items" to items))
        }

        post("/upload") {
            val multipart = call.receiveMultipart()
            val saved = mutableListOf<InboxItemDto>()
            while (true) {
                val part = multipart.readPart() ?: break
                try {
                    if (part is PartData.FileItem) {
                        val name = part.originalFileName?.takeIf { it.isNotBlank() } ?: "upload.bin"
                        val bytes = part.provider().readRemaining().readByteArray()
                        if (bytes.isNotEmpty()) {
                            InboxStore.saveBytes(bytes, name)?.let { file ->
                                saved.add(
                                    InboxItemDto(
                                        name = file.name,
                                        relative = InboxStore.relativePath(file),
                                        size = file.length(),
                                        modifiedAt = file.lastModified(),
                                    ),
                                )
                            }
                        }
                    }
                } finally {
                    part.dispose()
                }
            }
            if (saved.isEmpty()) throw BadRequestException("no file uploaded")
            call.respond(HttpStatusCode.Created, mapOf("items" to saved))
        }

        delete {
            val relative = call.request.queryParameters["path"]
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: throw BadRequestException("path is required")
            // 只接受 inbox 下的相对路径，避免被拿来删任意文件
            if (!relative.startsWith("Rikkahub/inbox/") && !relative.startsWith("inbox/")) {
                throw BadRequestException("path must be under Rikkahub/inbox")
            }
            val file = File("/storage/emulated/0/" + relative.removePrefix("/"))
            if (!file.isFile) throw NotFoundException("file not found")
            if (!InboxStore.delete(file)) throw BadRequestException("delete failed")
            call.respond(mapOf("ok" to true))
        }

        post("/inject") {
            val request = call.receive<InboxInjectRequest>()
            val relative = request.relative.trim()
            if (relative.isEmpty()) throw BadRequestException("relative is required")
            val file = File("/storage/emulated/0/" + relative.removePrefix("/"))
            if (!file.isFile) throw NotFoundException("file not found")
            val conversationId = resolveInboxSession(conversationRepo, request.session)
            chatService.injectLanMessage(
                conversationId = conversationId,
                from = "inbox",
                text = InboxStore.describe(file),
                expect = "none",
            )
            call.respond(HttpStatusCode.Accepted, mapOf("ok" to true, "session" to conversationId.toString()))
        }
    }
}

/** 解析目标会话：显式 id 优先，否则取最近更新的那一个 */
private suspend fun resolveInboxSession(repo: ConversationRepository, session: String?): Uuid {
    val raw = session?.trim()
    if (!raw.isNullOrEmpty() && raw != "latest") {
        return runCatching { Uuid.parse(raw) }
            .getOrElse { throw BadRequestException("invalid session id") }
    }
    return repo.getLatestConversationId() ?: throw NotFoundException("no conversation available")
}