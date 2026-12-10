package me.rerere.rikkahub.web.routes

import android.content.Context
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.transfer.MediaIndex
import me.rerere.rikkahub.data.transfer.TransferDirection
import me.rerere.rikkahub.data.transfer.TransferKind
import me.rerere.rikkahub.data.transfer.TransferRecord
import me.rerere.rikkahub.data.transfer.TransferStatus
import me.rerere.rikkahub.data.transfer.TransferStorage
import me.rerere.rikkahub.data.transfer.TransferStore
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import java.io.File

/**
 * 两端直传接口（LocalSend 式）。
 *
 * 和聊天附件的 /api/files/ 那套完全隔离：那边存进应用私有目录、返回 fileId，
 * 这边只认公共下载目录里的真实文件，按文件名读写。
 *
 * 方法 | 路径 | 说明
 * POST /api/transfer/upload?name=&dir= | 原始流或 multipart，落盘到下载目录（重名加序号）
 * GET /api/transfer/list?dir= | 列出目录里的文件
 * GET /api/transfer/download?name=&dir= | 下载单个文件
 * DELETE /api/transfer?name=&dir= | 删除单个文件
 * GET /api/transfer/records | 传输记录（时间、方向、文件名、状态）
 * DELETE /api/transfer/records | 清空传输记录
 */
fun Route.transferRoutes(context: Context) {
    route("/transfer") {
        // 接收：原始流（大文件友好）或 multipart（浏览器表单方便）
        post("/upload") {
            val subDir = call.request.queryParameters["dir"]
            val queryName = call.request.queryParameters["name"]
            val peer = call.request.headers["X-Peer-Name"]?.trim()?.takeIf { it.isNotEmpty() } ?: "电脑"

            val saved: File = withContext(Dispatchers.IO) {
                if (call.request.contentType().match(ContentType.MultiPart.FormData)) {
                    var last: File? = null
                    val multipart = call.receiveMultipart()
                    while (true) {
                        val part = multipart.readPart() ?: break
                        try {
                            if (part is PartData.FileItem) {
                                val name = queryName ?: part.originalFileName
                                last = writeChannelToFile(part.provider(), name ?: "file", subDir)
                            }
                        } finally {
                            part.dispose()
                        }
                    }
                    last
                } else {
                    val name = queryName ?: throw BadRequestException("Missing file name")
                    writeChannelToFile(call.receiveChannel(), name, subDir)
                }
            } ?: throw BadRequestException("No file uploaded")

            // 登记进系统媒体库：不然相册 / 文件管理器的图片分类里看不到刚收到的文件
            MediaIndex.rescan(context, saved)

            TransferStore.add(
                context,
                TransferRecord(
                    direction = TransferDirection.RECEIVED,
                    fileName = saved.name,
                    savedPath = saved.absolutePath,
                    sizeBytes = saved.length(),
                    peerLabel = peer,
                    status = TransferStatus.SUCCESS,
                    progress = 1f,
                ),
            )

            call.respond(
                HttpStatusCode.Created,
                TransferUploadResponseDto(
                    name = saved.name,
                    path = saved.absolutePath,
                    size = saved.length(),
                ),
            )
        }

        // 接收纯文本：电脑发来的文字，落成一条文本记录（不进对话、不烧 token）
        post("/text") {
            val body = call.receive<TransferTextRequest>()
            val text = body.text.trim()
            if (text.isEmpty()) throw BadRequestException("Empty text")
            val record = TransferRecord(
                direction = TransferDirection.RECEIVED,
                kind = TransferKind.TEXT,
                fileName = text.lineSequence().first().take(40),
                text = text,
                sizeBytes = text.toByteArray().size.toLong(),
                peerLabel = body.from?.trim()?.takeIf { it.isNotEmpty() } ?: "电脑",
                status = TransferStatus.SUCCESS,
                progress = 1f,
            )
            TransferStore.add(context, record)
            call.respond(HttpStatusCode.Created, TransferTextResponseDto(id = record.id))
        }

        get("/list") {
            val subDir = call.request.queryParameters["dir"]
            // 不信 mapOf：kotlinx 序列化不接受异构 Map（String 与 Long 混在一起会 500）
            val files = withContext(Dispatchers.IO) {
                TransferStorage.list(subDir).map {
                    TransferFileDto(
                        name = it.name,
                        size = it.length(),
                        modifiedAt = it.lastModified(),
                    )
                }
            }
            call.respond(TransferListResponseDto(items = files))
        }

        get("/download") {
            val name = call.request.queryParameters["name"]
                ?: throw BadRequestException("Missing file name")
            val subDir = call.request.queryParameters["dir"]
            val file = withContext(Dispatchers.IO) { TransferStorage.find(name, subDir) }
                ?: throw NotFoundException("File not found")
            call.respondFile(file)
        }

        delete {
            val name = call.request.queryParameters["name"]
                ?: throw BadRequestException("Missing file name")
            val subDir = call.request.queryParameters["dir"]
            val deleted = withContext(Dispatchers.IO) { TransferStorage.delete(name, subDir) }
            if (!deleted) throw NotFoundException("File not found")
            call.respond(TransferDeleteResponseDto(deleted = name))
        }

        get("/records") {
            TransferStore.ensureLoaded(context)
            call.respond(TransferStore.records.value)
        }

        delete("/records") {
            TransferStore.clear(context)
            call.respond(TransferClearResponseDto(status = "cleared"))
        }
    }
}

@Serializable
data class TransferFileDto(val name: String, val size: Long, val modifiedAt: Long)

@Serializable
data class TransferListResponseDto(val items: List<TransferFileDto>)

@Serializable
data class TransferUploadResponseDto(val name: String, val path: String, val size: Long)

@Serializable
data class TransferTextResponseDto(val id: String)

@Serializable
data class TransferDeleteResponseDto(val deleted: String)

@Serializable
data class TransferClearResponseDto(val status: String)

/** 纯文本上传的请求体 */
@Serializable
private data class TransferTextRequest(
    val text: String = "",
    /** 发送方名字，界面显示「来自 xxx」用 */
    val from: String? = null,
)

/**
 * 把字节流整段写到下载目录，边写边数，不整份读进内存（几十上百 MB 也扛得住）。
 */
private suspend fun writeChannelToFile(
    channel: ByteReadChannel,
    rawName: String,
    subDir: String?,
): File {
    val dir = TransferStorage.resolveDir(subDir).apply { mkdirs() }
    val target = TransferStorage.uniqueFile(dir, rawName)
    val buffer = ByteArray(64 * 1024)
    target.outputStream().use { output ->
        while (true) {
            val read = channel.readAvailable(buffer, 0, buffer.size)
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
        output.flush()
    }
    return target
}
