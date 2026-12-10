package me.rerere.rikkahub.web.routes

import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.http.ContentType
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.rerere.rikkahub.web.API_ENDPOINTS
import me.rerere.rikkahub.web.ApiEndpoint
import me.rerere.rikkahub.utils.JsonInstantPretty

/**
 * 对外 API 文档。
 *
 * - `GET /api`：纯文本端点索引，人和脚本都能先扫一眼
 * - `GET /api/openapi.json`：OpenAPI 3.1，给程序用
 * - `GET /api/docs`：Swagger UI（CDN 版，离线时退回文本索引）
 *
 * 三处共用 [API_ENDPOINTS]，新增路由只要在那边补一行。
 */

/** 纯文本索引：一行一个端点，先给人类看 */
fun buildApiIndex(): String = buildString {
    appendLine("RikkaHub Web API")
    appendLine("=".repeat(40))
    appendLine()
    appendLine("认证：除 /api/auth/token、/api/emoji、/api/ai-icon 外，所有请求都要带")
    appendLine("      Authorization: Bearer <token>（用访问密码 POST /api/auth/token 换取）")
    appendLine()
    appendLine("机器可读：" + "/api/openapi.json（OpenAPI 3.1）")
    appendLine("网页文档：" + "/api/docs")
    appendLine()
    appendLine("SSE 端点会保持长连接，数据以 event:/data: 帧推送，客户端需自行重连。")
    appendLine()
    val groups = API_ENDPOINTS.groupBy { endpoint ->
        when {
            endpoint.path.startsWith("/api/conversations") -> "会话"
            endpoint.path.startsWith("/api/messages") -> "消息"
            endpoint.path.startsWith("/api/settings") -> "设置"
            endpoint.path.startsWith("/api/files") || endpoint.path.startsWith("/api/assets") -> "文件"
            endpoint.path.startsWith("/api/folders") -> "文件夹"
            endpoint.path.startsWith("/api/tasks") -> "后台任务"
            endpoint.path.startsWith("/api/auth") -> "认证"
            else -> "其它"
        }
    }
    groups.forEach { (group, list) ->
        appendLine("[ " + group + " ]")
        list.forEach { endpoint ->
            val line = endpoint.method.padEnd(6) + endpoint.path.padEnd(48) + endpoint.summary
            appendLine(line)
        }
        appendLine()
    }
    appendLine("每个端点的请求体与业务语义见 /api/openapi.json 里的 description。")
}

/** 生成 OpenAPI 3.1 文档；schema 只给宽松结构，业务语义都在 description 里 */
fun buildOpenApiJson(): String {
    val document = buildJsonObject {
        put("openapi", "3.1.0")
        putJsonObject("info") {
            put("title", "RikkaHub Web API")
            put("version", "1.0.0")
            put(
                "description",
                "RikkaHub 手机端内嵌 Web 服务的对外接口。SSE 端点（streaming）以长连接推送，" +
                    "schema 描述不了轮次、阻塞与订阅语义，细节见各端点 description。",
            )
        }
        putJsonObject("components") {
            putJsonObject("securitySchemes") {
                putJsonObject("bearer") {
                    put("type", "http")
                    put("scheme", "bearer")
                    put("bearerFormat", "JWT")
                }
            }
        }
        putJsonObject("paths") {
            API_ENDPOINTS.forEach { endpoint ->
                putJsonObject(endpoint.path) {
                    putJsonObject(endpoint.method.lowercase()) {
                        put("summary", endpoint.summary)
                        put("description", endpoint.description)
                        putJsonArray("tags") {
                            add(JsonPrimitive(tagOf(endpoint)))
                        }
                        if (endpoint.streaming) {
                            put("x-streaming", true)
                        }
                        putJsonArray("security") {
                            if (endpoint.auth) {
                                val scheme = buildJsonArray { add(JsonPrimitive("bearer")) }
                                add(buildJsonObject { put("bearer", scheme) })
                            }
                        }
                        putJsonObject("responses") {
                            putJsonObject("200") {
                                put("description", if (endpoint.streaming) "SSE 事件流" else "成功")
                                if (endpoint.streaming) {
                                    putJsonObject("content") {
                                        putJsonObject("text/event-stream") {
                                            putJsonObject("schema") { put("type", "string") }
                                        }
                                    }
                                }
                            }
                            putJsonObject("401") {
                                put("description", "缺少或过期的令牌，响应体带 code/message/doc_url")
                            }
                            putJsonObject("404") {
                                put("description", "资源不存在，响应体带 code/message/doc_url")
                            }
                        }
                    }
                }
            }
        }
    }
    return JsonInstantPretty.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), document)
}

private fun tagOf(endpoint: ApiEndpoint): String = when {
    endpoint.path.startsWith("/api/conversations") -> "会话"
    endpoint.path.startsWith("/api/messages") -> "消息"
    endpoint.path.startsWith("/api/settings") -> "设置"
    endpoint.path.startsWith("/api/files") || endpoint.path.startsWith("/api/assets") -> "文件"
    endpoint.path.startsWith("/api/folders") -> "文件夹"
    endpoint.path.startsWith("/api/tasks") -> "后台任务"
    endpoint.path.startsWith("/api/auth") -> "认证"
    else -> "其它"
}

/** Swagger UI 页面；CDN 拉不到时给出纯文本索引的链接，而不是一片空白 */
private fun buildDocsHtml(): String = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>RikkaHub Web API</title>
  <link rel="stylesheet" href="https://unpkg.com/swagger-ui-dist@5/swagger-ui.css" />
  <style>body { margin: 0 } .fallback { padding: 24px; font: 14px/1.6 system-ui, sans-serif }</style>
</head>
<body>
  <div id="swagger-ui"></div>
  <script src="https://unpkg.com/swagger-ui-dist@5/swagger-ui-bundle.js" crossorigin></script>
  <script>
    if (window.SwaggerUIBundle) {
      window.SwaggerUIBundle({ url: '/api/openapi.json', dom_id: '#swagger-ui', deepLinking: true });
    } else {
      document.body.innerHTML = '<div class="fallback">Swagger UI 需要联网加载。' +
        '离线时请直接访问 <a href="/api">/api</a> 查看纯文本端点索引。</div>';
    }
  </script>
</body>
</html>
""".trimIndent()

/** 文档路由：放在鉴权之外，未登录也能查看端点清单 */
fun Route.apiDocsRoutes() {
    // 两个都注册：`/api` 不带尾斜杠会被后面的静态资源兜底（返回前端 index.html），
    // 必须精确匹配先占住。
    get("") {
        call.respondText(buildApiIndex(), ContentType.Text.Plain)
    }
    get("/") {
        call.respondText(buildApiIndex(), ContentType.Text.Plain)
    }
    get("/openapi.json") {
        call.respondText(buildOpenApiJson(), ContentType.Application.Json)
    }
    get("/docs") {
        call.respondText(buildDocsHtml(), ContentType.Text.Html)
    }
}
