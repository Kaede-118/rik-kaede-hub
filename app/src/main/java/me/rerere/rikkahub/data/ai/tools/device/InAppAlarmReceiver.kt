package me.rerere.rikkahub.data.ai.tools.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * 应用内闹钟到点广播：交给 [AlarmRingingService] 前台服务响铃。
 * 精确闹钟触发的后台启动前台服务在 Android 12+ 属于豁免场景。
 */
class InAppAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != InAppAlarmScheduler.ACTION_RING) return
        val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_START
            putExtra(InAppAlarmScheduler.EXTRA_LABEL, intent.getStringExtra(InAppAlarmScheduler.EXTRA_LABEL))
            putExtra(InAppAlarmScheduler.EXTRA_TRIGGER_AT, intent.getLongExtra(InAppAlarmScheduler.EXTRA_TRIGGER_AT, 0L))
        }
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (e: Exception) {
            // 极少数 ROM 仍可能拒绝后台启动前台服务；至少留下日志便于排查
            Log.e("InAppAlarmReceiver", "Failed to start alarm service", e)
        }
    }
}
