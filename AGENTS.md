# Repository Guidelines

## Project Overview

RikkaHub is a native Android LLM chat client that supports switching between different AI providers
for conversations.
Built with Jetpack Compose, Kotlin, and follows Material 3 Expressive (MD3 Expressive) design language.

## 交接文件（每个新窗口先读）

**开工前先读 `docs/HANDOFF-*.md` 中最新的一份**（按文件名日期排序），了解上一窗口做了什么、当前卡在哪、下一步是什么，再开始动手。交接文件被 `.gitignore` 忽略，只存在于本机，不进版本控制。

阶段性任务收尾时新建 `docs/HANDOFF-<YYYYMMDD>-<主题>.md`，至少写：一句话现状、分支与提交、已完成、关键决策 / 坑、遗留项、验证方法。按日期新增，不要覆盖旧交接。

## 双端 UI 设计对照（每次构建 APK 必做）

**每次构建 APK 前后都要过一遍 `docs/UI-DESIGN-PARITY.md`**：这份文档按「设计意图 / 移动端位置 / WebUI 位置 / 一致性状态」
逐条对照两端的同名 UI 元素。构建前更新改动过的条目与行号，并检查有没有「一侧改了、另一侧没跟上」的元素；
发现欠账就补，补不了就写进文档的待办里。

- 两端同源逻辑（格式化、折叠时机、宽度规则、菜单项）必须**同时改**，不能只改一边；文档里标注了互相指路的位置。
- 有意差异（如桌面端不做左滑手势、手机端不做桥通断提示）要写清理由，避免下次被当成漏改。

## 更新日志推送（RKH）

构建并安装完、且有用户可见改动时，用 `POST /api/messages/lan` 把更新日志推一份到手机最新会话。
**`expect` 默认用 `reply`**（唤起一轮回复，方便手机那边就着日志追问细节）；只有明确要「只入库、不打扰」时才用 `none`。
正文首行固定 `【来自 DSH 的小结推送】`，第二行写来源（会话 id 前 8 位 · 会话标题）。

## Design Language

The UI follows Material 3 Expressive. New and reworked screens should match it rather than the older baseline
Material 3 look (cards with dividers, plain forms).

- The app theme is `MaterialExpressiveTheme` (app/src/main/java/me/rerere/rikkahub/ui/theme/Theme.kt); prefer the
  expressive variants of components, shapes (`MaterialShapes`), emphasized typography (e.g. `titleSmallEmphasized`)
  and motion from `androidx.compose.material3` over hand-rolled equivalents.
- Settings-style and form pages use segmented groups via `CardGroup` (
  app/src/main/java/me/rerere/rikkahub/ui/components/ui/CardGroup.kt) instead of a card with dividers.
- Favor larger corner radii, filled/tonal containers, and whole-row click targets.

## Build, Test, and Development Commands

```bash
./gradlew assembleDebug          # 构建 Debug APK
./gradlew test                   # 运行所有模块的 JVM 单元测试
./gradlew lint                   # 运行 Android Lint
python3 tools/generate_db_schema.py --check   # 校验 AppDatabaseSchema.kt / AppDatabaseLegacyMigrations.kt 与 schema JSON 一致
python3 tools/verify_db_migrations.py         # 用 sqlite3 验证任意旧版本都能升到最新版
./gradlew spotlessApply          # 用 ktlint 格式化相对 origin/master 改动过的 Kotlin 文件
./gradlew spotlessCheck          # 只检查格式不改文件
```

### 本地构建与安装（日常自用包）

> **未经小枫明确同意，不要自行运行构建或安装。** 构建会长时间占用 CPU/内存，他在打游戏时会被拖卡；改完代码先汇报，等他说「构建 / 装一下」再动手。

日常用的是 `localRelease` 变体：`applicationId = me.rerere.rikkahub.huadeng.local`，带 R8 与本地 release 签名，可与官方包 `me.rerere.rikkahub.huadeng` 共存。设备上还装着旧版 `me.rerere.rikkahub`，别装错包。

```powershell
# 构建（签名读 local.properties 里的 storeFile / storePassword / keyAlias / keyPassword）
.\gradlew assembleLocalRelease

# 只是快速验证、不重新构建内嵌 WebUI 时
.\gradlew assembleLocalRelease -x :web:buildWebUi

# 安装（覆盖更新，静默）
adb install -r app\build\outputs\apk\localRelease\app-localRelease.apk

# 装完必须拉起 App：覆盖安装会杀掉进程，内嵌的 Web 服务（8080）随之断开，
# 之后所有走 Web API 的操作（推送消息、下发配置、查设置）都会连接失败。
adb shell monkey -p me.rerere.rikkahub.huadeng.local -c android.intent.category.LAUNCHER 1
```

