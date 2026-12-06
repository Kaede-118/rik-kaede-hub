package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseSchemaReconciler

/**
 * 版本 33 -> 34：usage_record 增加 ttft_ms。
 *
 * 只记录流式请求的首 token 耗时（毫秒），非流式或未测到时为空；
 * 每条请求（含重试）各一行，可用来算平均首字延迟。
 */
object Migration_33_34 : Migration(33, 34) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `usage_record` ADD COLUMN `ttft_ms` INTEGER")
        // 链尾同样收拢上游脏库的结构
        DatabaseSchemaReconciler.reconcile(db)
    }
}
