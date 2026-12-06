package me.rerere.rikkahub.data.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlin.uuid.Uuid

/** 执行 AI 安排的一次性主动消息：生成、写回、通知，然后删除一次性任务 */
class ScheduledProactiveWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(ScheduledProactiveReceiver.EXTRA_ID) ?: return Result.success()
        val item = ScheduledProactiveStore.all(applicationContext).firstOrNull { it.id == id }
            ?: return Result.success()
        return runCatching {
            val runner = ProactiveMessageRunner(applicationContext)
            runner.runScheduled(
                conversationId = Uuid.parse(item.conversationId),
                reminder = item.reminder,
                quote = item.quote,
            )
            ScheduledProactiveStore.remove(applicationContext, id)
            Result.success()
        }.getOrElse { Result.failure() }
    }
}
