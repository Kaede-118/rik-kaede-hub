package me.rerere.rikkahub.data.transfer

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.utils.JsonInstant
import java.io.File
import kotlin.uuid.Uuid

/** 传输方向：手机发给电脑，或电脑发来手机 */
enum class TransferDirection { SENT, RECEIVED }

/** 传输内容类型：文件，或纯文本（文本同样按发送方分左右显示） */
enum class TransferKind { FILE, TEXT }

/** 单条传输的状态 */
enum class TransferStatus {
    /** 正在传（进度见 [TransferRecord.progress]） */
    SENDING,
    /** 传输完成，文件已落盘 */
    SUCCESS,
    /** 失败，可重传 */
    FAILED,
}

/**
 * 一条传输记录。
 *
 * 中转站页面按它渲染「什么时候、从哪边、传了什么、成功没有」，
 * 也拿它做重传：失败记录里保留了源文件路径 / 目标端点。
 */
@Serializable
data class TransferRecord(
    val id: String = Uuid.random().toString(),
    val direction: TransferDirection,
    /** 文件还是纯文本 */
    val kind: TransferKind = TransferKind.FILE,
    /** 文件名（不含目录）；文本消息里用它显示摘要 */
    val fileName: String,
    /** [TransferKind.TEXT] 时的正文 */
    val text: String? = null,
    /** 落盘后的绝对路径；[TransferStatus.SUCCESS] 时才有意义 */
    val savedPath: String? = null,
    /** 重传要用的来源：手机发出去时是本地文件路径，收到时为空 */
    val sourcePath: String? = null,
    val sizeBytes: Long = 0L,
    /** 对端标识：电脑的 IP:port，或「电脑」 */
    val peerLabel: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val status: TransferStatus = TransferStatus.SENDING,
    /** 0..1，只在 SENDING 时有意义 */
    val progress: Float = 0f,
    val error: String? = null,
)

/**
 * 传输记录的持久化与状态分发。
 *
 * 存成一个 JSON 文件（记录量小、读写不频繁），不新开 Room 表：
 * 加表要动 schema 与迁移，为这点数据不值得。
 */
object TransferStore {
    private const val RECORD_FILE = "transfer-records.json"
    private const val MAX_RECORDS = 300

    private val mutableRecords = MutableStateFlow<List<TransferRecord>>(emptyList())
    val records: StateFlow<List<TransferRecord>> = mutableRecords.asStateFlow()

    private var loaded = false

    /** 首次读取磁盘记录；重复调用只读一次 */
    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.filesDir, RECORD_FILE)
        if (!file.exists()) return
        val text = runCatching { file.readText() }.getOrNull() ?: return
        val parsed = runCatching {
            JsonInstant.decodeFromString<List<TransferRecord>>(text)
        }.getOrNull() ?: return
        mutableRecords.value = parsed.sortedByDescending { it.createdAtMs }
    }

    /** 新增一条记录（插到最前，界面按时间倒序） */
    @Synchronized
    fun add(context: Context, record: TransferRecord) {
        ensureLoaded(context)
        mutableRecords.value = (listOf(record) + mutableRecords.value).take(MAX_RECORDS)
        persist(context)
    }

    /** 按 id 更新字段；不存在时忽略 */
    @Synchronized
    fun update(context: Context, id: String, transform: (TransferRecord) -> TransferRecord) {
        ensureLoaded(context)
        val next = mutableRecords.value.map { if (it.id == id) transform(it) else it }
        mutableRecords.value = next
        persist(context)
    }

    /** 删除一条记录（只删记录，不动落盘文件） */
    @Synchronized
    fun remove(context: Context, id: String) {
        ensureLoaded(context)
        mutableRecords.value = mutableRecords.value.filterNot { it.id == id }
        persist(context)
    }

    /** 清空全部记录（只清记录，不动落盘文件） */
    @Synchronized
    fun clear(context: Context) {
        ensureLoaded(context)
        mutableRecords.value = emptyList()
        persist(context)
    }

    private fun persist(context: Context) {
        val text = runCatching { JsonInstant.encodeToString(mutableRecords.value) }.getOrNull() ?: return
        runCatching { File(context.filesDir, RECORD_FILE).writeText(text) }
    }
}
