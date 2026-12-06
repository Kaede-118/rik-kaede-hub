package me.rerere.rikkahub.data.ai.tools.device

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** 闹钟时间的显示格式，供全屏界面和通知复用 */
fun formatAlarmTime(triggerAtMillis: Long): String =
    DateTimeFormatter.ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(triggerAtMillis))

/**
 * 全屏闹钟界面：前台浮层和锁屏 Activity 共用。
 *
 * 支持两种停止方式：点「停止」按钮，或像系统闹钟一样向上滑动。
 * 上滑超过阈值触发 [onStop]，松手未过阈值会回弹。
 */
@Composable
fun AlarmRingingScreen(
    alarm: RingingAlarm,
    onStop: () -> Unit,
) {
    val density = LocalDensity.current
    val thresholdPx = with(density) { 96.dp.toPx() }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val animatedOffset by animateFloatAsState(
        targetValue = dragOffset,
        label = "alarmSwipeOffset",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF120016))
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (dragOffset <= -thresholdPx) {
                            onStop()
                        } else {
                            dragOffset = 0f
                        }
                    },
                    onDragCancel = { dragOffset = 0f },
                ) { change, dragAmount ->
                    change.consume()
                    // 只允许向上拖，限制最大位移避免拖出屏幕太远
                    dragOffset = (dragOffset + dragAmount).coerceIn(-320f, 0f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .offset { IntOffset(0, animatedOffset.roundToInt()) }
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "闹钟",
                color = Color(0xFFE9B8FF),
                fontSize = 22.sp,
            )
            Text(
                text = formatAlarmTime(alarm.triggerAtMillis),
                color = Color.White,
                fontSize = 64.sp,
                fontWeight = FontWeight.Bold,
            )
            if (alarm.label.isNotBlank()) {
                Text(
                    text = alarm.label,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 20.sp,
                )
            }
            Button(onClick = onStop) {
                Text("停止")
            }
            Text(
                text = "上滑停止",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 14.sp,
            )
        }
    }
}