- **`adb install` 之后必须顺手拉起 App**（见上面命令）：覆盖安装会杀进程，手机上的 Ktor 服务（8080）跟着停，不拉起就会一直连不上。拉起后等约 10 秒再访问 8080 验证；`curl` 返回 HTTP 000 基本就是 App 没起来。

- Chaquopy 需要 Python 3.12：构建前把 uv 的 3.12 目录放到 PATH 最前（`C:\Users\Kaede\AppData\Roaming\uv\python\cpython-3.12.15-windows-x86_64-none`）。
- **本地/分叉构建必须先设 `$env:HDGUARD_SKIP_CHECK='true'`**：签名口令推导的因子不可能等于 `app/build.gradle.kts` 里的 `HD_GUARD_EXPECTED_FACTOR`（那是上游密钥），不设会直接中断构建。代价是该 APK 无法解密 v2 加密插件，其余功能不受影响。
- `-Phdguard.skipCheck=true` 在 pwsh 里会被拆成两个参数，别用命令行写法。
- AGP 拒绝非 ASCII 路径，`gradle.properties` 已设 `android.overridePathCheck=true`。
- **构建必须把 java 进程降优先级，别把小枫的电脑卡死**：构建用后台任务启动，启动后立刻把所有 `java` 进程（gradle daemon / kotlin daemon / R8）设为 `BelowNormal` —— 空闲时仍全速，他前台打游戏或看视频时会自动让路。线程数不用限制，并行编译更快。

  ```powershell
  # 构建前后各跑一次：构建前降常驻 daemon，构建开始几秒后再降一次新起的子进程
  Get-Process -Name java -ErrorAction SilentlyContinue | ForEach-Object { try { $_.PriorityClass = 'BelowNormal' } catch {} }
  ```

- **构建结束顺手停掉守护进程**：`gradlew --stop` 会带走 Gradle daemon；Kotlin 编译守护（`kotlin-build-tools`，CPU 0 但常吃 500MB）若还在，直接 `Stop-Process` 掉。实测一次完整构建后两者合计常驻 7GB 上下，小枫会明显感到卡。

- 不要用 `Select-Object -First N` 截断 gradle 输出（会提前关掉管道），需要限输出就先重定向到文件再读。
- WebUI 构建报 `remove ...\Temp\esbuild-...: Access is denied` 时，把 `$env:TMP` / `$env:TEMP` 指到 `%USERPROFILE%\.dsh\temp\node-tmp` 再构建（esbuild 临时文件被占用或被权限拦）。
- 改了 Room 实体（加表/列、升版本）时按两阶段构建：① `.gradlew :app:kspLocalReleaseKotlin` 让 Room 导出新 `app/schemas/.../<版本>.json`；② `$env:PYTHONUTF8='1'; python tools/generate_db_schema.py` 更新 `AppDatabaseSchema.kt` / identity hash；③ 再完整 `assembleLocalRelease`。顺序反了的话，迁移里的结构收敛会按旧 schema 把新列删掉，启动即 schema 校验失败。

## 应用内闹钟与 MIUI 限制（2026-12 踩坑笔记）

