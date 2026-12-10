package me.rerere.rikkahub.data.transfer

import android.content.Context
import android.media.MediaScannerConnection
import java.io.File

/**
 * 把中转站落盘的文件登记进系统媒体库。
 *
 * 直接用 `FileOutputStream` 往 `Download/` 写文件时，MediaStore 并不知道它的存在：
 * 相册、文件管理器的「图片/视频」分类都只认「通过 MediaStore 插入」或「被扫描过」的文件。
 * 所以每次落盘（收到文件、把选中的图片抄进下载目录）之后都要主动扫描一次。
 *
 * 同一个方法也用于删除：对已经不存在的路径调用扫描，MediaScanner 会把残留的媒体库条目清掉，
 * 相册里也就不会留下打不开的缩略图。
 */
object MediaIndex {
    /**
     * 让系统媒体库重新认识这些路径（存在则入库，不存在则清理残留条目）。
     *
     * @param files 落盘或刚删除的文件；不存在也不会报错，扫描本身是异步的
     */
    fun rescan(context: Context, vararg files: File) {
        val paths = files
            .filter { it.path.isNotBlank() }
            .map { it.absolutePath }
            .distinct()
        if (paths.isEmpty()) return
        // 扫描是系统服务的事，失败不该影响传输本身（比如某些精简 ROM 关了媒体扫描）
        runCatching {
            MediaScannerConnection.scanFile(
                context.applicationContext,
                paths.toTypedArray(),
                null,
                null,
            )
        }
    }
}
