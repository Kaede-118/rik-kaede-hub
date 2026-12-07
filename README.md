<div align="center">

<img src="docs/huadeng-icon.png" width="96" alt="华灯图标"/>

# RikkaHub · 华灯（Kaede 自用分支）

**个人自用 fork，不跟随上游更新**

</div>

本仓库是 Kaede 个人维护的自用分支，基线是
[MiaoWuNYA/rikkahub-sillytavern-android](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android)
的 `huadeng` 分支（截至 2026-12-07，版本 3.3.1）。

基线自带的能力——酒馆兼容、角色卡、世界书、预设、宏引擎、记忆、Jev 智能决策、插件、
语音、情侣空间等——**本文件不再介绍**，请直接看上游 README。

这里只记录一件事：**这个分支相对华灯基线改了什么。**

上游有新版本时由我手动合并，不保证同步，也不接受「跟随上游更新」类需求。

---

## 相对华灯基线改了什么

### 1. 前缀缓存：修掉两个让缓存全断的分叉点

上游本身已经做过一轮前缀稳定性优化，但被动消息（主动消息）路径仍有两个隐蔽分叉：

| 分叉点 | 处理方式 |
|---|---|
| 系统提示词里按「是否存在 `ask_user` 工具」临时拼一行 | 删掉该行，改为由工具描述承担；系统提示词不再随工具集变化 |
| 工具说明返回空字符串时仍 `appendLine()`，空行数随工具个数变化 | 说明为空就不拼接，工具段落固定 |

另外把主动消息从「剔除 HITL 工具」改成「沿用前台同一套工具、HITL 工具自动拒答」。
原本两边的 tools 段不同，前缀再一致也命中不了。

### 2. 续前缀缓存（keepalive）

设置 → 主动消息 → 会话缓存。

- 记录最后一次**真实前台请求**的完整快照（实际 `requestMessages`、`TextGenerationParams`、供应商配置）
- 按间隔用快照 + 末尾一条固定 user 消息重发，默认 90 分钟，可调 1～1440 分钟，最多续到 24 小时
- 手动测试按钮：显示本次输入/缓存/输出 token 与命中率，不改动定时
- 最近 60 条记录：命中率、间隔（含手动测试标记）
- 每条记录按「成本预估」里填的单价显示本次花费，摘要行显示本窗口累计
- **关掉开关只停调度**，快照与历史保留，重新开启可立即手动测试
- 24 小时到期只丢弃可续的前缀，历史记录继续保留
- 只有前台聊天主路径写快照；标题、翻译、记忆整理、主动消息、组聊、压缩等都不会污染它

### 3. 成本预估

设置 → 成本预估，三项单价按「元 / 百万 token」填写（缓存、输入、输出）。

- 消息气泡、统计页显示单轮成本与会话累计成本
- Web 端同步显示
- 续缓存记录复用同一套计价函数，不会出现两套口径
- 单价持久化已修复（早期版本重装后会丢，现在写在 Settings 里）

### 4. 首字延迟（TTFT）

- 用量记录逐请求保存 `ttft_ms`
- 消息只保留首步的首字时间，展示在统计行与详情里
- 助手消息时间改为 `createdAt + ttftMs`
- 统计页增加平均首字

### 5. 用量统计

- 行内统计改为**按多步累计**输入/输出，并显示总缓存命中率
- 新增「截至本条消息的上下文占用」
- 消息保存 `stepUsages`
- `database_query` 新增 `usage` 动作，可按 `message_id` / `step_index` 展开每一步

### 6. 调试：请求快照与前缀对比

入口：设置 → 关于 → **长按「版本」那行** → Debug → 快照。

- 默认关闭；关闭时不序列化、不落盘
- 开启后每次请求落盘一份，同一会话保留最近两份
- 「对比最近两份」给出：公共前缀（字符 / token）、首条分叉消息、工具差异（按名称）、
  系统提示词落段、距上一次请求的间隔
- 对比只取 wire 字段，避免本地序列化差异干扰判断
- 每份可导出为 JSON；支持多选删除

### 7. 应用内闹钟

