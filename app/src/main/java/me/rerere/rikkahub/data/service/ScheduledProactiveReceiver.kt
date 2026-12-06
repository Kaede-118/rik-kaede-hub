package me.rerere.rikkahub.data.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

/** 一次性主动消息到点：转交 WorkManager 执行生成，避免在广播里做长任务 */
class ScheduledProactiveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val data = Data.Builder().putString(EXTRA_ID, id).build()
        val request = OneTimeWorkRequestBuilder<ScheduledProactiveWorker>()
            .setInputData(data)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "scheduled_proactive_$id",
            ExistingWorkPolicy.REPLACE,
            request,
        )
        Log.d("ScheduledProactive", "Dispatched scheduled proactive $id")
    }

    companion object {
        const val ACTION_TRIGGER = "me.rerere.rikkahub.action.SCHEDULED_PROACTIVE"
        const val EXTRA_ID = "id"
    }
}