- **不要用系统时钟的 SET_ALARM 作为后台闹钟**：MIUI 会以 `Abort background activity starts` / `KeyguardLocked` 拦截时钟 Activity；补 `EXTRA_SKIP_UI`、<queries>、悬浮窗都无效，只有 App 前台+亮屏时可用。正确做法是 `AlarmManager.setAlarmClock` + 广播 + 前台服务响铃（`AlarmRingingService`），不启动时钟 Activity。
- **全屏通知只在锁屏时自动全屏**：屏幕已解锁的后台场景，`setFullScreenIntent` 通常只给 heads-up；要像 `[JUMP]` 一样显式 `startActivity` 拉 `AlarmRingingActivity`。
- **MIUI「锁屏显示」是独立权限**：不属于 Android 的 `USE_FULL_SCREEN_INTENT`，也没有可靠查询 API；只能在权限向导里引导用户去「应用权限 → 其他权限」手动开，并让用户点「已经开了」做本地确认。
- **响铃走 `USAGE_ALARM`**：静音/振动模式不会静音闹钟；勿扰「完全静音」仍可能拦截，第三方不能硬绕。闹钟音量为 0 也不会响。
- **权限向导里的特殊权限不能运行时申请**：`SCHEDULE_EXACT_ALARM`、`USE_FULL_SCREEN_INTENT`（Android 14+）、MIUI 锁屏显示都只能跳设置页；`SET_ALARM` 是 normal 权限，安装时自动授予，不要试图运行时申请。
- **WebUI 工具名需要单独映射**：后端没有把显示名下发，`web-ui/app/lib/tool-display-names.ts` 与 `ToolDisplayNames.kt` 保持同一套；`file`/`device_toolbox` 要读参数拼内层动作。
- **WebUI 复制按钮**：`buildCopyText` 过滤 `reasoning` part，避免把思维链复制出去。
- **WebUI 是 APK 内嵌静态资源**：改 `web-ui/` 后必须重新 `assembleLocalRelease` 并覆盖安装，浏览器还要 `Ctrl+F5` 强刷。
- 构建/安装前仍须经小枫明确同意；Room 实体改动走两阶段构建（见上）。


## 后台任务（bg_*，手机端与 DSH 两端都有）

**写文档、做设计时不要假设「只有 DSH 有后台任务」**：本仓库手机端自己就有一套，与 DSH 的 job 工具一一对齐，
命名和行为要保持两边能对上。

| 工具 | 作用 |
|---|---|
| bg_start | 派活，立即返回 id。type=shell 走 `sh -c`；type=agent 交给子代理跑一次完整生成 |
| bg_wait | 最多等一小段时间，超时先干别的再回来等 |
| bg_status | 查状态 |
| bg_log | 读运行日志 |
| bg_result | 取完整结果 |
| bg_cancel | 取消 |
| bg_list | 列出本会话的后台任务 |

- 实现在 `app/src/main/java/me/rerere/rikkahub/data/ai/tools/BackgroundTaskTools.kt`（工具定义）与
  `data/ai/tasks/BackgroundTaskManager.kt`（调度）；聊天页有 `ui/pages/chat/BackgroundTaskIndicator.kt` 指示器。
- 任务跑完会自动注入本会话并继续生成；注入内容必须带**身份标记**（说明这是后台任务结果，不是用户发言），
  完整输出走 `bg_result` 取——这条对 DSH 侧同样适用。

## Module Structure

- **app**: Main application module with UI, ViewModels, and core logic
- **ai**: AI SDK abstraction layer for different providers (OpenAI, Google, Anthropic)
- **common**: Common utilities and extensions
- **document**: Document parsing module for handling PDF, DOCX, PPTX, and EPUB files
- **highlight**: Code syntax highlighting implementation
- **material3**: Material color utility extensions used by the app UI
- **mediagen**: Media generation provider abstraction (image/video) used by the media creation feature
- **oauth**: OAuth authorization helpers (loopback callback server, launcher, foreground service)
- **ui**: Reusable Compose UI components that do not depend on app logic
- **search**: Search functionality SDK for multiple providers (Exa, Tavily, Zhipu, Bing, Brave, SearXNG, and others)
- **speech**: Speech module for TTS and ASR implementations
- **web**: Embedded web server module that provides Ktor server startup function and hosts static frontend build files (
  built from web-ui/ React project)
- **workspace**: Sandboxed per-workspace file system and shell execution environment exposed to the AI as tools.

## Concepts

- **Assistant**: An assistant configuration with system prompts, model parameters, and conversation isolation. Each
  assistant maintains its own settings including temperature, context size, custom headers, tools, memory options, regex
  transformations, and prompt injections (mode/lorebook). Assistants provide isolated chat environments with specific
  behaviors and capabilities. (app/src/main/java/me/rerere/rikkahub/data/model/Assistant.kt)

