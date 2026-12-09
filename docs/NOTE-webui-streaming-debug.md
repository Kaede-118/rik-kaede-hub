# 排查笔记 · WebUI 流式稀疏（一条回复只推两三次）

> 症状：WebUI 看起来「等半天然后整条蹦出来」，而手机端是逐字的。
> 2026-12-09 靠下面这四组计数器一次定位，根因是 SSE 订阅了 **StateFlow**（合并语义）。
> 以后再遇到类似症状，照着加回来即可，大约 5 分钟。

## 四个计数器（A / B / C / D）

按链路顺序加，每条都在「每 25 次打一行 Log」：

| 计数 | 位置 | 含义 |
|---|---|---|
| **C** | `ChatService` 里 `generationLoop.generateText(...).collect { chunk -> }` 开头 | 生成循环实际投递了多少 chunk |
| **A** | `ChatService.updateConversation()` 开头 | 会话状态被更新了多少次 |
| **D** | `ConversationSession.updateConversation()` | 赋值次数 vs `_state.value != conversation` 的变化次数 |
| **B** | `ConversationRoutes` 的 SSE 发送协程（`for (payload in outbox)` 循环内） | 真正写进 SSE 的事件数 |

代码形态：

```kotlin
// C：生成循环投递数
private var chunkCount = 0L
sseChunkCount += 1L
if (chunkCount % 25L == 0L) Log.d("ConversationSSE", "chunks received: $chunkCount")

// A：会话状态更新次数
webUpdateCount.incrementAndGet()
if (webUpdateCount.get() % 25L == 0L) Log.d("ConversationSSE", "updateConversation calls: ${webUpdateCount.get()}")

// D：赋值 vs 值变化
diagAssignCount.incrementAndGet()
if (_state.value != conversation) diagChangeCount.incrementAndGet()
if (diagAssignCount.get() % 25L == 0L) Log.d("ConversationSSE", "session assign: ${diagAssignCount.get()} changed: ${diagChangeCount.get()}")

// B：SSE 发出数
sseSentCount += 1
if (sseSentCount % 25L == 0L) Log.d("ConversationSSE", "sse events sent: $sseSentCount")
```

## 怎么读

`adb logcat -d -s ConversationSSE:D`

| 现象 | 结论 |
|---|---|
| C ≈ A ≈ D(changed) 都很大，只有 B 很小 | **丢在会话流 → SSE 这一段**（2026-12-09 就是这种） |
| C 本身就小 | 生成循环投递不足，往 provider 层查 |
| D(assign) 大、D(changed) 小 | 内容是重复赋值，没真变化 |
| B 大但客户端只收到几次 | 传输层问题（Node 客户端读 SSE 会被攒，浏览器不会） |

## 必读前提（踩过的坑）

1. **B 只有在存在 SSE 订阅者时才涨**。测试前必须先开着 WebUI 页面，否则会误判成「发出被合并」，白改一轮。
2. **`combine` 也是状态合并器**：多源在同一调度周期内只组合一次，别拿它转发事件。
3. **只订阅会话事件流不够**：`isGenerating` 不在 Conversation 里，生成结束那一帧必须靠 meta 变化补发，否则前端一直转圈。

## 已知未修：思考块折叠后仍在渲染（掉帧来源）

**现象**：WebUI 里思考块即使处于折叠状态，生成期间也会掉帧。

**原因**：`web-ui/app/components/message/chain-of-thought.tsx:228`

```tsx
style={{ gridTemplateRows: contentVisible ? "1fr" : "0fr" }}
```

折叠是靠 CSS Grid 把行高压到 `0fr` 实现的，**子元素没有卸载**。
于是 `reasoning-step-part.tsx` 里的 `<Markdown content={reasoning.reasoning} />`
在折叠状态下仍然存在，每个 chunk 都会重新解析整段思考文本。

**修法方向**（未实施，改造前先确认展开动画不掉档）：

- 折叠时直接不渲染 children（条件渲染），展开时再挂载；
- 或保留挂载但加 `content-visibility: hidden` / `visibility: hidden`，让浏览器跳过内部布局与绘制；
- 或对折叠态只保留「最近 N 行」的渲染，其余不进入 Markdown 解析。

注意：思考文本通常比正文长且更新更密，这一项的收益可能比正文的优化还大。

## 当时的结论与修法

- 根因：SSE 订阅的是 `StateFlow<Conversation>`（只保留最新值），发送稍慢就合并中间更新。
- 修法：`ConversationSession` 额外维护 `MutableSharedFlow`（`replay = 1`、buffer 1024、DROP_OLDEST），`updateConversation` 里 `tryEmit`；SSE 改订阅它，并把「生成状态/队列变化」也 merge 进来补帧。
- 效果：A=C=B=75，延迟与手机端无差别。
