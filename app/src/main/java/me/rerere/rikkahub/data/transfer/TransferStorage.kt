package me.rerere.rikkahub.data.transfer

import java.io.File
import java.io.InputStream

/**
 * 直传文件的落盘位置与命名规则。
 *
 * 主通路落到公共下载目录（电脑/其他 App 都能直接看到），不再走应用私有目录：
 * - 手机收到 → /storage/emulated/0/Download/
 * - 电脑收到 → C:\Users\<user>\Downloads\（由电脑侧工具负责）
 *
 * 重名**不覆盖**：自动加 (1)、(2) 后缀，和系统「另存为」的直觉一致。
 */
object TransferStorage {
    /** 手机侧接收目录 */
    const val DOWNLOAD_ROOT = "/storage/emulated/0/Download"

    /** 文件名合法化：去掉路径分隔符与非法字符，只保留纯文件名 */
    fun sanitizeName(raw: String?): String {
        val name = (raw ?: "").substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim()
        return if (cleaned.isBlank() || cleaned == "." || cleaned == "..") "file" else cleaned
    }

    /**
     * 解析接收目录。
     *
     * @param subDir 可选子目录（如 \`transfer/20261210\`），会挡掉绝对路径与 \`..\`
     */
    fun resolveDir(subDir: String?): File {
        val root = File(DOWNLOAD_ROOT)
        val safe = (subDir ?: "").trim().trim('/')
        if (safe.isBlank()) return root
        if (safe.contains("..") || safe.startsWith("/") || safe.contains('\\')) return root
        return File(root, safe)
    }

    /**
     * 在目录里挑一个不冲突的文件名：\`a.png\` → \`a(1).png\` → \`a(2).png\`
     */
    fun uniqueFile(dir: File, rawName: String): File {
        val name = sanitizeName(rawName)
        val candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var index = 1
        while (true) {
            val next = if (ext.isEmpty()) "$base($index)" else "$base($index).$ext"
            val file = File(dir, next)
            if (!file.exists()) return file
            index += 1
        }
    }

    /**
     * 把输入流写到下载目录。
     *
     * @param onProgress 已写字节数回调，用于通知栏与气泡进度
     * @return 落盘后的文件
     */
    fun saveStream(
        input: InputStream,
        rawName: String,
        subDir: String? = null,
        onProgress: ((Long) -> Unit)? = null,
    ): File {
        val dir = resolveDir(subDir).apply { mkdirs() }
        val target = uniqueFile(dir, rawName)
        var written = 0L
        target.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                written += read
                onProgress?.invoke(written)
            }
            output.flush()
        }
        return target
    }

    /** 把字节写进下载目录（小文件 / multipart 用） */
    fun saveBytes(bytes: ByteArray, rawName: String, subDir: String? = null): File {
        val dir = resolveDir(subDir).apply { mkdirs() }
        val target = uniqueFile(dir, rawName)
        target.outputStream().use { it.write(bytes) }
        return target
    }

    /** 列出目录里的文件（不递归），按修改时间倒序 */
    fun list(subDir: String? = null): List<File> {
        val dir = resolveDir(subDir)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    /**
     * 按名字找回文件；带目录穿越校验，只允许命中下载目录内的文件。
     */
    fun find(rawName: String, subDir: String? = null): File? {
        val dir = resolveDir(subDir).canonicalFile
        val target = File(dir, sanitizeName(rawName))
        val canonical = runCatching { target.canonicalFile }.getOrNull() ?: return null
        if (!canonical.path.startsWith(dir.path + File.separator)) return null
        return canonical.takeIf { it.isFile }
    }

    /** 删除下载目录里的文件；同样只允许下载目录内 */
    fun delete(rawName: String, subDir: String? = null): Boolean {
        val file = find(rawName, subDir) ?: return false
        return file.delete()
    }
}
