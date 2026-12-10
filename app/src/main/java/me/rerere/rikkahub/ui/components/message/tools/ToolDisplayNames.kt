package me.rerere.rikkahub.ui.components.message.tools

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 工具显示名：把内部英文工具名映射为简洁的中文名称，仅用于 UI 展示（工具调用气泡、
 * 生成状态、通知栏等），不改变发送给模型的实际工具名。
 * 未登记的工具（MCP / 插件等）原样显示原名；MCP 工具（mcp__服务__工具）
 * 会先剥离服务前缀再尝试映射。
 * 映射表只放“一眼看懂用途”的直白名称，不追求文采。
 */
private val exactNames = mapOf(
    // ── 记忆 / 对话检索 ──
    "conversation_search" to "搜索对话",
    "recent_chats" to "最近对话",
    "read_history_message" to "读取历史消息",
    "memory_tool" to "记忆",
    // 记忆文件是六个独立工具，逐个命名，不再全部挤成「记忆」
    "memory_read" to "读取记忆",
    "memory_write" to "写入记忆",
    "memory_str_replace" to "替换记忆内容",
    "memory_append" to "追加记忆",
    "memory_delete" to "删除记忆",
    "memory_list" to "列出记忆文件",
    "memory_pin" to "记忆注入开关",
    "conversation_read" to "读取会话记录",
    "database_query" to "数据库查询",
    // ── 网络 ──
    "search_web" to "网页搜索",
    "web_search" to "网页搜索",
    "scrape_web" to "网页抓取",
    "web_fetch" to "网页请求",
    "open_url" to "打开链接",
    "download_file" to "下载文件",
    "share" to "分享",
    // ── 计算与代码 ──
    "calculator" to "计算器",
    "execute_python" to "运行 Python",
    "eval_javascript" to "运行 JavaScript",
    "execute_command" to "执行命令",
    "check_code" to "代码检查",
    "diff_text" to "文本对比",
    // ── 工作区（四个独立工具，不能都叫「工作区」）──
    "workspace_read_file" to "读取工作区文件",
    "workspace_write_file" to "写入工作区文件",
    "workspace_edit_file" to "编辑工作区文件",
    "workspace_shell" to "执行工作区命令",
    // ── Jev 判断 ──
    "judge" to "Jev 判断",
    // ── 技能 / 系统 ──
    "use_skill" to "使用技能",
    "present_file" to "展示文件",
    "text_to_speech" to "语音朗读",
    "get_time_info" to "时间信息",
    "clipboard_tool" to "剪贴板",
    "clipboard" to "剪贴板",
    "ask_user" to "询问用户",
    "device_toolbox" to "设备工具箱",
    "post_notification" to "发送通知",
    "show_toast" to "弹出提示",
    "vibrate" to "震动",
    "phone_use" to "手机操作",
    "file" to "文件",
    "calendar_create" to "新建日程",
    "calendar_query" to "查询日程",
    "get_screen_time" to "屏幕使用时间",
    // ── 生活陪伴 ──
    "life_calendar" to "生活日历",
    "life_memo" to "生活备忘录",
    "shared_reading" to "共读",
    "shared_music" to "共听音乐",
    "shared_diary" to "共享日记",
    "anniversary_book" to "纪念日",
    "read_couple_space" to "查看情侣空间",
    "post_couple_space" to "发布情侣空间",
    "comment_couple_space" to "评论情侣空间",
    "delete_couple_space_post" to "删除情侣空间动态",
    // ── 任务 ──
    "task_create" to "创建任务",
    "task_get" to "查看任务",
    "task_list" to "任务列表",
    "background_task" to "后台任务结果",
    "bg_start" to "启动后台任务",
    "bg_wait" to "等待后台任务",
    "bg_status" to "后台任务状态",
    "bg_log" to "后台任务日志",
    "bg_result" to "后台任务结果",
    "bg_cancel" to "取消后台任务",
    "bg_list" to "列出后台任务",
    "task_mgmt" to "管理任务",
    // ── 设备工具箱 ──
    "control_music" to "控制音乐",
    "launch_app" to "打开应用",
    "set_alarm" to "设置闹钟",
    "set_timer" to "设置计时器",
    "set_torch" to "手电筒",
    "set_brightness" to "设置亮度",
    "set_volume" to "设置音量",
    "set_wallpaper" to "设置壁纸",
    "get_battery_info" to "电池信息",
    "get_storage_info" to "存储信息",
    "get_wifi_info" to "Wi-Fi 信息",
    "get_location" to "获取位置",
    "get_audio_info" to "音频信息",
    "get_volume" to "获取音量",
    "get_brightness" to "获取亮度",
    "get_telephony_info" to "通信信息",
    "read_sensor" to "读取传感器",
    "list_sensors" to "传感器列表",
    "scan_media" to "扫描媒体",
    "open_file" to "打开文件",
    "read_sms" to "读取短信",
    "list_contacts" to "联系人列表",
    "search_contacts" to "搜索联系人",
    "list_call_log" to "通话记录",
    // ── 设置 / 插件创作 ──
    "settings_control" to "设置控制",
    "plugin_author" to "编写插件",
    "load_tools" to "加载工具",
    "schedule_proactive_message" to "定时主动消息",
    // ── 显示 / 子任务 ──
    "chart_display" to "图表展示",
    "show_image" to "展示图片",
    "delegate_agent" to "派发子任务",
    "check_subagent" to "查看子任务",
)

