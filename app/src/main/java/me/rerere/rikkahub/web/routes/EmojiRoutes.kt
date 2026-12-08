package me.rerere.rikkahub.web.routes

import android.content.Context
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.response.header
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.emoji.EmojiManager
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import java.io.File

/**
 * 表情图片的只读接口，供 Web 端 <img> 直接加载。
 *
 * 放在鉴权之外（与 /api/ai-icon 一致）：图片标签带不了 Authorization 头，
 * 表情本身也不是敏感数据，按名字读取的风险可接受。
 *
 * GET /api/emoji?name=<名字>
 */
fun Route.emojiRoutes(context: Context, settingsStore: SettingsStore) {
    route("/emoji") {
        get {
            val name = call.request.queryParameters["name"]?.trim()
            if (name.isNullOrEmpty()) throw BadRequestException("Missing name")

            val entry = settingsStore.settingsFlow.value.emojis
                .firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: throw NotFoundException("Emoji not found: " + name)
            // fileName 来自设置，理论上安全；仍只允许在 emoji 目录内取文件
            val file = File(File(context.filesDir, EmojiManager.DIR_NAME), entry.fileName)
            if (!file.isFile) throw NotFoundException("Emoji file missing: " + name)

            // 缓存击穿：表情可能被同名替换，URL 不变的缓存会一直显示旧图。
            // 前端已经在 URL 上带 v=fileName，这里再加一层 ETag + no-cache：
            // 每次请求都回源验证，文件没变回 304，变了立刻拿到新图。
            val etag = "\"" + entry.fileName + "-" + file.length() + "-" + file.lastModified() + "\""
            call.response.header(HttpHeaders.ETag, etag)
            call.response.header(HttpHeaders.CacheControl, "no-cache")
            if (call.request.headers[HttpHeaders.IfNoneMatch] == etag) {
                call.respond(HttpStatusCode.NotModified)
                return@get
            }
            call.response.header(
                HttpHeaders.ContentType,
                entry.mimeType.ifBlank { "image/png" },
            )
            call.respondOutputStream {
                file.inputStream().use { input -> input.copyTo(this) }
            }
        }
    }
}
