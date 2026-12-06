package me.rerere.rikkahub.data.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Constraints
import androidx.work.NetworkType

/**
 * 续缓存的 90 分钟调度。
 *
 * 每次真实请求都会重置到「现在 + 90 分钟」；到点由 Worker 发一次全前缀请求，
 * 再排下一次，直到距离最后一次真实请求满 24 小时。
 */
object CacheKeepaliveScheduler {
    const val DEFAULT_INTERVAL_MINUTES = 90
    const val MAX_AGE_MS = 24L * 60 * 60 * 1000
    private const val ACTION = "me.rerere.rikkahub.action.CACHE_KEEPALIVE"
    private const val EXTRA_AT = "trigger_at"
    private const val REQUEST_CODE = 0xCAFE

    fun scheduleNext(context: Context, intervalMinutes: Int = DEFAULT_INTERVAL_MINUTES) {
        val minutes = intervalMinutes.coerceIn(1, 60 * 24)
        scheduleAt(context, System.currentTimeMillis() + minutes * 60_000L)
    }

    fun scheduleAt(context: Context, triggerAt: Long) {
        val intent = Intent(context, CacheKeepaliveReceiver::class.java).apply {
            action = ACTION
            putExtra(EXTRA_AT, triggerAt)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }
    }

    fun cancel(context: Context) {
        val intent = Intent(context, CacheKeepaliveReceiver::class.java).apply { action = ACTION }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pendingIntent != null) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pendingIntent)
        }
        WorkManager.getInstance(context).cancelUniqueWork("cache_keepalive")
    }

    fun enqueueWorker(context: Context) {
        val request = OneTimeWorkRequestBuilder<CacheKeepaliveWorker>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "cache_keepalive",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}

/** 到点广播：转交 WorkManager 执行网络请求 */
class CacheKeepaliveReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "me.rerere.rikkahub.action.CACHE_KEEPALIVE") return
        CacheKeepaliveScheduler.enqueueWorker(context)
    }
}
