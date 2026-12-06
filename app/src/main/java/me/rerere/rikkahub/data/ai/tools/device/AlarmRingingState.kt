package me.rerere.rikkahub.data.ai.tools.device

import kotlinx.coroutines.flow.MutableStateFlow

/** 当前正在响的闹钟；服务设置，界面弹窗消费 */
data class RingingAlarm(val label: String, val triggerAtMillis: Long)

object AlarmRingingState {
    val ringing = MutableStateFlow<RingingAlarm?>(null)
}
