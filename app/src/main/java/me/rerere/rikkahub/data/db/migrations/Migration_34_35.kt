package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseSchemaReconciler

/**
 * 版本 34 -> 35：memory_file 增加 pinned。
 *
 * 标记「每次对话都全文注入」的记忆文件。改动前 profile.md / preferences.md 由代码硬编码注入，
 * 迁移后这两行的 pinned 置为 1，行为保持不变；其余文件默认关闭，由用户在记忆页或模型自己开启。
 */
object Migration_34_35 : Migration(34, 35) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.addColumnIfNotExists("memory_file", "pinned", "INTEGER NOT NULL DEFAULT 0")
        // 保持改动前的行为：这两个文件原本就固定注入
        db.execSQL(
            "UPDATE `memory_file` SET `pinned` = 1 WHERE `path` IN ('/profile.md', '/preferences.md')"
        )
        // 后台任务表：手机端 shell / AI 长任务的持久化状态
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `background_task` (
                `id` TEXT NOT NULL,
                `type` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `payload` TEXT NOT NULL,
                `conversation_id` TEXT,
                `assistant_id` TEXT,
                `status` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `started_at` INTEGER,
                `finished_at` INTEGER,
                `exit_code` INTEGER,
                `result` TEXT,
                `log` TEXT NOT NULL,
                `injected` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        // 链尾同样收拢上游脏库的结构
        DatabaseSchemaReconciler.reconcile(db)
    }
}
