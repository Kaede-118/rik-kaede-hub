package me.rerere.rikkahub.data.pc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.data.datastore.PcChannelSetting
import me.rerere.rikkahub.data.datastore.SettingsStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

/**
 * 电脑通道客户端（协议 v2）。
 *
 * 通过局域网 HTTP 调电脑上的守护脚本（tools/rkh-pc-agent.py），接口固定在 /api/v1/pc/ 下，
 * 鉴权用 X-RKH-Token；每次请求都从设置里读地址与 token，改完配置不需要重启。
 */
class PcChannelClient(
    private val okHttpClient: OkHttpClient,
    private val settingsStore: SettingsStore,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun setting(): PcChannelSetting = settingsStore.settingsFlow.value.pcChannelSetting

    private fun baseUrl(): String {
        val setting = setting()
        if (!setting.isUsable) {
            error("电脑通道未配置：请在设置里填写电脑地址与口令")
        }
        return setting.baseUrl.trim().trimEnd('/')
    }

    private fun authHeader(): String = setting().token

    /** 连通性检查 */
    suspend fun ping(): String = get("/api/v1/pc/ping", emptyMap())

    /** 列目录，limit 限制条数、depth 控制递归层数 */
    suspend fun list(path: String, limit: Int? = null, depth: Int? = null): String {
        val query = buildMap {
            put("path", path)
            limit?.let { put("limit", it.toString()) }
            depth?.let { put("depth", it.toString()) }
        }
        return get("/api/v1/pc/ls", query)
    }

    /** 读文件，可指定编码 */
    suspend fun read(path: String, encoding: String? = null): String {
        val query = buildMap {
            put("path", path)
            encoding?.takeIf { it.isNotBlank() }?.let { put("encoding", it) }
        }
        return get("/api/v1/pc/read", query)
    }

    /** 写文件；带 expectedMtime 时做乐观锁，冲突会返回 409 */
    suspend fun write(
        path: String,
        content: String,
        expectedMtime: Long? = null,
        encoding: String? = null,
    ): String {
        val body = buildJsonObject {
            put("path", path)
            put("content", content)
            expectedMtime?.let { put("expected_mtime", it) }
            encoding?.takeIf { it.isNotBlank() }?.let { put("encoding", it) }
        }.toString()
        return post("/api/v1/pc/write", body)
    }

    /** 在目录下按正则搜索文本 */
    suspend fun grep(
        pattern: String,
        path: String,
        glob: String? = null,
        maxMatches: Int? = null,
        timeoutMs: Int? = null,
    ): String {
        val query = buildMap {
            put("pattern", pattern)
            put("path", path)
            glob?.takeIf { it.isNotBlank() }?.let { put("glob", it) }
            maxMatches?.let { put("max_matches", it.toString()) }
            timeoutMs?.let { put("timeout_ms", it.toString()) }
        }
        return get("/api/v1/pc/grep", query)
    }

    /** 在电脑上执行命令（写权限） */
    suspend fun run(command: String, cwd: String? = null, timeoutMs: Long? = null): String {
        val body = buildJsonObject {
            put("command", command)
            cwd?.takeIf { it.isNotBlank() }?.let { put("cwd", it) }
            timeoutMs?.let { put("timeout_ms", it) }
        }.toString()
        return post("/api/v1/pc/run", body)
    }

    private suspend fun get(route: String, query: Map<String, String>): String {
        val url = buildString {
            append(baseUrl())
            append(route)
            if (query.isNotEmpty()) {
                append('?')
                append(query.entries.joinToString("&") { (key, value) ->
                    key + "=" + URLEncoder.encode(value, "UTF-8")
                })
            }
        }
        val request = Request.Builder()
            .url(url)
            .header("X-RKH-Token", authHeader())
            .get()
            .build()
        return execute(request)
    }

    private suspend fun post(route: String, json: String): String {
        val request = Request.Builder()
            .url(baseUrl() + route)
            .header("X-RKH-Token", authHeader())
            .post(json.toRequestBody(jsonMediaType))
            .build()
        return execute(request)
    }

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    // 脚本会返回 {"error": "...", "code": "..."}，原样带回去让模型看见原因
                    error("电脑通道返回 ${response.code}: ${body.take(500)}")
                }
                body
            }
        }.getOrElse { e ->
            throw IllegalStateException(
                "连接电脑失败（${request.url}）：${e.message ?: e::class.simpleName}。" +
                    "确认电脑上脚本在跑、手机与电脑同一局域网、口令一致。",
                e,
            )
        }
    }
}
