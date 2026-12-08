import type { TFunction } from "i18next";

/**
 * 工具显示名：与手机端 ToolDisplayNames.kt 保持一致的简洁中文名。
 * 未登记的工具（MCP / 插件）原样显示；MCP 名会先剥离服务前缀。
 */

const EXACT_NAMES: Record<string, string> = {
  conversation_search: "搜索对话",
  recent_chats: "最近对话",
  read_history_message: "读取历史消息",
  memory_tool: "记忆",
  memory_read: "读取记忆",
  memory_write: "写入记忆",
  memory_str_replace: "替换记忆内容",
  memory_append: "追加记忆",
  memory_delete: "删除记忆",
  memory_list: "列出记忆文件",
  memory_pin: "记忆注入开关",
  conversation_read: "读取会话记录",
  database_query: "数据库查询",
  search_web: "网页搜索",
  web_search: "网页搜索",
  scrape_web: "网页抓取",
  web_fetch: "网页请求",
  open_url: "打开链接",
  download_file: "下载文件",
  share: "分享",
  calculator: "计算器",
  execute_python: "运行 Python",
  eval_javascript: "运行 JavaScript",
  execute_command: "执行命令",
  check_code: "代码检查",
  diff_text: "文本对比",
  workspace_read_file: "读取工作区文件",
  workspace_write_file: "写入工作区文件",
  workspace_edit_file: "编辑工作区文件",
  workspace_shell: "执行工作区命令",
  judge: "Jev 判断",
  use_skill: "使用技能",
  present_file: "展示文件",
  text_to_speech: "语音朗读",
  get_time_info: "时间信息",
  clipboard_tool: "剪贴板",
  clipboard: "剪贴板",
  ask_user: "询问用户",
  device_toolbox: "设备工具箱",
  post_notification: "发送通知",
  show_toast: "弹出提示",
  vibrate: "震动",
  phone_use: "手机操作",
  file: "文件",
  calendar_create: "新建日程",
  calendar_query: "查询日程",
  get_screen_time: "屏幕使用时间",
  life_calendar: "生活日历",
  life_memo: "生活备忘录",
  shared_reading: "共读",
  shared_music: "共听音乐",
  shared_diary: "共享日记",
  anniversary_book: "纪念日",
  read_couple_space: "查看情侣空间",
  post_couple_space: "发布情侣空间",
  comment_couple_space: "评论情侣空间",
  delete_couple_space_post: "删除情侣空间动态",
  task_create: "创建任务",
  task_get: "查看任务",
  task_list: "任务列表",
  background_task: "后台任务结果",
  bg_start: "启动后台任务",
  bg_wait: "等待后台任务",
  bg_status: "后台任务状态",
  bg_log: "后台任务日志",
  bg_result: "后台任务结果",
  bg_cancel: "取消后台任务",
  bg_list: "列出后台任务",
  task_mgmt: "管理任务",
  control_music: "控制音乐",
  launch_app: "打开应用",
  set_alarm: "设置闹钟",
  set_timer: "设置计时器",
  set_torch: "手电筒",
  set_brightness: "设置亮度",
  set_volume: "设置音量",
  set_wallpaper: "设置壁纸",
  get_battery_info: "电池信息",
  get_storage_info: "存储信息",
  get_wifi_info: "Wi-Fi 信息",
  get_location: "获取位置",
  get_audio_info: "音频信息",
  get_volume: "获取音量",
  get_brightness: "获取亮度",
  get_telephony_info: "通信信息",
  read_sensor: "读取传感器",
  list_sensors: "传感器列表",
  scan_media: "扫描媒体",
  open_file: "打开文件",
  read_sms: "读取短信",
  list_contacts: "联系人列表",
  search_contacts: "搜索联系人",
  list_call_log: "通话记录",
  settings_control: "设置控制",
  plugin_author: "编写插件",
  load_tools: "加载工具",
  schedule_proactive_message: "定时主动消息",
  chart_display: "图表展示",
  show_image: "展示图片",
  delegate_agent: "派发子任务",
  check_subagent: "查看子任务",
};

const PREFIX_NAMES: Array<[string, string]> = [
  ["file_write", "写入文件"],
  ["file_read", "读取文件"],
  ["file_list", "文件列表"],
  ["file_copy", "复制文件"],
  ["file_move", "移动文件"],
  ["file_mkdir", "新建文件夹"],
  ["file_delete", "删除文件"],
  ["file_search", "搜索文件"],
  ["workspace_", "工作区"],
  ["memory_", "记忆"],
  ["task_", "任务"],
  ["plugin_", "插件"],
];

const FILE_ACTIONS: Record<string, string> = {
  read: "读取",
  write: "写入",
  list: "列出",
  search: "搜索",
  copy: "复制",
  move: "移动",
  mkdir: "新建目录",
  delete: "删除",
  patch: "修改",
};

function substringAfter(value: string, delimiter: string): string {
  const index = value.indexOf(delimiter);
  return index === -1 ? value : value.slice(index + delimiter.length);
}

function substringAfterLast(value: string, delimiter: string): string {
  const index = value.lastIndexOf(delimiter);
  return index === -1 ? value : value.slice(index + delimiter.length);
}

function argsRecord(args: unknown): Record<string, unknown> {
  return args && typeof args === "object" && !Array.isArray(args)
    ? (args as Record<string, unknown>)
    : {};
}

function prettifyEnglish(toolName: string): string {
  const raw = toolName.startsWith("mcp__")
    ? substringAfter(substringAfter(toolName, "mcp__"), "__")
    : toolName;
  return raw
    .split("_")
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(" ") || toolName;
}

function baseName(toolName: string, language: string): string {
  if (!language.toLowerCase().startsWith("zh")) return prettifyEnglish(toolName);

  const exact = EXACT_NAMES[toolName];
  if (exact) return exact;

  if (toolName.startsWith("mcp__")) {
    const raw = substringAfter(substringAfter(toolName, "mcp__"), "__");
    if (!raw) return toolName;
    const mapped = EXACT_NAMES[raw];
    if (mapped) return mapped;
    for (const [prefix, label] of PREFIX_NAMES) {
      if (raw.startsWith(prefix)) return label;
    }
    return raw;
  }

  for (const [prefix, label] of PREFIX_NAMES) {
    if (toolName.startsWith(prefix)) return label;
  }
  return toolName;
}

/** 元工具拼上具体动作，例如「文件 · 写入」「设备工具箱 · 设置闹钟」 */
export function toolDisplayName(
  toolName: string,
  args: unknown,
  language: string,
): string {
  const base = baseName(toolName, language);
  if (!language.toLowerCase().startsWith("zh")) return base;

  const data = argsRecord(args);
  const action = typeof data.action === "string" ? data.action : undefined;
  if (action === undefined) return base;

  if (toolName === "file") {
    const label = FILE_ACTIONS[action];
    return label ? `${base} · ${label}` : base;
  }

  if (toolName === "device_toolbox") {
    if (action === "list") return `${base} · 工具列表`;
    if (action === "run" && typeof data.tool === "string") {
      const inner = data.tool;
      const label = EXACT_NAMES[inner] ?? substringAfterLast(inner, "__");
      return `${base} · ${label}`;
    }
  }
  return base;
}

/** 兼容现有 getToolTitle 的签名，未命中专用翻译时用 */
export function toolTitleFallback(
  toolName: string,
  args: unknown,
  t: TFunction,
  language: string,
): string {
  const mapped = toolDisplayName(toolName, args, language);
  return mapped === toolName ? t("tool_part.tool_call_with_name", { toolName }) : mapped;
}
