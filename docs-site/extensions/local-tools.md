---
title: 本地工具：AI 的设备内工具集
---

# 本地工具：AI 的设备内工具集

除[设备工具箱](/extensions/toolbox)的 30 个系统能力外，华灯内置了一整套设备端工具：文件、代码、计算、检索、任务、记忆。在**助手详情 → 本地工具**按助手勾选启用。

## 工具总表

工具调用在界面上显示简洁的中文名——`file` 显示为「文件」，`execute_python` 显示为「运行 Python」：

| 工具 | 显示名 | 说明 |
| --- | --- | --- |
| `file` | 文件 | 统一文件工具：读 / 写 / patch / 列 / 搜 / 复制 / 移动 / 建目录 / 删除 |
| `execute_command` | 执行命令 | 设备上执行 Shell 命令，返回 stdout / stderr / 退出码 |
| `execute_python` | 运行 Python | 设备内隔离的 Python 执行（Chaquopy） |
| `eval_javascript` | 运行 JavaScript | 设备内 JavaScript 执行 |
| `calculator` | 计算器 | 700+ 函数计算器（统计 / 金融 / 矩阵 / 微积分 / 物理） |
| `database_query` | 数据库查询 | 只读 SQLite 查询本机数据库 |
| `task_create` 等 | 创建任务 / 查看任务 / 任务列表 / 管理任务 | 任务列表：创建 / 查询 / 列出 / 更新，复杂多步任务 AI 会自行建单 |
| `web_fetch` | 网页请求 | 任意 URL 的 HTTP 请求（GET / POST / PUT / PATCH / DELETE） |
| `scrape_web` | 网页抓取 | 抓取网页正文 |
| `search_web` | 网页搜索 | 联网搜索（走[搜索服务](/chat/search)配置） |
| `check_code` | — | 代码检查 |
| `diff_text` | — | 文本对比 |
| `show_image` | — | 在对话中展示图片 |
| `present_file` | 展示文件 | 通过系统分享面板分享文件 |
| `clipboard` | 剪贴板 | 剪贴板读写（每次执行需审批） |
| `get_screen_time` | 屏幕使用时间 | 屏幕使用时间（限制查询范围且不输出包名） |
| `get_time_info` | 时间信息 | 当前时间与时区 |
| `ask_user` | 询问用户 | AI 主动向你提问澄清 |
| `memory_*` | 读取记忆 / 写入记忆 等 | 记忆读写，支持 `list` 与 fact / episodic 区分 |
| `conversation_search` | 搜索对话 | 按语义检索历史对话 |
| `recent_chats` | 最近对话 | 最近对话列表 |
| `read_history_message` | 读取历史消息 | 取回被[瞬态裁剪](/settings/huadeng)的历史消息原文 |
| `judge` | Jev 判断 | 询问 [Jev 判断模型](/memory/jev)是非题 / 选择题 / 打分题 |
| 情侣空间系列 | 查看情侣空间 / 发布情侣空间 / 共享日记 / 共读 / 共听音乐 / 纪念日 等 | 见[情侣空间](/companion/couple-space)与[生活空间](/companion/life-space) |

## 系统提示词装配器

工具开启较多时，**系统提示词装配器**会自动生成工具选用指南与工作守则——告诉 AI 什么场景用哪个工具、如何组合，弱模型也能把工具链用起来。

## DSML 文本工具调用兼容

部分模型或中转站不走 function calling，而是把工具调用写成正文里的标记。华灯会自动解析这类文本调用并真正执行，同时把标记从正文中清除——配合[中转站兼容](/settings/huadeng)，弱供应商也能跑工具流。

另有**工具别名映射**：模型输出的 DSML 惯用名（如 `web_search`）自动映射到实际注册名（`search_web`），调用不再因名字对不上而失败。

## 审批边界

无论[审批策略](/settings/huadeng)如何设置：剪贴板、屏幕时间、Shell 命令每次执行都需确认；文件工具的写入类操作需要确认。隐私加固细节见仓库 README。
