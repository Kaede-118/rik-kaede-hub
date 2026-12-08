package me.rerere.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 后台任务：手机端长时间运行的 shell 命令或 AI 子任务。
 *
 * 与消息里的工具调用分开持久化——工具只负责派活拿到 id，任务本体在本进程里继续跑；
 * 任务落库后即使 App 重启也能按 id 查历史，未完成的任务在重启时会被标记为中断。
 */
@Entity(tableName = "background_task")
data class BackgroundTaskEntity(
    @PrimaryKey
    @ColumnInfo("id")
    val id: String,
    /** SHELL（shell 命令）或 AGENT（AI 子任务） */
    @ColumnInfo("type")
    val type: String,
    @ColumnInfo("title")
    val title: String = "",
    /** shell 命令或 agent 提示词 */
    @ColumnInfo("payload")
    val payload: String = "",
    @ColumnInfo("conversation_id")
    val conversationId: String? = null,
    @ColumnInfo("assistant_id")
    val assistantId: String? = null,
    /** RUNNING / DONE / FAILED / CANCELLED */
    @ColumnInfo("status")
    val status: String = "RUNNING",
    @ColumnInfo("created_at")
    val createdAt: Long = 0,
    @ColumnInfo("started_at")
    val startedAt: Long? = null,
    @ColumnInfo("finished_at")
    val finishedAt: Long? = null,
    @ColumnInfo("exit_code")
    val exitCode: Int? = null,
    /** 最终结果：成功时的输出，失败时的错误说明 */
    @ColumnInfo("result")
    val result: String? = null,
    /** 累积日志，查询时按 offset 取增量 */
    @ColumnInfo("log")
    val log: String = "",
    /** 结果是否已经注入过会话（避免重复注入） */
    @ColumnInfo("injected")
    val injected: Boolean = false,
)
