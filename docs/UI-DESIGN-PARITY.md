# 双端 UI 设计对照（移动端 Compose ↔ WebUI React）

> 维护约定：**每次构建 APK 前先过一遍本文档**，改过的元素更新行号与差异状态，
> 并确认「需要同步到另一侧」的条目有没有漏做。行号会随代码漂移，
> 定位以符号名为准（括号里给的就是符号名）。
>
> 页面入口：移动端 `ui/pages/chat/ChatList.kt`（`fun ChatList`），WebUI `web-ui/app/routes/conversations.tsx`。

## 一致性状态说明

- **一致**：行为等价，改动需两侧同步。
- **有意差异**：平台能力不同（如系统分享面板），记录理由。
- **待同步**：一侧有、另一侧没有，属于欠账。

---

## 1. 消息气泡与左右对齐

- **设计**：用户消息贴右（气泡 + 操作条都贴着头像），助手消息贴左；三列模式下面板夹在两侧头像之间。
- **移动端**：`ChatMessage.kt`（`fun ChatMessage`，第 156 行）；三列判定 `val threeColumn`（332–342）；
  用户气泡 `is UIMessagePart.Text ->`（1072）；操作条对齐 `ChatMessageActionButtons`（`ChatMessageActions.kt` 86）。
- **WebUI**：`chat-message.tsx`（`export const ChatMessage`，1050）；左右对齐由 `alignRight` 与容器 flex 控制。
- **状态**：一致。**坑**：左滑引用容器若不给对齐参数，会把 wrapContent 的气泡顶到左上（见第 3 节）。

## 2. 回复引用条（引用卡片）

- **设计**：挂在消息的第一个正文段上方，点一下跳到原文；引用数据存在 `replyTo` 字段，不拼正文。
- **移动端**：`ChatMessageQuote.kt`（`fun ChatMessageQuote`，29）；挂载点 `ChatMessage.kt`（`content === contentSegments.firstOrNull()` 附近）。
- **WebUI**：`reply-quote.tsx`（`export function ReplyQuoteCard`，11）。
- **状态**：一致。

## 3. 左滑引用手势

- **设计**：单条正文气泡左滑露出引用图标，过阈值松手触发；**只接管向左**，向右留给抽屉。
- **移动端**：`SwipeToQuote.kt`（`fun SwipeToQuoteBox`，62），参数 `alignEnd` 决定内容贴边。
- **WebUI**：无手势（桌面以右键菜单为主）。
- **状态**：有意差异（桌面端不用左滑）。

## 4. 思考块

- **设计**：
  1. 折叠态两行：`思考 · N 秒` + 一行预览；首行停 2 秒，之后每 0.5 秒推进一行，思考结束回到第一行。
  2. **宽度按所在容器判**：夹在工具流批次里 → 恒全宽；独立成块 → 思考进行中全宽、结束后半宽；展开一律全宽。
  3. 卡片本身恒全宽，半宽只由思考块自己决定（卡片再收一半会变成「半屏的半屏」）。
- **移动端**：`ChatMessageReasoning.kt`（`fun ChainOfThoughtScope.ChatMessageReasoningStep`，207）；
  宽度公式 `val fullWidth =`（258）；预览推进 `LaunchedEffect(loading, reasoning.createdAt)`（235）。
  批次卡片宽度 `MessageToolsSummary`（`ChatMessage.kt` 839）。
- **WebUI**：`reasoning-step-part.tsx`（`export function ReasoningStepPart`，42，参数 `inToolStream`；
  宽度 `const fullWidth =`）；批次容器 `message-part.tsx`（`export const MessageParts`，116）与
  `message-tools-row.tsx`（`export function MessageToolsRow`，69）。
- **状态**：一致（2026-12-10 补齐）。**决定**：WebUI 原来用 `w-fit` 自适应宽度，现按移动端改成
  硬性的 `w-1/2` / `w-full`；卡片本身不再自适应收缩。

## 5. 工具条

