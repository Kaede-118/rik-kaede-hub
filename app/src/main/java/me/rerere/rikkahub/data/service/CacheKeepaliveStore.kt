package me.rerere.rikkahub.data.service

import android.content.Context
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.utils.JsonInstant
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * 最近一次真实窗口请求的完整快照。
 *
 * 续缓存必须逐 token 复用这份请求，只允许在末尾追加一条 user 消息，
 * 否则前缀缓存整段失效。存磁盘是因为续缓存由后台 Worker 执行，进程可能已重启。
 */
/** 一次续缓存请求的记录，最多保留 60 条 */
@Serializable
data class CacheKeepaliveRecord(
    val at: Long,
    val cachedTokens: Int? = null,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val success: Boolean,
    /** 距离上一次续缓存请求的实际间隔（毫秒） */
    val intervalMs: Long,
    /** 手动测试触发的记录 */
    val manual: Boolean = false,
)

@Serializable
data class CacheKeepaliveSnapshot(
    val conversationId: String,
    val providerSetting: ProviderSetting,
    val params: TextGenerationParams,
    val messages: List<UIMessage>,
    /** 最后一次真实请求的时间；24 小时从这里开始算 */
    val recordedAt: Long,
    val lastAttemptAt: Long? = null,
    val lastCachedTokens: Int? = null,
    val lastPromptTokens: Int? = null,
    val lastCompletionTokens: Int? = null,
    val lastSuccess: Boolean? = null,
    /** 手动测试的最近一次结果，不参与 90 分钟定时与 24 小时计时 */
    val lastTestAt: Long? = null,
    val lastTestCachedTokens: Int? = null,
    val lastTestPromptTokens: Int? = null,
    val lastTestCompletionTokens: Int? = null,
    val lastTestSuccess: Boolean? = null,
    /** 最近 60 次续缓存记录（旧到新） */
    val history: List<CacheKeepaliveRecord> = emptyList(),
)

object CacheKeepaliveStore {
    private const val FILE = "cache_keepalive.json"

    @Volatile
    private var cached: CacheKeepaliveSnapshot? = null

    fun record(
        context: Context,
        conversationId: String,
        providerSetting: ProviderSetting,
        params: TextGenerationParams,
        messages: List<UIMessage>,
    ) {
        // 新真实请求重置“最近一次请求”状态，但保留最近 60 次续缓存历史
        val previous = cached ?: load(context)
        val snapshot = CacheKeepaliveSnapshot(
            conversationId = conversationId,
            providerSetting = providerSetting,
            params = params,
            messages = messages,
            recordedAt = System.currentTimeMillis(),
            history = previous?.history.orEmpty(),
        )
        cached = snapshot
        write(context, snapshot)
    }

    fun load(context: Context): CacheKeepaliveSnapshot? {
        cached?.let { return it }
        val file = java.io.File(context.filesDir, FILE)
        if (!file.exists()) return null
        return runCatching {
            JsonInstant.decodeFromString<CacheKeepaliveSnapshot>(file.readText())
        }.getOrNull()?.also { cached = it }
    }

    fun updateResult(context: Context, snapshot: CacheKeepaliveSnapshot): CacheKeepaliveSnapshot {
        cached = snapshot
        write(context, snapshot)
        return snapshot
    }

    /** 手动测试结果：只写测试字段，不碰定时续缓存的状态 */
    fun updateTestResult(context: Context, snapshot: CacheKeepaliveSnapshot): CacheKeepaliveSnapshot =
        updateResult(context, snapshot)

    /** 追加一条历史，只保留最近 60 条 */
    fun withHistory(
        snapshot: CacheKeepaliveSnapshot,
        record: CacheKeepaliveRecord,
    ): CacheKeepaliveSnapshot = snapshot.copy(
        history = (snapshot.history + record).takeLast(60),
    )

    fun clear(context: Context) {
        cached = null
        runCatching { java.io.File(context.filesDir, FILE).delete() }
        CacheKeepaliveScheduler.cancel(context)
    }

    private fun write(context: Context, snapshot: CacheKeepaliveSnapshot) {
        runCatching {
            java.io.File(context.filesDir, FILE).writeText(JsonInstant.encodeToString(snapshot))
        }
    }
}
