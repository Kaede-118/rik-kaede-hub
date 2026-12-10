package me.rerere.rikkahub.data.memory

import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.ai.prompts.buildMemoryPatch
import me.rerere.rikkahub.data.ai.prompts.buildMemoryPrompt
import me.rerere.rikkahub.data.model.MemoryFile

/**
 * 记忆注入块（写入会话历史的 system 消息）的读写。
 *
 * 设计目标：记忆正文跟着会话历史走，位置固定，从而吃满服务商的前缀缓存；
 * 而不是像以前那样每轮重新拼到请求末尾（每次都落在新位置，缓存必然失效）。
 *
 * 首次注入给整份 memory_system；之后记忆有变化时追加一条只含改动文件的补丁。
 * 已注入到哪一版，直接从历史里的记忆块反解（collectVersions），
 * 所以重启 App 也不需要额外的持久化状态。
 */
object MemoryNote {
    // 带版本号的 <file ...> 开标签；自闭合的 removed 标签不匹配（要求 > 紧跟属性）
    private val FILE_VERSION_TAG = Regex("""<file path="([^"]+)"(?: version="([^"]+)")?>""")
    private val FILE_REMOVED_TAG = Regex("""<file path="([^"]+)" removed="true"/>""")
    // 固定位置的两个文件在基础块和补丁里用的是 <profile> / <preferences>
    private val FIXED_VERSION_TAG = Regex("""<(profile|preferences) version="([^"]+)">""")
    // 取文件正文：要求开标签紧跟正文再收 </file>，自闭合标签不会误吞后面的内容
    private val FILE_BODY = Regex(
        """<file path="([^"]+)"(?: version="[^"]*")?>\n?(.*?)\n?</file>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val FIXED_BODY = Regex(
        """<(profile|preferences)(?: version="[^"]*")?>\n?(.*?)\n?</\1>""",
        RegexOption.DOT_MATCHES_ALL,
    )

    /** 历史里是否已经注入过记忆块（判断首次注入还是补丁） */
    fun hasNote(history: List<UIMessage>): Boolean = history.any { it.isMemoryNote }

    /** 窗口里是否带着记忆块：被截断或临时会话时用它决定要不要兜底注入 */
    fun hasNoteInWindow(window: List<UIMessage>): Boolean = window.any { it.isMemoryNote }

    /**
     * 从历史里还原「每个文件已经注入到哪个版本」。
     *
     * 按消息顺序累加：补丁里的 file version 覆盖旧值，removed="true" 删除对应键。
     */
    fun collectVersions(history: List<UIMessage>): Map<String, String> {
        val versions = LinkedHashMap<String, String>()
        history.forEach { message ->
            if (!message.isMemoryNote) return@forEach
            val text = message.toText()
            FIXED_VERSION_TAG.findAll(text).forEach { match ->
                versions[fixedPath(match.groupValues[1])] = match.groupValues[2]
            }
            FILE_REMOVED_TAG.findAll(text).forEach { match -> versions.remove(match.groupValues[1]) }
            FILE_VERSION_TAG.findAll(text).forEach { match ->
                versions[match.groupValues[1]] = match.groupValues[2]
            }
        }
        return versions
    }

    /**
     * 取这些路径「上一次注入时的正文」，用来算 diff。
     *
     * 只扫记忆块，且从新到旧找第一个命中：正常一轮只会有一条补丁含这个文件。
     */
    fun collectContents(history: List<UIMessage>, paths: Set<String>): Map<String, String> {
        if (paths.isEmpty()) return emptyMap()
        val found = HashMap<String, String>(paths.size)
        history.asReversed().forEach { message ->
            if (!message.isMemoryNote || found.size == paths.size) return@forEach
            val text = message.toText()
            FIXED_BODY.findAll(text).forEach { match ->
                val path = fixedPath(match.groupValues[1])
                if (path in paths && path !in found) found[path] = match.groupValues[2]
            }
            FILE_BODY.findAll(text).forEach { match ->
                val path = match.groupValues[1]
                if (path in paths && path !in found) found[path] = match.groupValues[2]
            }
        }
        return found
    }

    /**
     * 生成这一轮该写进历史的记忆块；不需要写时返回 null。
     *
     * @param memories 当前记忆库全部文件
     * @param history 会话当前的消息列表（按时间正序）
     * @param compact RAG 模式下的精简版 system 提示词
     */
    fun buildNote(
        memories: List<MemoryFile>,
        history: List<UIMessage>,
        compact: Boolean,
    ): UIMessage? {
        if (memories.isEmpty()) return null
        if (!hasNote(history)) {
            val text = buildMemoryPrompt(memories, compact)
            if (text.isBlank()) return null
            return UIMessage.system(text).copy(isMemoryNote = true)
        }
        val injected = collectVersions(history)
        val pinned = memories.filter { it.pinned }.associateBy { it.path }
        val changed = pinned.values.filter { injected[it.path] != it.version }
        val removed = injected.keys.filter { it !in pinned.keys }
        if (changed.isEmpty() && removed.isEmpty()) return null
        val previousContents = collectContents(history, changed.map { it.path }.toSet())
        val text = buildMemoryPatch(changed, removed, previousContents) ?: return null
        return UIMessage.system(text).copy(isMemoryNote = true)
    }

    private fun fixedPath(tag: String): String =
        if (tag == "profile") MemoryFile.PROFILE_PATH else MemoryFile.PREFERENCES_PATH
}