- **设计**：运行中就地展开输入/输出双容器；折叠时机「至少 2 秒 + 下一步开始或本轮结束」；标题优先读 `input.title` 并单行截断；点击开浮窗看完整详情。
- **移动端**：`ChatMessageTools.kt`（`ChatMessageToolStep`，229）。
- **WebUI**：`tool-part.tsx`（`export function ToolPart`，488）；原位预览在同文件 `inputPreview` / `outputPreview`。
- **状态**：**基本一致**，差异：WebUI 折叠时机由「步骤展开状态」控制，没有「至少 2 秒」的延迟判定。
- **bg_* 标题字段**：`bg_start` / `bg_wait` 都用 `title`（`note` 与 `title` 语义重复，2026-12-11 合并）；
  标题优先 `title`、旧记录回退 `note`。**note 不再单独生成正文气泡**（两端都曾额外拼一段文本，会排到工具容器外）。
- **注入内容的身份**：后台任务结果与局域网消息在历史里都是一条工具条气泡（界面可见），但组装请求时由
  `GenerationLoop.withInjectedToolText()` 统一转成 **SYSTEM** 文本——孤立 `role=tool` 没有 `tool_call_id`，
  中转站会当空结果，模型还会误以为用户发了空消息。正文各带身份头（「【系统事件】」/「【来自 DSH 的小结推送】来源：…」）。

## 6. 链式思考批次容器

- **设计**：一批连续工具调用压成一行摘要，点开看每一步；生成中默认展开。
- **移动端**：`ChainOfThought.kt`（`fun ChainOfThought`，287 起，多个重载）。
- **WebUI**：`chain-of-thought.tsx`（`function ChainOfThought`，43；步骤 `ChainOfThoughtStepContent`，144）。
- **状态**：一致（折叠时都**不挂载**内容，避免流式期间白白重渲染）。

## 7. 消息操作条

- **设计**：复制 / 编辑 / 重新生成 / 更多 / 时间；生成中只留「编辑」；注入型工具消息只留「复制 + 更多」。
- **移动端**：`ChatMessageActions.kt`（`fun ColumnScope.ChatMessageActionButtons`，86），参数 `alignEnd`。
- **WebUI**：`chat-message.tsx` 操作行 + `DropdownMenuContent`（509 起）。
- **状态**：**待同步** —— WebUI 没有独立的「仅编辑」生成中态。

## 8. 长按 / 右键 / 更多菜单项

- **设计**：引用、复制、编辑、重新生成、删除、创建分叉、收藏、翻译、多选、选择并复制、分享。
- **移动端**：`ChatMessageActionsSheet`（`ChatMessageActions.kt` 内）。
- **WebUI**：`chat-message.tsx` 的 `DropdownMenuContent`（509 起）：已导出 Markdown、创建分叉、删除、选择并复制、分享。
- **状态**：**待同步** —— WebUI 缺「多选」「收藏」「翻译」；后两项后端还没有接口。

## 9. 用量行（nerd line）

- **设计**：
  1. 显示上下文、累计 in、累计 out、缓存量与命中率、单轮成本、首字、速度、总耗时；**不显示**单步耗时（仍落库）、不显示上下文占比。
  2. **token 数字统一口径**（两侧共用，必须同步改）：
     - <1000 → 整数，不带 K、不带小数（`856`）
     - 1000 ~ 999,999 → `x.xK`，固定一位小数（`12.3K`）
     - ≥1,000,000 → `x.xM`，固定一位小数（`1.2M`）
     - **再往上不换单位**：不写 G／B，超过 1000M 也照旧 `1250.0M`
     整行多种形态并存时也按这套走，例如 `1.2K in / 856 out`。
- **移动端**：格式函数 `StringUtils.kt`（`fun Int.formatTokens`）；
  用量行 `ChatMessageNerdLine.kt`（`fun ChatMessageNerdLine`，87）。
- **WebUI**：格式函数 `web-ui/app/lib/format.ts`（`formatTokens`）；
  用量行 `chat-message.tsx`（`ChatMessageNerdLineRow`，676 / 1482），内部 `formatNumber` 已改为走 `formatTokens`。
- **状态**：一致（2026-12-10 统一）。**改一处必须同时改另一处**，两端注释里已互相指路。

## 10. 局域网消息卡