不再拉起系统时钟 App（MIUI 会以 `Abort background activity starts` / `KeyguardLocked` 拦截）：

- `AlarmManager.setAlarmClock` + 广播 + 前台响铃服务（`USAGE_ALARM`，静音/振动也能响）
- `AlarmRingingActivity` 全屏界面，大时间、停止按钮、上滑停止
- 屏幕已解锁的后台场景由服务显式 `startActivity`，不依赖全屏通知的 heads-up
- 后台启动前检查悬浮窗权限，缺失时返回 `needs_permission` 引导授权
- `SET_ALARM` 权限名修正为 `com.android.alarm.permission.SET_ALARM`

### 8. 权限向导

安装后一次，覆盖：运行时权限、悬浮窗、精确闹钟、Android 14 全屏通知、
MIUI「锁屏显示」本地确认（该权限没有查询 API，只能引导手动开启后本地记录）。

### 9. 定时主动消息

- 新工具 `schedule_proactive_message`：参数 `trigger_at`（ISO 8601 带时区）、`reminder`、`quote`
- 存 `ScheduledProactiveStore`，精确闹钟 → 广播 → WorkManager
- 到点由模型结合提醒与原话生成，不是直接发提醒文本
- 主动消息允许使用时间 / 网页 / 记忆等工具，最大工具步数放宽到 20

### 10. 界面与 Web

- 工具显示名改为朴素中文：`file` / `device_toolbox` 显示内部动作，
  `workspace_*` / `memory_*` 逐项命名，补齐 7 个漏映射与 `phone_use`
- 去掉工具调用文案里的中二包装
- Web 端：文本附件响应补 `charset=utf-8`，预览不再乱码；用量行改为两行排版；
  自定义 CSS 增加 Discord 预设与自适应编辑框
- 设置入口迁移：主动消息、扩展管理、兼容与辅助从「华灯设置」移到设置第一页「通用设置」
- 图片选择器直进系统文件管理器

### 11. 构建

- 新增 `localRelease` 构建类型：R8 优化 + `.local` 包名，可与官方版共存
- `HDGUARD_SKIP_CHECK` 环境变量可跳过签名因子校验（本地/分叉构建必需，代价是无法解密 v2 加密插件）
- `android.overridePathCheck=true`，允许中文路径构建
- 本地签名配置放 `local.properties`，不进版本库
- `docs/HANDOFF-*.md` 本地交接笔记已 gitignore

---

## 本机构建

```powershell
# 需要 Python 3.12（Chaquopy）、JDK 21、Android SDK
$env:PATH = 'C:\Users\Kaede\AppData\Roaming\uv\python\cpython-3.12.15-windows-x86_64-none;' + $env:PATH
$env:PYTHONUTF8 = '1'
$env:HDGUARD_SKIP_CHECK = 'true'
$env:TMP = "$env:USERPROFILE\.dsh\temp\node-tmp"; $env:TEMP = $env:TMP

& '.\gradlew.bat' assembleLocalRelease --console=plain --offline

# 覆盖安装
adb install -r app\build\outputs\apk\localRelease\app-localRelease.apk
```

- 包名：`me.rerere.rikkahub.huadeng.local`
- 改了 Room 实体走两阶段构建：先 `:app:kspLocalReleaseKotlin` 导出新 schema，
  再跑 `tools/generate_db_schema.py`，最后完整构建
- 改了 `web-ui/` 必须重新完整构建并把 APK 覆盖安装，浏览器 `Ctrl+F5` 强刷

## 分支与同步策略

- 主分支：`huadeng`
- 上游：`miao` remote 指向 `MiaoWuNYA/rikkahub-sillytavern-android`
- 当前本地包含上游 `huadeng` 全部提交；上游后续更新手动合并，有冲突按本分支需求取舍
- 提交信息不带任何 AI 署名

## 致谢与许可

基线与绝大部分功能来自
[MiaoWuNYA/rikkahub-sillytavern-android](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android)，
其上游血缘见该仓库 README 与 `DIVERGENCE.md`。

许可：AGPL-3.0（见 [LICENSE](LICENSE)）。