- **Conversation**: A persistent conversation thread between the user and an assistant. Each conversation maintains a
  list of MessageNodes in a tree structure to support message branching, along with metadata like title, creation time,
  update time, pin status, chat suggestions, optional conversation-level system prompt, and prompt injection bindings.
  Once a conversation is persisted it also holds a `ConversationConfig` snapshot (chat model, reasoning level, search,
  MCP servers, workspace, skills) taken from the assistant; from then on chat-page changes to those settings stay on
  the conversation, and code should read them through `Settings.getAssistantOf(conversation)` /
  `Settings.getChatModelOf(conversation)` instead of the assistant directly. Once loaded, the in-memory
  `ConversationSession` is the single source of truth: change a conversation through `ChatService` (which applies
  `session.update { latest -> ... }` and then `flush()`), never by saving a whole `Conversation` snapshot or one read
  back from the database; deleting also goes through `ChatService` so a running generation cannot re-insert it. (
  app/src/main/java/me/rerere/rikkahub/data/model/Conversation.kt,
  app/src/main/java/me/rerere/rikkahub/data/model/ConversationConfig.kt,
  app/src/main/java/me/rerere/rikkahub/service/ConversationSession.kt)

- **UIMessage**: A platform-agnostic message abstraction that encapsulates chat messages with different types of content
  parts (text, images, documents, reasoning, tool calls/results, etc.). Each message has a role (USER, ASSISTANT,
  SYSTEM, TOOL), creation timestamp, model ID, token usage information, and optional annotations. UIMessages support
  streaming updates through chunk merging. (ai/src/main/java/me/rerere/ai/ui/Message.kt)

- **MessageNode**: A container holding one or more UIMessages to implement message branching functionality. Each node
  maintains a list of alternative messages and tracks which message is currently selected (selectIndex). This enables
  users to regenerate responses and switch between different conversation branches, creating a tree-like conversation
  structure. (app/src/main/java/me/rerere/rikkahub/data/model/Conversation.kt)

- **Frontend Card Mode (华灯兼容模式)**: A single per-message rendering path, no whole-page WebView. The
  message list stays native Compose; a message containing an HTML card gets a WebView embedded in that bubble,
  mounted through a serial scheduler and a bounded LRU pool (`ui/components/richtext/PanelLoadScheduler.kt`,
  `PanelWebViewPool.kt`) so only one panel loads at a time. The card talks to the app through the TavernHelper
  bridge (`CardHostShim.kt` injected script → `CardHostBridge.kt` `@JavascriptInterface`), covering slash
  commands, message read/write, variables/MVU and panel form events. `FrontendCardMode` is assistant-level and has
  two values only: `COMPAT` (render cards, the default) and `NATIVE` (text only); legacy `AUTO/ALWAYS/TAVERN`
  deserialize to `COMPAT` and `NEVER` to `NATIVE` via `FrontendCardModeSerializer`. Tavern-compatible helpers
  live under `data/st/` (macro, regex, script, preset, import, extensions, runtime) with their JS runtime bundled at
  `app/src/main/assets/st-runtime/`. Text reaching a card is always already processed by the native pipeline
  (regex, macros, context assembly). (
  app/src/main/java/me/rerere/rikkahub/ui/components/richtext/,
  app/src/main/java/me/rerere/rikkahub/data/model/Assistant.kt,
  app/src/main/java/me/rerere/rikkahub/data/st/)

- **Message Transformer**: A pipeline mechanism for transforming messages before sending to AI providers (
  InputMessageTransformer) or after receiving responses (OutputMessageTransformer). Transformers can modify message
  content, add metadata, apply templates, handle special tags, convert formats, and perform OCR. Common transformers
  include:
  - TemplateTransformer: Apply Pebble templates to user messages with variables like time/date
  - ThinkTagTransformer: Extract `<think>` tags and convert to reasoning parts
  - RegexOutputTransformer: Apply regex replacements to assistant responses
  - DocumentAsPromptTransformer: Convert document attachments to text prompts
  - Base64ImageToLocalFileTransformer: Convert base64 images to local file references
  - OcrTransformer: Perform OCR on images to extract text

  Output transformers support `visualTransform()` for UI display during streaming and `onGenerationFinish()` for final
  processing after generation completes.
  (app/src/main/java/me/rerere/rikkahub/data/ai/transformers/Transformer.kt)

## Internationalization

- String resources are usually located in `app/src/main/res/values*/strings.xml`; feature modules such as `search`
  may also maintain their own `values*/strings.xml`
- Use `stringResource(R.string.key_name)` in Compose
- Page-specific strings should use page prefix (e.g., `setting_page_`)
- If the user does not explicitly request localization, prioritize implementing functionality without considering
  localization. (e.g `Text("Hello world")`)
- For `locale-tui` operations, use the `locale-tui-localization` skill.