- **设计**：卡片最多显示几行，点「查看全文」开**居中浮窗**，不在窗口内展开。
- **移动端**：`ChatMessageLanMessage.kt`（`fun ChatMessageLanMessage`，64）。
- **WebUI**：`lan-message-card.tsx`（`export function LanMessageCard`，41）。
- **状态**：一致（两侧都走浮窗）。

## 11. 桥连接通断提示

- **设计**：30 秒探活窗口、连续 2 次失败才判定断开、只在翻转时提示、恢复时带上中断时长、恢复后整份重拉。
- **移动端**：无（手机是服务端，不主动连）。
- **WebUI**：`bridge-status-banner.tsx`（`export function BridgeStatusBanner`，63）；接入点 `conversations.tsx` 的 SSE `useEffect`。
- **状态**：有意差异（单向能力）。

## 12. 文件中转站

- **设计**：聊天窗样式（早的在上、最新在下），左右气泡区分手机/电脑；文字走文本气泡、图片走缩略图、其它文件走文件卡；
  图片点开全屏查看器（屏幕等宽、单击退出、双击 2x、长图顶端对齐）；失败记录可重传。
- **移动端**：`ui/pages/inbox/InboxPage.kt`（`fun InboxPage`），气泡复用聊天页 `ChatMessage`；
  记录 `data/transfer/TransferStore.kt`，落盘 `data/transfer/TransferStorage.kt`；
  图片查看器 `ui/components/ui/ZoomableImagePage.kt`（与聊天页共用同一份）。
- **电脑端（桌面中转站页）**：`tools/lanbridge/ui.html`（气泡列表 + 图片缩略图 + 灯箱）；
  缩略图/原图由 `tools/lanbridge/peer.py` 的 `GET /api/file?name=` 提供（只读接收目录，带穿越校验与 1 小时缓存）。
- **头像**：两端都分左右两侧并带头像。手机端用户侧用用户头像，电脑侧用 `LocalAssistantAvatarOverride`
  注入的黑白电脑图标（不改聊天窗原有头像判定：不 provide 时行为与之前完全一致）；
  电脑端网页两侧分别是 📱 / 🖥️，同样压成黑白。
- **输入栏**：手机端两行 —— 上行输入框 + 发送，下行拍照 / 图片 / 文件三个入口（入口放下方，单手打字不误触）。
- **文本复制**：两端文本气泡下方都有「复制」按钮（手机还多一个长按菜单项）；文件记录的复制语义是复制路径。
- **右键操作（电脑端特有）**：接管浏览器默认菜单，给「复制 / 多选 / 打开文件夹 / 另存为… / 删除」；
  图片点一下直接用系统看图器打开；删除走回收站。手机端对应能力在长按菜单里。
- **媒体库**：手机端落盘后调 `MediaScannerConnection` 登记，相册可见；电脑端文件本就在下载目录，无需登记。
- **状态**：基本一致。差异：电脑端灯箱只支持单击/Esc 关闭（没有双击缩放与保存按钮）；
  电脑端页面还没有手机长按菜单里的「打开 / 打开文件夹 / 删除」。
  查看器两侧共用「不依赖宽高比」的自适应高度（2026-12-10 修：以前首开要先等比例信号，会无限转圈）。

## 13. 消息分支切换

- **设计**：消息上方左右箭头切换分支，显示当前分支序号。
- **移动端**：`ChatMessage.kt` 分支切换区（`onSelectBranch`）。
- **WebUI**：`chat-message.tsx` 的 `handleSwitchBranch` + 上一/下一分支按钮。
- **状态**：一致。

---

## 待办（按本文档推出来的欠账）

1. WebUI 菜单补「多选」「收藏」「翻译」（第 8 节）—— 收藏/翻译需后端接口。
2. WebUI 生成中的「仅编辑」操作条（第 7 节）。
3. App 内嵌 WebUI 的中转站页面（第 12 节）—— 电脑端的独立界面已有，内嵌 WebUI 仍缺。
   电脑端页面还欠「打开 / 打开文件夹 / 删除」三项操作。
4. WebUI 缺「三列气泡」等移动端排版开关（第 1 节）—— 属有意差异，桌面端不引入。
