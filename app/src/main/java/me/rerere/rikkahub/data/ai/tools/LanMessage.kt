package me.rerere.rikkahub.data.ai.tools

/**
 * 局域网消息注入使用的工具名。
 *
 * 注入出去的消息是一条 TOOL 消息（形状与后台任务结果一致），
 * 但工具名不同，手机端据此渲染成专门的「局域网消息」卡片。
 */
const val LAN_MESSAGE_TOOL_NAME = "lan_message"

/** 单条局域网消息正文的长度上限，超出部分截断（卡片里会提示） */
const val LAN_MESSAGE_MAX_CHARS = 32_000
