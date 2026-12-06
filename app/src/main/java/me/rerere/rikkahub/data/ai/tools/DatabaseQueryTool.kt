package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.*
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.db.AppDatabase
import androidx.sqlite.db.SimpleSQLiteQuery

fun createDatabaseQueryTool(database: AppDatabase): Tool = Tool(
    name = "database_query",
    description = "Query the Rikkahub local SQLite database (read-only access).\n\n" +
        "Use this tool to inspect the app's internal data — conversations, messages, and settings.\n\n" +
        "When to use:\n" +
        "- tables: Show all database tables with row counts\n" +
        "- schema: View a table's column definitions\n" +
        "- query: Run a custom SELECT/PRAGMA statement\n" +
        "- search: Search messages and other content for a keyword\n" +
        "- export: Export table data as JSON or CSV\n" +
        "- peek: Show the first rows of a table\n" +
        "- usage: Per-step token usage of assistant messages (message_id, step, prompt/completion/cached tokens)\n\n" +
        "Global per-request usage lives in the usage_record table (ttft_ms stores the first-token " +
        "latency in ms for streaming requests; NULL when unknown); per-message steps are in " +
        "message_node.messages[].stepUsages, which the usage action flattens into rows.\n\n" +
        "When NOT to use:\n" +
        "- Modifying data (SELECT/PRAGMA only — no INSERT/UPDATE/DELETE)\n\n" +
        "Args:\n" +
        "- action: tables | schema | query | search | export | peek | usage\n" +
        "- table: Table name (schema, export, peek)\n" +
        "- sql: SQL SELECT or PRAGMA statement (query)\n" +
        "- keyword: Search keyword (search)\n" +
        "- format: json | csv (export, default: json)\n" +
        "- limit: Max rows (default: 50, max: 200)\n" +
        "- conversation_id: Restrict usage rows to one conversation (usage action)\n" +
        "- message_id: Restrict usage rows to one assistant message (usage action)",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                put("enum", buildJsonArray {
                    add("tables"); add("schema"); add("query"); add("search"); add("export"); add("peek"); add("usage")
                })
                put("description", "Operation: tables=list tables+row counts, schema=view table fields, query=run SQL, search=full text search, export=export table, peek=show first N rows, usage=per-step token usage rows")
                })
                put("table", buildJsonObject {
                    put("type", "string")
                    put("description", "Table name (for schema/export actions)")
                })
                put("sql", buildJsonObject {
                    put("type", "string")
                    put("description", "SQL query (for query action). SELECT only, no INSERT/UPDATE/DELETE.")
                })
                put("keyword", buildJsonObject {
                    put("type", "string")
                    put("description", "Search keyword (for search action)")
                })
                put("format", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("json"); add("csv") })
                    put("description", "Export format (for export action, default: json)")
                })
                put("limit", buildJsonObject {
                    put("type", "integer")
                    put("description", "Max results (default: 50)")
                })
                put("conversation_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Restrict to one conversation (usage action)")
                })
                put("message_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Restrict to one assistant message (usage action)")
                })
            },
            required = listOf("action"),
        )
    },
    execute = { args ->
        val obj = args.jsonObject
        val action = obj["action"]?.jsonPrimitive?.contentOrNull ?: error("action required")
        val limit = (obj["limit"]?.jsonPrimitive?.intOrNull ?: 50).coerceIn(1, 200)
        val db = database.openHelper.writableDatabase

        fun requireTable(name: String): String {
            require(name.matches(Regex("[A-Za-z0-9_]+"))) { "invalid table name: $name" }
            return name
        }

        when (action) {
            "tables" -> {
                val tableNames = mutableListOf<String>()
                try {
                    val cursor = db.query(SimpleSQLiteQuery(
                        "SELECT name FROM sqlite_master WHERE type='table' " +
                        "AND name NOT LIKE 'sqlite_%' " +
                        "AND name NOT LIKE 'room_%' " +
                        "AND name NOT LIKE 'android_%' " +
                        "AND name NOT LIKE '%_fts' " +
                        "AND name NOT LIKE '%_fts_%' " +
                        "AND name NOT LIKE '%_idx' " +
                        "AND name NOT LIKE '%_docsize' " +
                        "AND name NOT LIKE '%_config' " +
                        "AND name NOT LIKE '%_content' " +
                        "AND name NOT LIKE '%_data' " +
                        "ORDER BY name"
                    ))
                    while (cursor.moveToNext()) {
                        tableNames.add(cursor.getString(0))
                    }
                    cursor.close()
                } catch (_: Exception) { }
                val result = buildJsonArray {
                    for (table in tableNames) {
                        try {
                            val cursor = db.query(SimpleSQLiteQuery("SELECT COUNT(*) FROM \"$table\""))
                            cursor.moveToFirst()
                            val count = cursor.getInt(0)
                            cursor.close()
                            add(buildJsonObject {
                                put("table", table)
                                put("rows", count)
                            })
                        } catch (_: Exception) {
                            // Table might not exist
                        }
                    }
                }
                listOf(UIMessagePart.Text("Tables:\n" + result.joinToString("\n") {
                    val t = it.jsonObject
                    "  ${t["table"]?.jsonPrimitive?.contentOrNull ?: "?"}: ${t["rows"]?.jsonPrimitive?.intOrNull ?: 0} rows"
                }))
            }
            "schema" -> {
                val table = requireTable(obj["table"]?.jsonPrimitive?.contentOrNull ?: error("table required"))
                val cursor = try {
                    db.query(SimpleSQLiteQuery("PRAGMA table_info(\"$table\")"))
                } catch (e: Exception) {
                    error("Table '$table' not found or not accessible: ${e.message?.take(100)}")
                }
                val columns = mutableListOf<String>()
                while (cursor.moveToNext()) {
                    val name = cursor.getString(cursor.getColumnIndexOrThrow("name"))
                    val type = cursor.getString(cursor.getColumnIndexOrThrow("type"))
                    val notNull = cursor.getInt(cursor.getColumnIndexOrThrow("notnull")) == 1
                    val pk = cursor.getInt(cursor.getColumnIndexOrThrow("pk")) == 1
                    columns.add("  $name ($type)${if (pk) " PK" else ""}${if (notNull) " NOT NULL" else ""}")
                }
                cursor.close()
                listOf(UIMessagePart.Text("Schema of '$table':\n${columns.joinToString("\n")}"))
            }
            "query" -> {
                val sql = obj["sql"]?.jsonPrimitive?.contentOrNull ?: error("sql required")
                val upperSql = sql.trim().uppercase()
                if (!upperSql.startsWith("SELECT") && !upperSql.startsWith("PRAGMA")) {
                    error("Only SELECT and PRAGMA queries are allowed")
                }
                val cursor = try {
                    db.query(SimpleSQLiteQuery(sql))
                } catch (e: Exception) {
                    error("SQL error: ${e.message?.take(200)}")
                }
                val colNames = cursor.columnNames
                val rows = mutableListOf<JsonObject>()
                var count = 0
                while (cursor.moveToNext() && count < limit) {
                    val row = buildJsonObject {
                        for (col in colNames) {
                            val idx = cursor.getColumnIndexOrThrow(col)
                            when (cursor.getType(idx)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> put(col, JsonNull)
                                android.database.Cursor.FIELD_TYPE_INTEGER -> put(col, JsonPrimitive(cursor.getLong(idx)))
                                android.database.Cursor.FIELD_TYPE_FLOAT -> put(col, JsonPrimitive(cursor.getDouble(idx)))
                                android.database.Cursor.FIELD_TYPE_BLOB -> put(col, JsonPrimitive("[BLOB ${cursor.getBlob(idx).size} bytes]"))
                                else -> put(col, JsonPrimitive(cursor.getString(idx)?.take(500) ?: ""))
                            }
                        }
                    }
                    rows.add(row)
                    count++
                }
                cursor.close()
                val totalMsg = buildString {
                    append("Returned $count rows")
                    if (count == limit) append(" (limit reached)")
                }
                val result = buildJsonObject {
                    put("columns", buildJsonArray { colNames.forEach { add(it) } })
                    put("rows", buildJsonArray { rows.forEach { add(it) } })
                    put("returned", count)
                    put("note", totalMsg)
                }
                listOf(UIMessagePart.Text(result.toString()))
            }
            "search" -> {
                val keyword = obj["keyword"]?.jsonPrimitive?.contentOrNull ?: error("keyword required")
                val searchPattern = "%$keyword%"
                val results = mutableListOf<JsonObject>()

                // FTS5 search on message_fts (much faster than LIKE)
                try {
                    val safeKeyword = keyword.replace("\"", " ").split(" ").filter { it.isNotBlank() }
                        .joinToString(" ") { "\"$it\"" }
                    val ftsCursor = db.query(SimpleSQLiteQuery(
                        "SELECT text FROM message_fts WHERE text MATCH ? LIMIT ${limit.coerceAtMost(20)}",
                        arrayOf<Any?>(safeKeyword)
                    ))
                    while (ftsCursor.moveToNext()) {
                        val text = ftsCursor.getString(0)?.trim() ?: ""
                        if (text.startsWith("search 关键词:") || text.startsWith("以下是关于")) continue
                        results.add(buildJsonObject {
                            put("table", "messages")
                            put("snippet", text.take(200))
                        })
                    }
                    ftsCursor.close()
                } catch (_: Exception) { /* FTS table might not exist */ }

                // LIKE search on other tables（knowledge_* 表已在迁移 25→26 删除，世界书存
                // DataStore 不在 Room；表名以 schema 为准，查不存在的表只会白跑一遍 try/catch）
                val tablesToSearch = listOf(
                    "memory_file" to listOf("assistant_id", "path", "content", "updated_at"),
                    "ConversationEntity" to listOf("title"),
                )

                for ((table, columns) in tablesToSearch) {
                    val colList = columns
                    val whereClause = colList.joinToString(" OR ") { "\"$it\" LIKE ?" }
                    val placeholders = colList.map { searchPattern }.toTypedArray<Any?>()
                    try {
                        val cursor = db.query(SimpleSQLiteQuery(
                            "SELECT rowid, * FROM \"$table\" WHERE $whereClause LIMIT ${limit.coerceAtMost(20)}",
                            placeholders
                        ))
                        while (cursor.moveToNext()) {
                            val colNames = cursor.columnNames
                            val firstContent = colList.firstOrNull { col ->
                                val idx = cursor.getColumnIndexOrThrow(col)
                                cursor.getString(idx)?.contains(keyword, ignoreCase = true) == true
                            }
                            val snippet = firstContent?.let { col ->
                                val idx = cursor.getColumnIndexOrThrow(col)
                                cursor.getString(idx)?.take(200)
                            } ?: ""
                            results.add(buildJsonObject {
                                put("table", table)
                                put("snippet", snippet.take(150))
                            })
                        }
                        cursor.close()
                    } catch (_: Exception) { /* skip if table doesn't have column */ }
                }
                listOf(UIMessagePart.Text(
                    if (results.isEmpty()) "No results for '$keyword'"
                    else buildString {
                        appendLine("Search results for '$keyword' (${results.size} matches):")
                        results.forEach { r ->
                            val table = r["table"]?.jsonPrimitive?.contentOrNull ?: ""
                            val snippet = r["snippet"]?.jsonPrimitive?.contentOrNull ?: ""
                            appendLine("  [$table] ${snippet.take(120)}")
                        }
                    }
                ))
            }
            "peek" -> {
                val table = requireTable(obj["table"]?.jsonPrimitive?.contentOrNull ?: error("table required"))
                val cursor = try {
                    db.query(SimpleSQLiteQuery("SELECT * FROM \"$table\" LIMIT $limit"))
                } catch (e: Exception) {
                    error("Table '$table' not found: ${e.message?.take(100)}")
                }
                val colNames = cursor.columnNames
                val rows = mutableListOf<JsonObject>()
                while (cursor.moveToNext()) {
                    val row = buildJsonObject {
                        for (col in colNames) {
                            val idx = cursor.getColumnIndexOrThrow(col)
                            when (cursor.getType(idx)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> put(col, JsonNull)
                                android.database.Cursor.FIELD_TYPE_INTEGER -> put(col, JsonPrimitive(cursor.getLong(idx)))
                                android.database.Cursor.FIELD_TYPE_FLOAT -> put(col, JsonPrimitive(cursor.getDouble(idx)))
                                android.database.Cursor.FIELD_TYPE_BLOB -> put(col, JsonPrimitive("[BLOB ${cursor.getBlob(idx).size} bytes]"))
                                else -> put(col, JsonPrimitive(cursor.getString(idx)?.take(500) ?: ""))
                            }
                        }
                    }
                    rows.add(row)
                }
                cursor.close()
                listOf(UIMessagePart.Text(buildJsonObject {
                    put("columns", buildJsonArray { colNames.forEach { add(it) } })
                    put("rows", buildJsonArray { rows.forEach { add(it) } })
                    put("returned", rows.size)
                }.toString()))
            }
            "export" -> {
                val table = requireTable(obj["table"]?.jsonPrimitive?.contentOrNull ?: error("table required"))
                val format = obj["format"]?.jsonPrimitive?.contentOrNull ?: "json"
                val cursor = try {
                    db.query(SimpleSQLiteQuery("SELECT * FROM \"$table\" LIMIT $limit"))
                } catch (e: Exception) {
                    error("Table '$table' not found: ${e.message?.take(100)}")
                }
                val colNames = cursor.columnNames
                val rows = mutableListOf<JsonObject>()
                while (cursor.moveToNext()) {
                    val row = buildJsonObject {
                        for (col in colNames) {
                            val idx = cursor.getColumnIndexOrThrow(col)
                            when (cursor.getType(idx)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> put(col, JsonNull)
                                android.database.Cursor.FIELD_TYPE_INTEGER -> put(col, JsonPrimitive(cursor.getLong(idx)))
                                android.database.Cursor.FIELD_TYPE_FLOAT -> put(col, JsonPrimitive(cursor.getDouble(idx)))
                                android.database.Cursor.FIELD_TYPE_BLOB -> put(col, JsonPrimitive("[BLOB ${cursor.getBlob(idx).size} bytes]"))
                                else -> put(col, JsonPrimitive(cursor.getString(idx) ?: ""))
                            }
                        }
                    }
                    rows.add(row)
                }
                cursor.close()

                val output = if (format == "csv") {
                    val sb = StringBuilder()
                    sb.appendLine(colNames.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" })
                    for (row in rows) {
                        sb.appendLine(colNames.joinToString(",") { col ->
                            val v = row[col]?.jsonPrimitive?.contentOrNull ?: ""
                            "\"${v.replace("\"", "\"\"")}\""
                        })
                    }
                    sb.toString()
                } else {
                    buildJsonArray { rows.forEach { add(it) } }.toString()
                }
                listOf(UIMessagePart.Text(output.take(30000)))
            }
            "usage" -> {
                // 逐步用量存在 message_node.messages 的 stepUsages 里，用 JSON1 展开成平坦行，
                // AI 可以直接按会话 / 消息聚合；老消息没有这个字段时自然查不到行
                val conversationId = obj["conversation_id"]?.jsonPrimitive?.contentOrNull
                val messageId = obj["message_id"]?.jsonPrimitive?.contentOrNull
                // 坏 JSON 先折算成空数组，否则 json_each 会抛错让整条查询失败
                val filters = mutableListOf(
                    "json_extract(m.value, '$.role') = 'assistant'",
                    "s.value IS NOT NULL",
                )
                val bindArgs = mutableListOf<Any?>()
                if (!conversationId.isNullOrBlank()) {
                    filters += "mn.conversation_id = ?"
                    bindArgs += conversationId
                }
                if (!messageId.isNullOrBlank()) {
                    filters += "json_extract(m.value, '$.id') = ?"
                    bindArgs += messageId
                }
                bindArgs += limit
                val sql = "SELECT mn.conversation_id AS conversation_id, " +
                    "json_extract(m.value, '$.id') AS message_id, " +
                    "CAST(m.key AS INTEGER) AS message_index, " +
                    "CAST(s.key AS INTEGER) + 1 AS step_index, " +
                    "json_extract(s.value, '$.promptTokens') AS prompt_tokens, " +
                    "json_extract(s.value, '$.completionTokens') AS completion_tokens, " +
                    "json_extract(s.value, '$.cachedTokens') AS cached_tokens, " +
                    "json_extract(s.value, '$.totalTokens') AS total_tokens, " +
                    "json_extract(m.value, '$.createdAt') AS created_at, " +
                    "json_extract(m.value, '$.modelSnapshot.displayName') AS model_name " +
                    "FROM message_node mn, " +
                    "json_each(CASE WHEN json_valid(mn.messages) THEN mn.messages ELSE '[]' END) m, " +
                    "json_each(m.value, '$.stepUsages') s " +
                    "WHERE ${filters.joinToString(" AND ")} " +
                    "ORDER BY mn.conversation_id, mn.node_index, CAST(m.key AS INTEGER), CAST(s.key AS INTEGER) " +
                    "LIMIT ?"
                val cursor = try {
                    db.query(SimpleSQLiteQuery(sql, bindArgs.toTypedArray()))
                } catch (e: Exception) {
                    error("SQL error: ${e.message?.take(200)}")
                }
                val colNames = cursor.columnNames
                val rows = mutableListOf<JsonObject>()
                var promptSum = 0L
                var completionSum = 0L
                var cachedSum = 0L
                while (cursor.moveToNext()) {
                    val row = buildJsonObject {
                        for (col in colNames) {
                            val idx = cursor.getColumnIndexOrThrow(col)
                            when (cursor.getType(idx)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> put(col, JsonNull)
                                android.database.Cursor.FIELD_TYPE_INTEGER -> put(col, JsonPrimitive(cursor.getLong(idx)))
                                android.database.Cursor.FIELD_TYPE_FLOAT -> put(col, JsonPrimitive(cursor.getDouble(idx)))
                                else -> put(col, JsonPrimitive(cursor.getString(idx)?.take(200) ?: ""))
                            }
                        }
                    }
                    rows.add(row)
                    promptSum += row.longOrZero("prompt_tokens")
                    completionSum += row.longOrZero("completion_tokens")
                    cachedSum += row.longOrZero("cached_tokens")
                }
                cursor.close()
                val result = buildJsonObject {
                    put("rows", buildJsonArray { rows.forEach { add(it) } })
                    put("returned", rows.size)
                    put("summary", buildJsonObject {
                        put("promptTokens", promptSum)
                        put("completionTokens", completionSum)
                        put("cachedTokens", cachedSum)
                        put("totalTokens", promptSum + completionSum)
                    })
                    put(
                        "note",
                        if (rows.size == limit) {
                            "limit reached; narrow by conversation_id or message_id"
                        } else {
                            "per-step usage from message_node.messages[].stepUsages"
                        }
                    )
                }
                listOf(UIMessagePart.Text(result.toString()))
            }
            else -> error("Unknown action: $action")
        }
    },
)

/** 读取 JSON 行里的整数字段，缺失或不是数字时按 0 处理（NULL 列在这里是 JsonNull） */
private fun JsonObject.longOrZero(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L
