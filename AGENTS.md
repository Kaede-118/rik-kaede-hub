# Repository Guidelines

## Project Overview

RikkaHub is a native Android LLM chat client that supports switching between different AI providers
for conversations.
Built with Jetpack Compose, Kotlin, and follows Material 3 Expressive (MD3 Expressive) design language.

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
```

- Chaquopy 需要 Python 3.12：构建前把 uv 的 3.12 目录放到 PATH 最前（`C:\Users\Kaede\AppData\Roaming\uv\python\cpython-3.12.15-windows-x86_64-none`）。
- **本地/分叉构建必须先设 `$env:HDGUARD_SKIP_CHECK='true'`**：签名口令推导的因子不可能等于 `app/build.gradle.kts` 里的 `HD_GUARD_EXPECTED_FACTOR`（那是上游密钥），不设会直接中断构建。代价是该 APK 无法解密 v2 加密插件，其余功能不受影响。
- `-Phdguard.skipCheck=true` 在 pwsh 里会被拆成两个参数，别用命令行写法。
- AGP 拒绝非 ASCII 路径，`gradle.properties` 已设 `android.overridePathCheck=true`。
- 不要用 `Select-Object -First N` 截断 gradle 输出（会提前关掉管道），需要限输出就先重定向到文件再读。
- 改了 Room 实体并完成构建后，跑 `$env:PYTHONUTF8='1'; python tools/generate_db_schema.py` 同步 schema 生成物（Windows 默认 GBK 会报 UnicodeDecodeError）。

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
