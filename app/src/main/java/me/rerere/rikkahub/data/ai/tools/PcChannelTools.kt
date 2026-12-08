package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.pc.PcChannelClient

/**
 * 电脑文件通道工具（协议 v2）。
 *
 * 只负责参数校验与转发；根目录、只读、编码、上限这些边界由电脑端脚本把关。
 */
fun createPcChannelTools(client: PcChannelClient): List<Tool> = listOf(
    Tool(
        name = "pc_run",
        description = """
            Run a shell command on the computer and return stdout, stderr and exit code.
            cwd must stay under the allowed root. Use it for builds, tests, git status and other CLI work;
            prefer pc_grep / pc_read when you only need to inspect files.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("command", stringSchema("Command line to run, e.g. 'git status --short'"))
                    put("cwd", stringSchema("Optional working directory on the computer; defaults to the allowed root"))
                    put("timeout_ms", integerSchema("Optional timeout in milliseconds (default 120000, max 600000)"))
                },
                required = listOf("command")
            )
        },
        execute = { args ->
            val command = args.string("command")
            val cwd = (args.jsonObject["cwd"] as? JsonPrimitive)?.contentOrNull
            val timeout = (args.jsonObject["timeout_ms"] as? JsonPrimitive)?.content?.toLongOrNull()
            listOf(UIMessagePart.Text(client.run(command, cwd, timeout)))
        }
    ),
    Tool(
        name = "pc_ls",
        description = """
            List a directory on the computer. Returns name, path, whether it is a directory, size and mtime.
            Use limit and depth to keep the result small: large directories can flood the context.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("path", stringSchema("Absolute path on the computer, e.g. D:/work"))
                    put("limit", integerSchema("Max entries (default 500, max 2000)"))
                    put("depth", integerSchema("Recursion depth, 1 means the directory itself (default 1, max 3)"))
                },
                required = listOf("path")
            )
        },
        execute = { args ->
            val path = args.string("path")
            val limit = (args.jsonObject["limit"] as? JsonPrimitive)?.content?.toIntOrNull()
            val depth = (args.jsonObject["depth"] as? JsonPrimitive)?.content?.toIntOrNull()
            listOf(UIMessagePart.Text(client.list(path, limit, depth)))
        }
    ),
    Tool(
        name = "pc_read",
        description = """
            Read a text file from the computer. Returns content, encoding, size, mtime and a truncated flag.
            Keep mtime if you plan to write the file back, so the write can detect concurrent edits.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("path", stringSchema("Absolute file path on the computer"))
                    put("encoding", stringSchema("Optional encoding, e.g. utf-8 or gbk; auto-detected when omitted"))
                },
                required = listOf("path")
            )
        },
        execute = { args ->
            val path = args.string("path")
            val encoding = (args.jsonObject["encoding"] as? JsonPrimitive)?.contentOrNull
            listOf(UIMessagePart.Text(client.read(path, encoding)))
        }
    ),
    Tool(
        name = "pc_write",
        description = """
            Create or overwrite a text file on the computer.
            Pass expected_mtime (from pc_read) to avoid clobbering changes made elsewhere: a mismatch returns
            409 conflict and you should read the file again before writing.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("path", stringSchema("Absolute file path on the computer"))
                    put("content", stringSchema("Complete file content"))
                    put("expected_mtime", integerSchema("Optional mtime from pc_read; rejects the write if the file changed"))
                    put("encoding", stringSchema("Optional encoding to write with, default utf-8"))
                },
                required = listOf("path", "content")
            )
        },
        execute = { args ->
            val path = args.string("path")
            val content = (args.jsonObject["content"] as? JsonPrimitive)?.contentOrNull ?: ""
            val expected = (args.jsonObject["expected_mtime"] as? JsonPrimitive)?.content?.toLongOrNull()
            val encoding = (args.jsonObject["encoding"] as? JsonPrimitive)?.contentOrNull
            listOf(UIMessagePart.Text(client.write(path, content, expected, encoding)))
        }
    ),
    Tool(
        name = "pc_grep",
        description = """
            Search text files under a directory on the computer with a regular expression.
            max_matches and timeout_ms bound the cost; a truncated flag means the result was cut short.
        """.trimIndent(),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("pattern", stringSchema("Regular expression to search for"))
                    put("path", stringSchema("Directory to search under"))
                    put("glob", stringSchema("Optional file name filter, e.g. *.kt"))
                    put("max_matches", integerSchema("Max matches (default 200, max 1000)"))
                    put("timeout_ms", integerSchema("Max search time in milliseconds (default 15000, max 60000)"))
                },
                required = listOf("pattern", "path")
            )
        },
        execute = { args ->
            val pattern = args.string("pattern")
            val path = args.string("path")
            val glob = (args.jsonObject["glob"] as? JsonPrimitive)?.contentOrNull
            val maxMatches = (args.jsonObject["max_matches"] as? JsonPrimitive)?.content?.toIntOrNull()
            val timeout = (args.jsonObject["timeout_ms"] as? JsonPrimitive)?.content?.toIntOrNull()
            listOf(UIMessagePart.Text(client.grep(pattern, path, glob, maxMatches, timeout)))
        }
    ),
)

private fun stringSchema(description: String) = buildJsonObject {
    put("type", "string")
    put("description", description)
}

private fun integerSchema(description: String) = buildJsonObject {
    put("type", "integer")
    put("description", description)
}

private fun kotlinx.serialization.json.JsonElement.string(key: String): String =
    (jsonObject[key] as? JsonPrimitive)?.contentOrNull ?: error("$key is required")
