package me.rerere.rikkahub.data.ai.tools

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.service.ScheduledProactiveMessage
import me.rerere.rikkahub.data.service.ScheduledProactiveReceiver
import me.rerere.rikkahub.data.service.ScheduledProactiveStore
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.uuid.Uuid

/**
 * AI 自己安排一次性主动消息：指定绝对触发时间、提醒内容和用户原话摘录。
 *
 * 到点后由 [me.rerere.rikkahub.data.service.ScheduledProactiveWorker] 复用主动消息
 * 的生成/写回流程，按提醒内容生成一条自然的消息，而不是直接把提醒文本发出去。
 */
fun createScheduledProactiveTool(
    context: Context,
    conversationId: Uuid,
    assistantId: Uuid,
): Tool = Tool(
    name = "schedule_proactive_message",
    description = "Schedule a one-time proactive message for a specific absolute time. " +
        "Use this when the user asks you to remind/check in later. Provide trigger_at as " +
        "ISO 8601 with timezone (e.g. 2026-12-07T15:30:00+08:00), a reminder describing what " +
        "to do, and optionally the user's original words as quote.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("trigger_at", buildJsonObject {
                    put("type", "string")
                    put("description", "Absolute trigger time in ISO 8601 with offset, e.g. 2026-12-07T15:30:00+08:00")
                })
                put("reminder", buildJsonObject {
                    put("type", "string")
                    put("description", "What to remind or care about at that time")
                })
                put("quote", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional quote of the user's original words, for tone/context")
                })
            },
            required = listOf("trigger_at", "reminder")
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val triggerText = params["trigger_at"]?.jsonPrimitive?.contentOrNull
        val reminder = params["reminder"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val quote = params["quote"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        if (triggerText.isNullOrBlank()) {
            return@Tool listOf(UIMessagePart.Text(errorJson("trigger_at is required")))
        }
        if (reminder.isBlank()) {
            return@Tool listOf(UIMessagePart.Text(errorJson("reminder is required")))
        }

        val triggerAt = parseIsoTime(triggerText)
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("Invalid trigger_at, expected ISO 8601 with timezone")))
        if (triggerAt <= System.currentTimeMillis() + 5_000) {
            return@Tool listOf(UIMessagePart.Text(errorJson("trigger_at must be in the future")))
        }

        val id = Uuid.random().toString()
        val item = ScheduledProactiveMessage(
            id = id,
            triggerAt = triggerAt,
            reminder = reminder,
            quote = quote,
            conversationId = conversationId.toString(),
        )
        ScheduledProactiveStore.add(context, item)

        val intent = Intent(context, ScheduledProactiveReceiver::class.java).apply {
            action = ScheduledProactiveReceiver.ACTION_TRIGGER
            putExtra(ScheduledProactiveReceiver.EXTRA_ID, id)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
        if (exactAllowed) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        } else {
            // 没有精确闹钟权限时仍然排，只是可能晚几分钟；权限向导会引导开启
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }

        listOf(UIMessagePart.Text(
            buildJsonObject {
                put("success", true)
                put("id", id)
                put("trigger_at", Instant.ofEpochMilli(triggerAt).toString())
                put("exact", exactAllowed)
                put("message", "Scheduled proactive message for " + Instant.ofEpochMilli(triggerAt))
            }.toString()
        ))
    }
)

private fun parseIsoTime(text: String): Long? {
    val value = text.trim()
    return runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }
        .recoverCatching { Instant.parse(value).toEpochMilli() }
        .getOrNull()
}

private fun errorJson(message: String): String = buildJsonObject {
    put("success", false)
    put("error", message)
}.toString()