private val prefixNames = mapOf(
    "file_write" to "写入文件",
    "file_read" to "读取文件",
    "file_list" to "文件列表",
    "file_copy" to "复制文件",
    "file_move" to "移动文件",
    "file_mkdir" to "新建文件夹",
    "file_delete" to "删除文件",
    "file_search" to "搜索文件",
    "workspace_" to "工作区",
    "memory_" to "记忆",
    "task_" to "任务",
    "bg_" to "后台任务",
    "plugin_" to "插件",
)

/**
 * 取得工具在界面上的显示名。
 *
 * 元工具（`file`、`device_toolbox`）会再拼上具体动作，例如「文件 · 写入」
 * 「设备工具箱 · 手电筒」；拿不到参数或不是中文环境时只返回工具名。
 *
 * @param toolName 内部工具名，可能是普通工具名，也可能是 MCP 的 mcp__服务__工具 形式。
 * @param arguments 本次调用的入参；为 null 时只显示工具名。
 * @return 中文环境下返回映射后的中文名（未登记则返回原名或 MCP 工具本名）；
 *         非中文环境返回下划线转空格并首字母大写的英文名。
 */
fun toolDisplayName(toolName: String, arguments: JsonElement? = null): String {
    val base = baseToolDisplayName(toolName)
    if (arguments == null || !Locale.getDefault().language.startsWith("zh")) return base
    val action = when (toolName) {
        "file" -> fileActionLabel(arguments)
        "device_toolbox" -> deviceToolboxLabel(arguments)
        // 后台任务：工具条上直接显示任务名，用户不用点开才知道跑的是什么
        "bg_start" -> taskTitleLabel(arguments)
        "bg_wait" -> waitTitleLabel(arguments)
        else -> null
    }
    return action?.let { "$base · $it" } ?: base
}

/** [toolDisplayName] 的字符串入参重载：工具入参以 JSON 文本保存时用这个。 */
fun toolDisplayName(toolName: String, input: String?): String {
    // 只有元工具需要看参数，其余工具直接返回名字，避免每帧都解析一遍 JSON
    if (toolName != "file" && toolName != "device_toolbox" && toolName != "bg_start" && toolName != "bg_wait") {
        return baseToolDisplayName(toolName)
    }
    val arguments = input?.let { text -> runCatching { displayJson.parseToJsonElement(text) }.getOrNull() }
    return toolDisplayName(toolName, arguments)
}

/** 取参数里的单个字符串字段（去空白，空串当没有） */
private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

/**
 * bg_start 的工具条名字：任务标题 → 旧记录的 note → 命令 → 提示词（截断到 24 字）。
 *
 * note 是 2026-12-11 之前的老字段（和 title 语义重复，已合并成 title）；
 * 这里保留回退只是为了让历史对话里的工具条仍然显示得出名字。
 */
private fun taskTitleLabel(arguments: JsonElement): String? {
    val obj = arguments as? JsonObject ?: return null
    val raw = obj.text("title") ?: obj.text("note") ?: obj.text("command") ?: obj.text("prompt") ?: return null
    return raw.lineSequence().firstOrNull()?.take(24)?.takeIf { it.isNotBlank() }
}

/** bg_wait 的工具条名字：等待说明（title，旧记录回退 note），截断到 24 字 */
private fun waitTitleLabel(arguments: JsonElement): String? {
    val obj = arguments as? JsonObject ?: return null
    return (obj.text("title") ?: obj.text("note"))?.take(24)
}

private fun baseToolDisplayName(toolName: String): String {
    if (!Locale.getDefault().language.startsWith("zh")) {
        val raw = if (toolName.startsWith("mcp__")) {
            toolName.substringAfter("mcp__", "").substringAfter("__", "")
        } else {
            toolName
        }
        return raw.split('_')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
            .ifBlank { toolName }
    }
    exactNames[toolName]?.let { return it }
    // MCP 工具名为 mcp__服务名__工具名：剥离服务前缀后用工具本名再查一次映射
    if (toolName.startsWith("mcp__")) {
        val raw = toolName.substringAfter("mcp__", "").substringAfter("__", "")
        if (raw.isNotEmpty()) {
            exactNames[raw]?.let { return it }
            prefixNames.forEach { (prefix, label) ->
                if (label.isNotEmpty() && raw.startsWith(prefix)) return label
            }
            return raw
        }
        return toolName
    }
    prefixNames.forEach { (prefix, label) ->
        if (label.isNotEmpty() && toolName.startsWith(prefix)) return label
    }
    return toolName
}

/** 只用于解析元工具入参，结构不匹配时按无参数处理 */
private val displayJson = Json { ignoreUnknownKeys = true }

/** `file` 工具的 action → 中文动作名 */
private val fileActionLabels = mapOf(
    "read" to "读取",
    "write" to "写入",
    "list" to "列出",
    "search" to "搜索",
    "copy" to "复制",
    "move" to "移动",
    "mkdir" to "新建目录",
    "delete" to "删除",
    "patch" to "修改",
)

private fun actionOf(arguments: JsonElement): String? =
    ((arguments as? JsonObject)?.get("action") as? JsonPrimitive)?.contentOrNull

private fun fileActionLabel(arguments: JsonElement): String? {
    val action = actionOf(arguments) ?: return null
    return fileActionLabels[action]
}

/** 设备工具箱按内部工具名取映射（如 set_torch → 手电筒），查询目录时显示「工具列表」 */
private fun deviceToolboxLabel(arguments: JsonElement): String? {
    val obj = arguments as? JsonObject ?: return null
    return when (actionOf(arguments)) {
        "list" -> "工具列表"
        "run" -> (obj["tool"] as? JsonPrimitive)?.contentOrNull
            ?.let { inner -> exactNames[inner] ?: inner.substringAfterLast("__") }
        else -> null
    }
}
