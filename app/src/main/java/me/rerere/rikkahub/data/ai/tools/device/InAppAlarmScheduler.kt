package me.rerere.rikkahub.data.ai.tools.device

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 应用内闹钟调度：用 [AlarmManager.setAlarmClock] 精确唤醒，再用前台服务响铃。
 *
 * 为什么不走系统时钟的 SET_ALARM：MIUI 会拦截后台/锁屏状态下启动时钟 Activity
 * （Abort background activity starts / KeyguardLocked），补任何 extra 都没用。
 * 应用内闹钟不启动界面，只发广播 + 前台服务，正好绕开这层限制。
 */
object InAppAlarmScheduler {

    const val ACTION_RING = "me.rerere.rikkahub.action.IN_APP_ALARM"
    const val EXTRA_LABEL = "label"
    const val EXTRA_TRIGGER_AT = "trigger_at"

    sealed interface Result {
        data class Success(val triggerAtMillis: Long) : Result
        data object ExactAlarmDenied : Result
        data object NotificationDenied : Result
        data class Failed(val message: String) : Result
    }

    /** 设置下一个 hour:minute 的闹钟；时间已过则排到明天 */
    fun scheduleAlarm(context: Context, hour: Int, minute: Int, label: String): Result {
        val now = LocalDateTime.now()
        var target = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!target.isAfter(now)) target = target.plusDays(1)
        return schedule(context, target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), label)
    }

    /** 设置倒计时；秒数由调用方保证为正 */
    fun scheduleTimer(context: Context, seconds: Int, label: String): Result =
        schedule(context, System.currentTimeMillis() + seconds * 1000L, label)

    /** 是否已授予精确闹钟权限（Android 12+） */
    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    /** 是否有通知权限（没有的话响铃时连停止按钮都看不到） */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun schedule(context: Context, triggerAtMillis: Long, label: String): Result {
        if (!canScheduleExactAlarms(context)) return Result.ExactAlarmDenied
        if (!hasNotificationPermission(context)) return Result.NotificationDenied

        return try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, InAppAlarmReceiver::class.java).apply {
                action = ACTION_RING
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_TRIGGER_AT, triggerAtMillis)
            }
            // requestCode 必须唯一：extras 不参与 PendingIntent 的相等判断，
            // 同一 action 复用同一个 requestCode 会覆盖上一条闹钟。
            val requestCode = (triggerAtMillis % Int.MAX_VALUE).toInt() xor label.hashCode()
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            // setAlarmClock 走系统闹钟通道：锁屏/Doze 也能准时唤醒，并显示闹钟图标
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAtMillis, null),
                pendingIntent,
            )
            Result.Success(triggerAtMillis)
        } catch (e: SecurityException) {
            Result.ExactAlarmDenied
        } catch (e: Exception) {
            Result.Failed(e.message ?: "Failed to schedule alarm")
        }
    }

    /** 给工具结果用的 ISO 时间 */
    fun isoTime(triggerAtMillis: Long): String =
        Instant.ofEpochMilli(triggerAtMillis).toString()
}
