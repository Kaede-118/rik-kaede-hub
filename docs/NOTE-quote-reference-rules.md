# 引用（quote）规则 · 写死版

> 2026-12-10 定稿。以后改解析逻辑前先读这份，别各写各的。

## 一条回复能带几个引用

- **一个**。`UIMessage.replyTo` 是单值，只认正文里**第一个**有效标记，后面的直接丢弃。
- `[[quote:-1,-2,-3]]` 这种逗号写法**不支持**，按普通文本渲染。

## 标记写法与优先级

1. `[[quote:开头几个字]]`（**推荐**）：按文本匹配。归一化（剥 `[emoji:xxx]`、压空白、小写）后，在历史里找**包含**该片段的最后一条。
2. `[[quote:-N]]`（兜底）：按位置匹配，整条消息，摘要取第一段正文，见下。
3. `[[quote:-N:M]]`（**细化到 part**）：往前第 N 条消息的**第 M 个正文气泡**（M 从 1 数，只数正文，不算 reasoning/工具）。摘要写进 `ReplyRef.preview`，`partIndex` 存该气泡在 `parts` 里的下标。
4. 模型直接抄上下文里的 `[引用的消息 · 角色] … [/引用的消息]` 块：按块内摘要前 20 字回找。

## `-N` 的计数规则（写死）

- 基数是 `conversation.currentMessages`，**按数组倒序**。
- `-1` = 当前这条回复紧邻的前一条，**不含当前这条本身**。
- **所有 role 都占一条**：user / assistant / 注入的 `role=TOOL`（lan_message）**都算**。
- 正数（`[[quote:2]]`）按同一规则当 `-2` 处理。

## 为什么不让数字做主

实测模型对「往回第几条」和数组实际下标经常差一格（工具步、注入消息会让计数偏移）；
所以文本匹配优先、位置只兜底。

## 引用块在上下文里的形态

- 拼在「被引用的那条消息」正文前：`[引用的消息 · 角色]` + 摘要（压空白、剥 emoji，最多 200 字）+ `[/引用的消息]`。
- **不写位置号**（原来的「往前第 N 条」已移除，避免误导模型）。
- 只在拼请求时生成，不改库。

## 落库

- 正文里的标记/块会被删掉，另存 `replyTo(messageId, preview, role, seq, partIndex)`。
- `partIndex` 为 `null` 表示整条消息（老数据），回显取第一段正文；非 null 表示该消息里第几个 part（含 reasoning 的完整下标）。
- preview 规则：剥 `[emoji:xxx]`、换行与连续空白压成一个空格、截断 40 字（`utils/QuotePreview.kt`）。
- 代码块 / 行内代码里的标记视为示例：不解析、不删除。

## 相关代码

| 位置 | 职责 |
|---|---|
| `service/ChatService.kt` `applyAiQuoteMarker` / `findAiQuoteMarker` | 解析标记、生成 replyTo |
| `data/ai/GenerationLoop.kt` `withQuoteBlocks` | 拼请求时的引用块 |
| `utils/QuotePreview.kt` `toQuotePreview` | 预览文本 |
| `ui/components/message/ChatMessageQuote.kt` | 手机端卡片 |
| `web-ui/app/components/message/reply-quote.tsx` | WebUI 卡片 |