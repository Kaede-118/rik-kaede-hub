package me.rerere.rikkahub.data.inbox

import android.content.Context
import android.net.Uri
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 文件中转站：接收系统分享进来的文件，落到公共目录，供 dsh 按路径读取。
 *
 * 目录约定：`/storage/emulated/0/Rikkahub/inbox/YYYYMMDD/`，重名自动加序号。
 * 注入会话时只写一行「📎 名字（大小）· 相对路径」，文件内容不进上下文。
 */
object InboxStore {
    /** 中转站根目录（公共存储，dsh 与电脑都能直接读） */
    private const val ROOT = "/storage/emulated/0/Rikkahub/inbox"

    /** 保存一个分享进来的 URI，返回落盘后的文件；失败返回 null */
    fun save(context: Context, uri: Uri, suggestedName: String?): File? {
        val day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
        val dir = File(ROOT, day).apply { mkdirs() }
        if (!dir.isDirectory) return null
        val target = File(dir, uniqueName(dir, suggestedName ?: "shared.bin"))
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            target
        }.getOrNull()
    }

    /** 同名文件已存在时按 name-1.ext、name-2.ext 递增 */
    private fun uniqueName(dir: File, raw: String): String {
        val safe = raw.replace(Regex("[\\/:*?\"<>|]"), "_").ifBlank { "shared.bin" }
        if (!File(dir, safe).exists()) return safe
        val base = safe.substringBeforeLast('.', safe)
        val ext = safe.substringAfterLast('.', "")
        var index = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$base-$index" else "$base-$index.$ext"
            if (!File(dir, candidate).exists()) return candidate
            index += 1
        }
    }

    /** 保存内存字节（电脑端 multipart 上传用），返回落盘文件 */
    fun saveBytes(bytes: ByteArray, name: String): File? {
        val day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
        val dir = File(ROOT, day).apply { mkdirs() }
        if (!dir.isDirectory) return null
        val target = File(dir, uniqueName(dir, name))
        return runCatching {
            target.outputStream().use { it.write(bytes) }
            target
        }.getOrNull()
    }

    /** 列出中转站文件，按修改时间倒序（最多 [limit] 个） */
    fun list(limit: Int = 200): List<File> {
        val root = File(ROOT)
        if (!root.isDirectory) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile }
            .sortedByDescending { it.lastModified() }
            .take(limit)
            .toList()
    }

    /** 相对路径（`inbox/20261210/shot.png`），注入与展示都用它 */
    fun relativePath(file: File): String =
        file.absolutePath.removePrefix("/storage/emulated/0/")

    /** 删除中转站内的文件；路径不在 inbox 下时拒绝，避免误删 */
    fun delete(file: File): Boolean {
        val root = runCatching { File(ROOT).canonicalFile }.getOrNull() ?: return false
        val target = runCatching { file.canonicalFile }.getOrNull() ?: return false
        if (!target.path.startsWith(root.path + File.separator)) return false
        return target.delete()
    }

    /** 注入会话用的那行说明：名字、大小、相对路径 */
    fun describe(file: File): String {
        val sizeKb = (file.length() / 1024).coerceAtLeast(1)
        return "📎 ${file.name}（$sizeKb KB）· ${relativePath(file)}"
    }
}