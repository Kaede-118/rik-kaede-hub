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

## 已修：思考块折叠后仍在渲染（掉帧来源）

**现象**：WebUI 里思考块即使处于折叠状态，生成期间也会掉帧。

**原因**：`web-ui/app/components/message/chain-of-thought.tsx`
原来折叠只靠 CSS Grid 把行高压到 `0fr`，**子元素没有卸载**：

```tsx
style={{ gridTemplateRows: contentVisible ? "1fr" : "0fr" }}
```

于是 `reasoning-step-part.tsx` 里的 `<Markdown content={reasoning.reasoning} />`
在折叠状态下仍然存在，每个 chunk 都会重新解析整段思考文本。

**修法（2026-12-10 已实施）**：折叠时条件渲染，彻底不挂载 children：

```tsx
{contentVisible && <div className="px-1 pb-2 pt-1">{children}</div>}
```

代价：展开时少一截高度动画（内容直接出现），换掉持续掉帧。

### 修完暴露的两个连带问题（同日一并修掉）

**a. 生成中收起收不干净，底部还留一条在滚**

`onExpandedChange` 在 `loading` 时只把状态降到 `Preview`（96px 滚动预览），从不降到 `Collapsed`；
更麻烦的是自动预览那段 effect 的依赖列里有 `reasoning.reasoning`，**每个 chunk 都会重跑**，
用户刚收起就被重新拉回 `Preview`。

修法：生成中收起直接进 `Collapsed`；加 `userCollapsedRef` 记住「本次生成里用户主动收过」，
effect 见到这个标记就不再自动升预览，生成结束（`loading` 变 false）才清标记。
下一轮生成会恢复自动预览，不影响原有体验。

**b. 展开呈「向上展开」，上方内容被推走**

根因不在思考块，在滚动容器 `web-ui/app/components/extended/conversation.tsx`：
`ResizeObserver` 只要发现内容变高、且用户还在底部，就 `element.scrollTop = element.scrollHeight`。
思考块正好在底部附近，一展开高度增加，视口被拖到最底 → 看起来内容往上冒。

修法：`ConversationScrollContext` 新增 `holdScroll()`，点击展开/收起时开一个 **320ms 静默窗口**，
窗口内的高度增长不触发贴底，内容才会朝下铺开、把下方元素顶下去。
`chain-of-thought.tsx`（组级 + 步骤级两个按钮）和旧的 `reasoning-part.tsx` 都已接上。

⚠️ 这是时间窗而非因果标记：320ms 内若真来了新 chunk，会少贴底一次，下一帧自动恢复，可接受。
若日后要更精确，可改成「记录展开前后的 scrollHeight 差值，一次性抵消」。

## 当时的结论与修法

- 根因：SSE 订阅的是 `StateFlow<Conversation>`（只保留最新值），发送稍慢就合并中间更新。
- 修法：`ConversationSession` 额外维护 `MutableSharedFlow`（`replay = 1`、buffer 1024、DROP_OLDEST），`updateConversation` 里 `tryEmit`；SSE 改订阅它，并把「生成状态/队列变化」也 merge 进来补帧。
- 效果：A=C=B=75，延迟与手机端无差别。
