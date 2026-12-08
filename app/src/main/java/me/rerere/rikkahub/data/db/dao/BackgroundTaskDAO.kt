package me.rerere.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.data.db.entity.BackgroundTaskEntity

/** 后台任务的读写；任务本体在内存里跑，状态与日志定期落库 */
@Dao
interface BackgroundTaskDAO {
    @Query("SELECT * FROM background_task WHERE id = :id")
    suspend fun get(id: String): BackgroundTaskEntity?

    @Query("SELECT * FROM background_task ORDER BY created_at DESC LIMIT :limit")
    fun recentFlow(limit: Int): Flow<List<BackgroundTaskEntity>>

    @Query(
        "SELECT * FROM background_task WHERE conversation_id = :conversationId " +
            "ORDER BY created_at DESC LIMIT :limit"
    )
    suspend fun recentOfConversation(conversationId: String, limit: Int): List<BackgroundTaskEntity>

    @Query("SELECT * FROM background_task ORDER BY created_at DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<BackgroundTaskEntity>

    @Query("SELECT * FROM background_task WHERE status = 'RUNNING'")
    suspend fun running(): List<BackgroundTaskEntity>

    /** 已完成但还没注入会话的任务：App 被杀后重启时补注入 */
    @Query("SELECT * FROM background_task WHERE injected = 0 AND status IN ('DONE', 'FAILED') ORDER BY created_at")
    suspend fun pendingInjection(): List<BackgroundTaskEntity>

    @Upsert
    suspend fun upsert(task: BackgroundTaskEntity)

    @Query("UPDATE background_task SET log = :log WHERE id = :id")
    suspend fun updateLog(id: String, log: String)

    @Query(
        "UPDATE background_task SET status = :status, finished_at = :finishedAt, " +
            "exit_code = :exitCode, result = :result, log = :log WHERE id = :id"
    )
    suspend fun finish(
        id: String,
        status: String,
        finishedAt: Long,
        exitCode: Int?,
        result: String?,
        log: String,
    )

    @Query("UPDATE background_task SET injected = 1 WHERE id = :id")
    suspend fun markInjected(id: String)

    @Query("DELETE FROM background_task WHERE id = :id")
    suspend fun delete(id: String)
}
