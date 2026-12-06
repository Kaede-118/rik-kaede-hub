package me.rerere.rikkahub.data.ai.tools.device

import android.content.Context
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart

/**
 * 应用内闹钟/计时器工具。
 *
 * 不再启动系统时钟 Activity（MIUI 后台/锁屏会 Abort），改由
 * [InAppAlarmScheduler] 用 AlarmManager 精确调度 + 前台服务响铃。
 */
internal fun buildSetAlarmTool(context: Context): Tool = Tool(
    name = "set_alarm",
    description = "Set an in-app alarm on the user's device. It wakes the device and rings " +
        "even when the screen is locked or the app is in the background.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("hour", buildJsonObject {
                    put("type", "integer")
                    put("description", "Hour in 24-hour format (0-23).")
                })
                put("minute", buildJsonObject {
                    put("type", "integer")
                    put("description", "Minute (0-59).")
                })
                put("label", buildJsonObject {
                    put("type", "string")
                    put("description", "A label/name for the alarm (optional)")
                })
            },
            required = listOf("hour", "minute")
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val hour = params["hour"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val minute = params["minute"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val label = params["label"]?.jsonPrimitive?.contentOrNull ?: ""
        if (hour == null || minute == null) {
            return@Tool listOf(UIMessagePart.Text(deviceError("Missing required parameters: hour and minute").toString()))
        }
        if (hour !in 0..23 || minute !in 0..59) {
            return@Tool listOf(UIMessagePart.Text(deviceError("Invalid time: hour must be 0-23, minute must be 0-59").toString()))
        }

        when (val result = InAppAlarmScheduler.scheduleAlarm(context, hour, minute, label)) {
            is InAppAlarmScheduler.Result.Success -> {
                val time = String.format("%02d:%02d", hour, minute)
                listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", true)
                        put("mode", "in_app")
                        put("alarm_time", time)
                        put("trigger_at", InAppAlarmScheduler.isoTime(result.triggerAtMillis))
                        put("label", label)
                        put("message", "Alarm set for $time" + if (label.isNotBlank()) " ($label)" else "")
                    }.toString()
                ))
            }
            InAppAlarmScheduler.Result.ExactAlarmDenied -> listOf(UIMessagePart.Text(
                deviceError(
                    "Exact alarm permission is required to schedule alarms. " +
                        "Open system settings and allow \"Alarms & reminders\" for RikkaHub, then retry.",
                    "needs_permission" to "SCHEDULE_EXACT_ALARM",
                ).toString()
            ))
            InAppAlarmScheduler.Result.NotificationDenied -> listOf(UIMessagePart.Text(
                deviceError(
                    "Notification permission is required so the alarm can ring and show a stop button.",
                    "needs_permission" to "POST_NOTIFICATIONS",
                ).toString()
            ))
            is InAppAlarmScheduler.Result.Failed -> listOf(UIMessagePart.Text(
                deviceError(result.message).toString()
            ))
        }
    }
)

/** 应用内倒计时，到点后由前台服务循环响铃 */
internal fun buildSetTimerTool(context: Context): Tool = Tool(
    name = "set_timer",
    description = "Set an in-app countdown timer on the user's device. Useful for reminders like " +
        "'remind me in 10 minutes'. It wakes the device and rings even when locked.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("seconds", buildJsonObject {
                    put("type", "integer")
                    put("description", "Timer duration in seconds. For example, 300 for 5 minutes. Must be positive.")
                })
                put("label", buildJsonObject {
                    put("type", "string")
                    put("description", "A label/name for the timer (optional)")
                })
            },
            required = listOf("seconds")
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val seconds = params["seconds"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val label = params["label"]?.jsonPrimitive?.contentOrNull ?: ""
        if (seconds == null) {
            return@Tool listOf(UIMessagePart.Text(deviceError("Missing required parameter: seconds").toString()))
        }
        if (seconds <= 0) {
            return@Tool listOf(UIMessagePart.Text(deviceError("Timer duration must be positive (seconds > 0)").toString()))
        }

        when (val result = InAppAlarmScheduler.scheduleTimer(context, seconds, label)) {
            is InAppAlarmScheduler.Result.Success -> {
                val minutes = seconds / 60
                val remaining = seconds % 60
                val display = if (minutes > 0) {
                    if (remaining > 0) "${minutes}m ${remaining}s" else "${minutes}m"
                } else {
                    "${seconds}s"
                }
                listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", true)
                        put("mode", "in_app")
                        put("duration", display)
                        put("trigger_at", InAppAlarmScheduler.isoTime(result.triggerAtMillis))
                        put("label", label)
                        put("message", "Timer set for $display" + if (label.isNotBlank()) " ($label)" else "")
                    }.toString()
                ))
            }
            InAppAlarmScheduler.Result.ExactAlarmDenied -> listOf(UIMessagePart.Text(
                deviceError(
                    "Exact alarm permission is required to schedule timers. " +
                        "Open system settings and allow \"Alarms & reminders\" for RikkaHub, then retry.",
                    "needs_permission" to "SCHEDULE_EXACT_ALARM",
                ).toString()
            ))
            InAppAlarmScheduler.Result.NotificationDenied -> listOf(UIMessagePart.Text(
                deviceError(
                    "Notification permission is required so the timer can ring and show a stop button.",
                    "needs_permission" to "POST_NOTIFICATIONS",
                ).toString()
            ))
            is InAppAlarmScheduler.Result.Failed -> listOf(UIMessagePart.Text(
                deviceError(result.message).toString()
            ))
        }
    }
)
