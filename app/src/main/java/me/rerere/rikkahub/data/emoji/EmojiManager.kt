package me.rerere.rikkahub.data.emoji

import android.content.Context
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.EmojiEntry

/**
 * 表情包的存储管理。
 *
 * 职责：把图片写进私有目录 filesDir/emoji/、维护 [EmojiEntry] 元数据，
 * 并提供按名字查找 / 删除的能力。元数据挂在 Settings 上（不建表），
 * 所以新增表情不会引起 Room 迁移。
 *
 * @param context       用于定位私有目录
 * @param settingsStore 读写 Settings 里的 emojis 列表
 */
class EmojiManager(
    private val context: Context,
    private val settingsStore: SettingsStore,
) {
    companion object {
        /** 表情图片所在子目录名 */
        const val DIR_NAME = "emoji"

        /** 单张表情体积上限：表情包都是小图，8MB 已经很宽松 */
        private const val MAX_BYTES = 8 * 1024 * 1024

        /** 名字规则：1~32 个字符，不能含方括号与文件系统保留字符 */
        private val NAME_PATTERN = Regex("^[^\\[\\]/\\\\:*?\"<>|\\n]{1,32}\$")

        /** 允许的图片扩展名 */
        private val ALLOWED_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp")
    }

    /** 表情图片目录，不存在时自动创建 */
    fun dir(): File = File(context.filesDir, DIR_NAME).apply { mkdirs() }

    /** 某个条目对应的图片文件 */
    fun fileOf(entry: EmojiEntry): File = File(dir(), entry.fileName)

    /** 全部表情，按添加时间升序 */
    suspend fun all(): List<EmojiEntry> =
        settingsStore.settingsFlow.first().emojis.sortedBy { it.addedAt }

    /** 按名字查找（大小写不敏感，忽略首尾空格） */
    suspend fun find(name: String): EmojiEntry? {
        val key = name.trim()
        return all().firstOrNull { it.name.equals(key, ignoreCase = true) }
    }

    /**
     * 从字节添加表情。
     *
     * @param rawName  显示名，调用方需保证非空
     * @param bytes    图片内容
     * @param mimeType 图片 MIME，为空时按字节头推断
     * @return 成功时返回新条目，失败时带可读原因
     */
    suspend fun addFromBytes(
        rawName: String,
        bytes: ByteArray,
        mimeType: String? = null,
    ): Result<EmojiEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val name = rawName.trim()
            require(NAME_PATTERN.matches(name)) { "表情名字不合法：" + rawName }
            require(bytes.isNotEmpty()) { "图片内容为空" }
            require(bytes.size <= MAX_BYTES) {
                "图片太大：" + (bytes.size / 1024 / 1024) + "MB（上限 8MB）"
            }
            require(all().none { it.name.equals(name, ignoreCase = true) }) { "已有同名表情：" + name }

            val ext = detectExtension(bytes, mimeType)
            require(ext in ALLOWED_EXTENSIONS) { "不支持的图片格式：" + ext }
            // 用解码器复核一次：字节头像图不代表真能渲染（截断的 png 也过魔数）
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "图片无法解码" }

            val fileName = name + "-" + System.currentTimeMillis() + "." + ext
            val target = File(dir(), fileName)
            target.writeBytes(bytes)
            val entry = EmojiEntry(
                name = name,
                fileName = fileName,
                mimeType = mimeType ?: ("image/" + ext),
                addedAt = System.currentTimeMillis(),
            )
            settingsStore.update { it.copy(emojis = it.emojis + entry) }
            entry
        }
    }

    /**
     * 从网络地址添加表情。
     *
     * @param rawName 显示名；为空时取 URL 最后一段的文件名
     * @param url     http/https 图片地址
     */
    suspend fun addFromUrl(rawName: String?, url: String): Result<EmojiEntry> {
        val trimmed = url.trim()
        val fallbackName = trimmed.substringAfterLast('/').substringBefore('?').substringBeforeLast('.')
        val name = rawName?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
        return runCatching {
            val bytes = download(trimmed)
            addFromBytes(name, bytes, null).getOrThrow()
        }
    }

    /**
     * 从本地文件添加表情。
     *
     * @param rawName 显示名；为空时取文件的文件名
     * @param path    本地绝对路径（不接受目录）
     */
    suspend fun addFromFile(rawName: String?, path: String): Result<EmojiEntry> {
        val file = File(path.removePrefix("file://"))
        val name = rawName?.trim()?.takeIf { it.isNotEmpty() }
            ?: file.nameWithoutExtension
        return runCatching {
            require(file.isFile) { "文件不存在：" + path }
            require(file.length() <= MAX_BYTES) { "图片太大（上限 8MB）" }
            addFromBytes(name, file.readBytes(), null).getOrThrow()
        }
    }

    /**
     * 改表情的占位符名字。
     *
     * 只改元数据里的 name，文件名保持不变——这样即使改名也不会丢图片。
     * 注意：历史消息里的旧占位符不会再匹配到这张图。
     *
     * @return 成功时返回改名后的条目
     */
    suspend fun rename(oldName: String, newName: String): Result<EmojiEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val key = oldName.trim()
            val target = newName.trim()
            require(NAME_PATTERN.matches(target)) { "表情名字不合法：" + target }
            val entry = all().firstOrNull { it.name.equals(key, ignoreCase = true) }
                ?: error("未找到表情：" + key)
            require(all().none { it.name.equals(target, ignoreCase = true) }) { "已有同名表情：" + target }
            require(!entry.name.equals(target, ignoreCase = true)) { "新名字与旧名字相同" }
            val renamed = entry.copy(name = target)
            settingsStore.update { settings ->
                settings.copy(
                    emojis = settings.emojis.map {
                        if (it.fileName == entry.fileName) renamed else it
                    }
                )
            }
            renamed
        }
    }

    /**
     * 删除一个表情：先摘元数据，再删图片文件。
     *
     * @return 找到并删除返回 true
     */
    suspend fun delete(name: String): Boolean = withContext(Dispatchers.IO) {
        val key = name.trim()
        val target = all().firstOrNull { it.name.equals(key, ignoreCase = true) }
            ?: return@withContext false
        settingsStore.update { settings ->
            settings.copy(emojis = settings.emojis.filterNot { it.fileName == target.fileName })
        }
        runCatching { fileOf(target).delete() }
        true
    }

    /** 下载一张网络图片（限制体积与超时） */
    private fun download(url: String): ByteArray {
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "只支持 http/https 图片地址：" + url
        }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "RikkaHub/emoji")
        }
        try {
            require(conn.responseCode in 200..299) { "下载失败：HTTP " + conn.responseCode }
            require(conn.contentLengthLong <= MAX_BYTES) { "图片太大（上限 8MB）" }
            return conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    require(total <= MAX_BYTES) { "图片太大（上限 8MB）" }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    /** 按字节头 / MIME 猜扩展名，猜不出时按 png 处理 */
    private fun detectExtension(bytes: ByteArray, mimeType: String?): String {
        val subtype = mimeType?.substringAfter('/', "")?.lowercase().orEmpty()
        when (subtype) {
            "png" -> return "png"
            "jpeg", "jpg" -> return "jpg"
            "gif" -> return "gif"
            "webp" -> return "webp"
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) return "png"
        if (bytes.size >= 2 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        ) return "jpg"
        if (bytes.size >= 3 &&
            bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte()
        ) return "gif"
        if (bytes.size >= 12 &&
            bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
            bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
        ) return "webp"
        return "png"
    }
}
