package me.rerere.rikkahub.data.service

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import me.rerere.ai.provider.ProviderManager
import me.rerere.rikkahub.data.datastore.SettingsStore
import org.koin.core.context.GlobalContext

/**
 * 续会话前缀缓存。
 *
 * 用最后一次真实请求的原样快照 + 末尾一条严格 user 消息再发一次，
 * 前缀与真实窗口请求逐 token 一致；回复和用量都不写聊天记录/数据库，
 * 只把 cached/prompt token 记回快照用于判断命中率。
 */
class CacheKeepaliveWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val koin = GlobalContext.get()
        val settings = koin.get<SettingsStore>().settingsFlow.first()
        if (!settings.proactiveMessageSetting.keepCacheAlive) {
            // 开关关闭只停止调度：快照与最近记录保留，重新开启后能直接手动测试
            CacheKeepaliveScheduler.cancel(applicationContext)
            return Result.success()
        }

        val snapshot = CacheKeepaliveStore.load(applicationContext) ?: return Result.success()
        val now = System.currentTimeMillis()
        if (!snapshot.canKeepAlive || now - snapshot.recordedAt >= CacheKeepaliveScheduler.MAX_AGE_MS) {
            // 超过 24 小时上限：只丢弃可续的前缀，保留历史记录供回看
            CacheKeepaliveStore.expire(applicationContext)
            CacheKeepaliveScheduler.cancel(applicationContext)
            return Result.success()
        }

        val result = CacheKeepaliveRunner.send(snapshot, koin.get<ProviderManager>())
        val intervalMinutes = settings.proactiveMessageSetting.keepCacheAliveIntervalMinutes
            .coerceIn(1, 60 * 24)
        val previousAt = snapshot.lastAttemptAt ?: snapshot.recordedAt
        val updated = CacheKeepaliveStore.withHistory(
            snapshot.copy(
                lastAttemptAt = now,
                lastCachedTokens = result.cachedTokens,
                lastPromptTokens = result.promptTokens,
                lastCompletionTokens = result.completionTokens,
                lastSuccess = result.success,
            ),
            CacheKeepaliveRecord(
                at = now,
                cachedTokens = result.cachedTokens,
                promptTokens = result.promptTokens,
                completionTokens = result.completionTokens,
                success = result.success,
                intervalMs = (now - previousAt).coerceAtLeast(0L),
            ),
        )
        CacheKeepaliveStore.updateResult(applicationContext, updated)

        val hitRate = if ((result.promptTokens ?: 0) > 0) {
            (result.cachedTokens ?: 0) * 100.0 / result.promptTokens!!
        } else {
            null
        }
        Log.d(
            "CacheKeepalive",
            "keepalive success=" + result.success +
                " cached=" + result.cachedTokens + "/" + result.promptTokens +
                " hitRate=" + (hitRate?.let { String.format(java.util.Locale.ROOT, "%.1f%%", it) } ?: "-"),
        )

        val next = now + intervalMinutes * 60_000L
        if (next < snapshot.recordedAt + CacheKeepaliveScheduler.MAX_AGE_MS) {
            CacheKeepaliveScheduler.scheduleAt(applicationContext, next)
        } else {
            CacheKeepaliveScheduler.cancel(applicationContext)
        }
        return Result.success()
    }
}
