# 局域网接口对称化 · 差异清单

> 2026-12-10。以 **dsh-lan-bridge 为准**（它已定稿且被 RKH 实际调用），RKH 侧对齐。
> 桥侧不改：它跑在 DSH Host 里，改完必须重启 DSH 才生效，风险高于收益。

## 一、现状对照

| 能力 | dsh-lan-bridge（基准） | RKH 现状 | 处理 |
|---|---|---|---|
| 发消息 | `POST /api/chat` | `POST /api/messages/lan` | RKH 新增 `/api/chat`，LAN 保留兼容 |
| 订阅 | `GET /api/stream?session=&since=` | `GET /api/stream?session=&since=`（本夜新增） | 事件名对齐 |
| 历史 | `GET /api/history?session=&since=` | 无 | RKH 新增 |
| 最新会话 | `GET /api/latest` | 无 | RKH 新增 |
| 会话列表 | `GET /api/sessions?q=&limit=&offset=` | `GET /api/conversations/paged` | RKH 新增别名 |
| 轮次查询 | `GET /api/turn/<turnId>` | 无 | 暂缓（RKH 无 turn 概念） |
| 取消 | `POST /api/cancel` | 无 | 暂缓 |
| 审批/提问 | `GET /api/pending`、`POST /api/respond` | 无 | 暂缓（RKH 用的是 App 内审批 UI） |
| 认证 | `Bearer` / `X-Bridge-Password` / `?password=` | `Bearer` JWT | 保留各自，文档标注 |

## 二、发消息：`POST /api/chat`（RKH 新增）

请求体（与桥同名字段）：

```json
{
  "message": "正文",
  "session": "latest",
  "source": "dsh",
  "expect": "reply",
  "async": false
}
```

| 字段 | 说明 |
|---|---|
| `message` | 正文，必填（桥叫 `message`，RKH 的 LAN 接口叫 `text`，新接口统一 `message`） |
| `session` | `latest` 或会话 id；省略 = latest |
| `source` | 客户端来源，注入上下文用（桥同名字段） |
| `expect` | `reply`（默认，唤起一轮）/ `none`（只入库）—— 桥没有这个字段，RKH 特有 |
| `async` | 固定按「已受理」返回，RKH 本来就是异步入库 |

返回（与桥对齐）：

```json
{ "accepted": true, "session": "<id>", "turnId": "<messageId>", "stillRunning": false }
}
```

状态码：`202` 已受理（不是失败，别重试）。

## 三、订阅：`GET /api/stream?session=&since=`

事件名对齐到桥：

| 事件 | 含义 |
|---|---|
| `assistant` | assistant 正文增量（完整文本，不带 reasoning） |
| `turn_end` | 一轮结束 |
| `heartbeat` | 保活 |

每帧 `data` 是 JSON：`{"seq":N,"session":"<id>","event":"assistant","messageId":"<id>","text":"..."}`。
`seq` 全局递增，断线带 `since` 补拉（RKH 缓冲最近 200 条）。

## 四、历史：`GET /api/history?session=&since=`

```json
{ "items": [ { "from": "rkh:<id8>", "seq": 12, "role": "user", "text": "..." } ] }
```

- `from` 格式对齐桥：`rkh:<会话短 id>`。
- `seq` 用消息在会话里的顺序号（1 起）。
- `since` 只返回序号更大的。

## 五、暂缓项与理由

- `turn` / `cancel`：RKH 一轮由多个消息节点组成，没有桥那种 turnId；用 `messageId` 冒充 turnId 语义会乱。
- `pending` / `respond`：RKH 的审批/提问在 App 内 UI 完成，没有「挂起等手机」的机制；要做需要先有挂起态。

## 六、自动转后台（2026-12-10 追加）

`POST /api/chat` 同步等待的常量与触发条件：

| 项 | 值 |
|---|---|
| 同步上限 | `CHAT_SYNC_WAIT_MS = 30_000`（`web/routes/LanCompatRoutes.kt` 顶部） |
| 轮询间隔 | `CHAT_POLL_INTERVAL_MS = 250` |
| 触发条件 | 请求完成投递后，`chatService.isGenerating(session)` 持续为 true 超过 30 秒 |
| 超时返回 | `202` + `{"accepted":true,"turnId":"...","stillRunning":true,"hint":"这轮还在跑已转后台，turnId=xxx，用 bg_wait 或 bg_log 继续取"}` |
| 幂等 | 同 `idempotencyKey` 返回同一个 `turnId`，不重复投递 |

**不要把「可以开后台任务、用 wait 轮询」写进 response 正文**：那会每轮进上下文，还指望模型自觉。
只保留上面那一句固定 `hint`。

## 七、bg_wait 被用户插话打断（2026-12-10 追加）

`bg_wait` 等待时同时监听「用户发新消息」：

| 结局 | 返回 |
|---|---|
| 任务完成 | `finished=true`，「任务已结束，结果见 result。」 |
| 超时 | `finished=false`，「这次等待没等到新输出，任务还在跑；稍后再 bg_wait，或用 bg_log 看进度。」 |
| 用户插话 | `finished=false`，「用户插话了，本轮先停下等待；任务仍在后台跑，之后用 bg_wait 或 bg_log 继续取。」 |

- 插话只结束**这次等待**，不取消后台任务、也不取消整轮。
- 用户消息照常入队，本 step 结束后并入当前回合继续跑。
- 其它工具被插话终止时的占位改为 `{"status":"not_executed","message":"本轮已停下，这个工具没有执行；还需要结果的话下一轮再调用一次。"}`，不再出现 error / interrupted。

## 八、改动位置

| 文件 | 内容 |
|---|---|
| `web/routes/LanCompatRoutes.kt`（新增） | `/api/chat`、`/api/history`、`/api/latest`、`/api/sessions` |
| `web/routes/ConversationStreamRoutes.kt` | 事件名 `text` → `assistant`，补 `turn_end` |