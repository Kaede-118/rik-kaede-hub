package me.rerere.rikkahub.data.ai.tools.device

import me.rerere.rikkahub.utils.NotificationIcon

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import me.rerere.rikkahub.R

/**
 * 应用内闹钟响铃前台服务。
 *
 * 精确闹钟到点后启动，循环播放系统闹钟铃声直到用户点「停止」，最多响 10 分钟。
 * 用前台服务而不是 Activity：锁屏/后台都允许，MIUI 也不会拦。
 */
class AlarmRingingService : Service() {

    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val stopHandler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stopSelf() }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val label = intent?.getStringExtra(InAppAlarmScheduler.EXTRA_LABEL).orEmpty()
        val triggerAt = intent?.getLongExtra(InAppAlarmScheduler.EXTRA_TRIGGER_AT, 0L) ?: 0L
        AlarmRingingState.ringing.value = RingingAlarm(
            label = label,
            triggerAtMillis = if (triggerAt > 0) triggerAt else System.currentTimeMillis(),
        )
        // App 在前台时由 Compose 弹停止框；不在前台时走全屏通知，
        // 锁屏上也能直接显示 AlarmRingingActivity（Android 14+ 需全屏通知特殊访问）
        val appVisible = ProcessLifecycleOwner.get().lifecycle
            .currentState.isAtLeast(Lifecycle.State.STARTED)
        // 锁屏时即使进程状态还停留在 STARTED，也必须走全屏通知，
        // 否则界面会被 keyguard 挡住，解锁后才冒出来。
        val keyguardLocked = (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)
            ?.isKeyguardLocked == true
        startForegroundCompat(buildNotification(label, fullScreen = keyguardLocked || !appVisible))
        acquireWakeLock()
        startRinging()

        // 屏幕已解锁的「后台」场景：系统不会因 fullScreenIntent 直接抢前台，
        // 只会弹 heads-up；这里显式拉起闹钟 Activity（和主动消息的 [JUMP] 同理）。
        if (!appVisible && !keyguardLocked) {
            startAlarmActivity()
        }

        // 防止用户没点停止时一直响
        stopHandler.removeCallbacks(stopRunnable)
        stopHandler.postDelayed(stopRunnable, MAX_RING_DURATION_MS)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopHandler.removeCallbacksAndMessages(null)
        runCatching {
            player?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        }
        player = null
        ringtone?.stop()
        ringtone = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        AlarmRingingState.ringing.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(label: String, fullScreen: Boolean): Notification {
        val stopIntent = Intent(this, AlarmRingingService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(NotificationIcon.current())
            .setContentTitle("闹钟")
            .setContentText(label.ifBlank { "时间到了" })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .addAction(0, "停止", stopPendingIntent)

        if (fullScreen) {
            val alarmIntent = Intent(this, AlarmRingingActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            val fullScreenPendingIntent = PendingIntent.getActivity(
                this,
                1,
                alarmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            // 锁屏/后台时直接盖一层闹钟界面；权限被拒时系统会降级成 heads-up 通知
            builder.setFullScreenIntent(fullScreenPendingIntent, true)
        }
        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "应用内闹钟",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "AI 设置的应用内闹钟响铃"
            // 铃声由 MediaPlayer 播放，通知本身不出声，避免双重响铃
            setSound(null, null)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private fun startAlarmActivity() {
        runCatching {
            startActivity(
                Intent(this, AlarmRingingActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                }
            )
        }.onFailure {
            // 后台启动被 ROM 拦截时，通知栏的「停止」仍然可用
            Log.e(TAG, "Failed to launch alarm activity from background", it)
        }
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "rikkahub:in_app_alarm",
        ).apply {
            acquire(MAX_RING_DURATION_MS)
        }
    }

    private fun startRinging() {
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val started = runCatching {
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(this@AlarmRingingService, uri)
                isLooping = true
                prepare()
                start()
            }
        }.isSuccess

        if (started) return

        // MediaPlayer 失败时退回 Ringtone（部分 ROM 对 alarm 流有限制）
        runCatching {
            ringtone = RingtoneManager.getRingtone(applicationContext, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    isLooping = true
                }
                audioAttributes = attributes
                play()
            }
        }.onFailure {
            Log.e(TAG, "Failed to play alarm sound", it)
        }
    }

    companion object {
        const val ACTION_START = "me.rerere.rikkahub.action.IN_APP_ALARM_START"
        const val ACTION_STOP = "me.rerere.rikkahub.action.IN_APP_ALARM_STOP"
        private const val TAG = "AlarmRingingService"
        private const val CHANNEL_ID = "in_app_alarm"
        private const val NOTIFICATION_ID = 0x41A1
        private const val MAX_RING_DURATION_MS = 10 * 60 * 1000L
    }
}
