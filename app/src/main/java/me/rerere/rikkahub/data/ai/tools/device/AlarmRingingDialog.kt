package me.rerere.rikkahub.data.ai.tools.device

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * App 在前台时的闹钟全屏浮层，和锁屏 Activity 共用 [AlarmRingingScreen]。
 * 覆盖整个界面而不是小弹窗，方便点停止或上滑。
 */
@Composable
fun AlarmRingingOverlay() {
    val ringing by AlarmRingingState.ringing.collectAsStateWithLifecycle()
    val alarm = ringing ?: return
    val context = LocalContext.current

    BackHandler { /* 闹钟必须点停止或上滑，返回键不生效 */ }

    AlarmRingingScreen(
        alarm = alarm,
        onStop = {
            context.startService(
                Intent(context, AlarmRingingService::class.java)
                    .setAction(AlarmRingingService.ACTION_STOP)
            )
        },
    )
}
