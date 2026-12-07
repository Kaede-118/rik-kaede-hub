package me.rerere.rikkahub.web.routes

import io.ktor.http.ContentType
import io.ktor.server.response.header
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException

/**
 * 读取工作区文件给 Web 端预览/下载。
 *
 * 消息里记录的路径是沙箱内的绝对路径（`/workspace/x.md`、`/root/y.txt` 等），
 * 直接拼到 `/api/files/path` 上读的是应用 filesDir，必然 404。
 * 这里交给 [WorkspaceRepository.exportRootfsFile]：它会把 /workspace 挂载点、
 * bind mount 和 Rootfs 内部路径统一解析成宿主机上的真实文件再输出。
 */
fun Route.workspaceRoutes(workspaceRepository: WorkspaceRepository) {
    route("/workspaces") {
        // GET /api/workspaces/{id}/file?path=/workspace/a.md&download=1
        get("/{id}/file") {
            val workspaceId = call.pathParameters["id"]
                ?: throw BadRequestException("Missing workspace id")
            val rawPath = call.request.queryParameters["path"]
                ?: throw BadRequestException("Missing file path")
            val path = rawPath.trim()
            if (path.isEmpty() || path.contains("..")) {
                throw BadRequestException("Invalid file path")
            }

            workspaceRepository.getById(workspaceId)
                ?: throw NotFoundException("Workspace not found")

            val download = call.request.queryParameters["download"] == "1"
            val fileName = path.substringAfterLast('/').ifBlank { "file" }
            val contentType = contentTypeFor(fileName)

            call.response.header("Content-Type", withUtf8Charset(contentType))
            if (download) {
                val safeName = fileName.replace("\"", "").replace("\r", "").replace("\n", "")
                call.response.header("Content-Disposition", "attachment; filename=\"$safeName\"")
            }

            try {
                call.respondOutputStream {
                    workspaceRepository.exportRootfsFile(workspaceId, path, this)
                }
            } catch (e: Exception) {
                throw NotFoundException("File not found or unreadable: $path")
            }
        }
    }
}

/** 按扩展名给出浏览器能直接预览的类型，未知扩展名走二进制下载 */
private fun contentTypeFor(fileName: String): String {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return when (extension) {
        "html", "htm" -> ContentType.Text.Html.toString()
        "css" -> ContentType.Text.CSS.toString()
        "js", "mjs" -> ContentType.Application.JavaScript.toString()
        "json" -> ContentType.Application.Json.toString()
        "md", "markdown" -> "text/markdown"
        "txt", "log", "diff", "patch" -> ContentType.Text.Plain.toString()
        "xml" -> ContentType.Text.Xml.toString()
        "csv" -> ContentType.Text.CSV.toString()
        "yml", "yaml" -> "text/yaml"
        "png" -> ContentType.Image.PNG.toString()
        "jpg", "jpeg" -> ContentType.Image.JPEG.toString()
        "gif" -> ContentType.Image.GIF.toString()
        "webp" -> "image/webp"
        "svg" -> ContentType.Image.SVG.toString()
        "pdf" -> ContentType.Application.Pdf.toString()
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> ContentType.Audio.MPEG.toString()
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        else -> ContentType.Application.OctetStream.toString()
    }
}

/** 文本类响应补 charset=utf-8，避免中文在浏览器里按本地编码解码成乱码 */
private fun withUtf8Charset(mime: String): String {
    val base = mime.substringBefore(';').trim().lowercase()
    val isText = base.startsWith("text/") ||
        base == "application/json" ||
        base == "application/xml" ||
        base == "application/javascript" ||
        base == "image/svg+xml"
    if (!isText || mime.contains("charset", ignoreCase = true)) return mime
    return "$base; charset=utf-8"
}
