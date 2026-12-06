package me.rerere.rikkahub.data.ai.tools.device

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 锁屏/全屏闹钟界面：由通知的 fullScreenIntent 拉起。
 *
 * 界面本体与 App 前台浮层共用 [AlarmRingingScreen]，支持点按钮或上滑停止。
 * showWhenLocked + turnScreenOn 让它无需解锁即可显示并点亮屏幕。
 */
class AlarmRingingActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val ringing by AlarmRingingState.ringing.collectAsStateWithLifecycle()
                val alarm = ringing

                BackHandler { /* 闹钟必须点停止或上滑，返回键不生效 */ }

                if (alarm == null) {
                    // 已经停止（例如从通知栏停止），界面直接关掉
                    LaunchedEffect(Unit) { finish() }
                } else {
                    AlarmRingingScreen(
                        alarm = alarm,
                        onStop = {
                            startService(
                                Intent(this@AlarmRingingActivity, AlarmRingingService::class.java)
                                    .setAction(AlarmRingingService.ACTION_STOP)
                            )
                            finish()
                        },
                    )
                }
            }
        }
    }
}
