package me.rerere.rikkahub.web

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * 一个对外端点的说明。
 *
 * [description] 承担 schema 表达不了的业务语义（长任务、轮次、订阅、阻塞多久），
 * 所以每个端点都要写清楚，别只留一句「查看文档」。
 */
internal data class ApiEndpoint(
    val method: String,
    val path: String,
    val summary: String,
    val description: String,
    val auth: Boolean = true,
    val streaming: Boolean = false,
)

/** 对外暴露的全部端点。新增路由时在这里补一行，/api 与 openapi.json 会一起更新。 */
internal val API_ENDPOINTS: List<ApiEndpoint> = listOf(
    // ── 认证 ──
    ApiEndpoint("POST", "/api/auth/token", "换取访问令牌", "提交访问密码换取 JWT。只有开了 Web 访问密码时才可用；成功返回 token 与过期时间，之后所有请求带 Authorization: Bearer <token>。", auth = false),
    ApiEndpoint("POST", "/api/client-log", "前端报错上报", "WebUI 白屏/异常时上报。请求体随便写（JSON 或纯文本），后端写入 Logcat 与 filesDir/webui-client.log，超过 256KB 只保留最近一半。不需要鉴权，保证登录前也能上报。", auth = false),
    ApiEndpoint("GET", "/api/client-log", "查看前端报错日志", "返回最近的前端报错日志文本；浏览器直接打开即可，不用开 F12。", auth = false),
    // ── 会话 ──
    ApiEndpoint("GET", "/api/conversations/paged", "分页列出会话", "按助手分页取会话摘要，用于列表滚动加载。参数：assistantId、page、size、folderId。"),
    ApiEndpoint("GET", "/api/conversations/search", "搜索会话", "按标题关键字搜索会话，返回与分页接口同样的摘要结构。"),
    ApiEndpoint("GET", "/api/conversations/stream", "会话列表事件流", "SSE。会话新建/更新/删除时推送事件，用于列表实时刷新。长连接，客户端需自行重连。", streaming = true),
    ApiEndpoint("GET", "/api/conversations/{id}", "取单个会话", "返回完整会话（消息树 + 生成状态 + 队列）。消息树是节点列表，每个节点可能有多条分支消息。"),
    ApiEndpoint("DELETE", "/api/conversations/{id}", "删除会话", "删除会话及其消息，不可恢复。"),
    ApiEndpoint("POST", "/api/conversations/{id}/pin", "置顶/取消置顶", "无请求体语义，调用即切换置顶状态。"),
    ApiEndpoint("POST", "/api/conversations/{id}/regenerate-title", "重新生成标题", "让模型根据内容重拟标题。会消耗一次模型调用，返回后标题异步更新。"),
    ApiEndpoint("POST", "/api/conversations/{id}/title", "改写标题", "请求体 title 字段，直接覆盖标题，不调用模型。"),
    ApiEndpoint("POST", "/api/conversations/{id}/injections", "设置注入项", "请求体带 modeInjectionIds / lorebookIds / quickMessageIds，覆盖会话的提示词注入绑定。"),
    ApiEndpoint("POST", "/api/conversations/{id}/config", "覆盖会话配置", "请求体字段按需给：chatModelId、reasoningLevel、search、mcpServerIds 等；只改传入项。"),
    ApiEndpoint("POST", "/api/conversations/{id}/move", "移动到其它助手", "请求体 assistantId 字段。会话历史保留，但之后的生成用新助手的配置。"),
    ApiEndpoint("POST", "/api/conversations/{id}/folder", "移动到文件夹", "请求体 folderId 字段，给 null 表示移出文件夹。"),
    ApiEndpoint("POST", "/api/conversations/{id}/messages", "发送消息", "请求体：parts（消息内容）、folderId（仅新会话）、replyTo（引用某条历史消息）。立即返回 202，生成结果通过 /stream 推送。引用不复制原文，只带 messageId/preview/role。"),
    ApiEndpoint("POST", "/api/conversations/{id}/messages/{messageId}/edit", "编辑消息", "请求体 parts。编辑会创建新分支而不是覆盖原消息，原文仍可切回。"),
    ApiEndpoint("POST", "/api/conversations/{id}/fork", "从某条消息分叉", "请求体 messageId 字段。返回新会话 id，新会话只含该消息之前的历史。"),
    ApiEndpoint("DELETE", "/api/conversations/{id}/messages/{messageId}", "删除消息", "删除该消息节点，其后的消息会重新挂接。"),
    ApiEndpoint("POST", "/api/conversations/{id}/nodes/{nodeId}/select", "切换分支", "请求体 selectIndex 字段。在节点的多条候选消息之间切换显示与后续生成所用的那条。"),
    ApiEndpoint("POST", "/api/conversations/{id}/regenerate", "重新生成", "请求体 messageId 字段。为该消息重新生成一条新分支，原分支保留。"),
    ApiEndpoint("POST", "/api/conversations/{id}/queue/{messageId}/interrupt", "插话", "把排队中的消息提到队首并打断当前生成。用于「先停下，回这个」。"),
    ApiEndpoint("POST", "/api/conversations/{id}/stop", "停止生成", "取消正在进行的生成。已生成的部分保留。"),
    ApiEndpoint("POST", "/api/conversations/{id}/tool-approval", "审批工具调用", "请求体：toolCallId、approved、reason、可选 answer。工具调用卡在等待审批时，生成会一直阻塞，必须调用本接口才会继续。"),
    ApiEndpoint("GET", "/api/conversations/{id}/stream", "会话事件流", "SSE。推送 node_update（增量）、snapshot（全量）、meta（生成状态/队列）事件。这是获取流式输出的唯一途径；断线后重新连会先收到一帧 snapshot。", streaming = true),
    // ── 局域网消息 ──
    ApiEndpoint("POST", "/api/messages/lan", "投递局域网消息", "把外部消息注入指定会话。请求体：session（会话 id 或 latest）、from、address（回连方式）、text、title、summary、note、expect。expect=reply 时注入后自动触发一轮回复；expect=none 只入库不唤起模型，且 30 秒内同源更新会合并到同一条气泡。鉴权同其它接口。"),
    // ── 设置 ──
    ApiEndpoint("POST", "/api/settings/assistant", "切换当前助手", "请求体 assistantId 字段。"),
    ApiEndpoint("POST", "/api/settings/assistant/model", "设置助手的模型", "请求体 assistantId + modelId。modelId 必须是聊天模型。"),
    ApiEndpoint("POST", "/api/settings/assistant/thinking-budget", "设置思考强度", "请求体 assistantId + reasoningLevel。"),
    ApiEndpoint("POST", "/api/settings/assistant/mcp", "设置助手的 MCP", "请求体 assistantId + mcpServerIds，覆盖绑定。"),
    ApiEndpoint("POST", "/api/settings/assistant/injections", "设置助手注入", "请求体 assistantId + 三类注入 id 列表，覆盖绑定。"),
    ApiEndpoint("POST", "/api/settings/search/enabled", "开关联网搜索", "请求体 assistantId + enabled。"),
    ApiEndpoint("POST", "/api/settings/search/service", "选择搜索服务", "请求体 {\"index\": 0}，指向 searchServices 的下标。"),
    ApiEndpoint("POST", "/api/settings/model/built-in-tool", "开关模型内置工具", "请求体 modelId、tool（search/url_context/image_generation）、enabled。"),
    ApiEndpoint("POST", "/api/settings/favorite-models", "设置收藏模型", "请求体 {\"modelIds\": [...]}，整体覆盖。"),
    ApiEndpoint("POST", "/api/settings/pc-channel", "设置电脑通道", "请求体 enabled / baseUrl / token，字段可只给其一。用于把电脑侧地址口令推给手机，免去手填。"),
    ApiEndpoint("POST", "/api/settings/display", "改显示设置", "请求体是 DisplaySetting 的部分字段（如 {\"showLineNumbers\": true}），只覆盖出现的键，其余保持不变。"),
    ApiEndpoint("GET", "/api/settings/stream", "设置事件流", "SSE。任何设置变化都会推一帧完整 Settings 对象。", streaming = true),
    // ── 文件 ──
    ApiEndpoint("POST", "/api/files/upload", "上传文件", "multipart/form-data，字段名 file。返回文件 id 与可访问 URL，供消息 parts 引用。"),
    ApiEndpoint("DELETE", "/api/files/{id}", "删除上传文件", "按 id 删除，引用它的消息会失效。"),
    ApiEndpoint("GET", "/api/files/id/{id}", "按 id 取文件", "返回文件内容，带正确的 Content-Type。"),
    ApiEndpoint("GET", "/api/files/path/{path}", "按路径取文件", "读取应用数据目录下的文件，路径做越界校验。"),
    ApiEndpoint("GET", "/api/assets/{path}", "取内嵌静态资源", "前端构建产物与其资源。"),
    // ── 文件夹 ──
    ApiEndpoint("POST", "/api/folders/{id}/rename", "重命名文件夹", "请求体 {\"name\": \"...\"}。"),
    ApiEndpoint("DELETE", "/api/folders/{id}", "删除文件夹", "文件夹内的会话不会被删除，只是回到未归类。"),
    // ── 后台任务 ──
    ApiEndpoint("GET", "/api/tasks", "列出后台任务", "参数 limit（1~50）。返回运行中和最近结束的任务。"),
    ApiEndpoint("GET", "/api/tasks/{id}", "取单个任务", "含完整日志。长任务用轮询本接口，不要用 /stream 等。"),
    ApiEndpoint("POST", "/api/tasks/{id}/cancel", "取消任务", "请求取消；已结束的任务返回 false。"),
    // ── 其它 ──
    ApiEndpoint("GET", "/api/events", "全局事件流", "SSE。跨会话的事件（会话变更、任务状态等），客户端一般只需连这一个。", streaming = true),
    ApiEndpoint("GET", "/api/workspaces/{id}/file", "取工作区文件", "读取沙箱工作区里的文件。"),
    ApiEndpoint("GET", "/api/emoji/{name}", "取表情图", "按表情名返回图片，鉴权之外也可用。"),
    ApiEndpoint("GET", "/api/ai-icon", "取模型图标", "按提供商和模型返回图标，鉴权之外也可用。"),
)
