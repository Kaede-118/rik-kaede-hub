package me.rerere.rikkahub.data.service

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.utils.JsonInstant

/** AI 通过工具安排的一次性主动消息 */
@Serializable
data class ScheduledProactiveMessage(
    val id: String,
    val triggerAt: Long,
    val reminder: String,
    val quote: String,
    val conversationId: String,
)

/** 一次性主动消息的本地存储（量很小，用 SharedPreferences 存 JSON 数组即可） */
object ScheduledProactiveStore {
    private const val PREFS = "scheduled_proactive_messages"
    private const val KEY_ITEMS = "items"

    fun all(context: Context): List<ScheduledProactiveMessage> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            JsonInstant.decodeFromString<List<ScheduledProactiveMessage>>(raw)
        }.getOrDefault(emptyList())
    }

    fun add(context: Context, item: ScheduledProactiveMessage) {
        val items = all(context).filterNot { it.id == item.id } + item
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, JsonInstant.encodeToString(items))
            .apply()
    }

    fun remove(context: Context, id: String) {
        val items = all(context).filterNot { it.id == id }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, JsonInstant.encodeToString(items))
            .apply()
    }
}
