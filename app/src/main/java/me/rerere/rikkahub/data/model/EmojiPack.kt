package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable

/**
 * 表情包条目。
 *
 * 图片本体存在应用私有目录 `filesDir/emoji/`，设置里只保存这份元数据，
 * 这样加表情不必碰 Room、也不会触发数据库迁移。
 *
 * @param name      占位符里用的名字（正文写作 `[emoji:名字]`）
 * @param fileName  emoji 目录下的文件名（与显示名解耦，改名不会丢图）
 * @param mimeType  图片 MIME，两端渲染时据此决定能否直接显示
 * @param addedAt   添加时间（毫秒），面板按它排序
 */
@Serializable
data class EmojiEntry(
    val name: String,
    val fileName: String,
    val mimeType: String = "image/png",
    val addedAt: Long = 0L,
)

/** 正文按表情占位符切出来的一段 */
sealed interface EmojiSegment {
    /** 普通正文 */
    data class Text(val text: String) : EmojiSegment

    /** 表情占位符 */
    data class Emoji(val name: String) : EmojiSegment
}

/**
 * 表情占位符的语法与解析。
 *
 * 正文里写作 `[emoji:名字]`，名字限 1~32 个字符、不含方括号和换行，
 * 这样不会和 Markdown 链接、嵌套括号的写法打架。
 */
object EmojiPlaceholder {
    /**
     * 扫描单元：围栏代码块 / 行内代码 / 占位符。
     *
     * 代码段必须整体跳过——模型常在代码里讲解占位符语法，不能渲染成图片。
     */
    private val tokenPattern = Regex(
        "```[\\s\\S]*?```|`[^`\\n]*`|\\[emoji:([^\\[\\]\\n]{1,32})\\]"
    )

    /** 生成一个占位符 */
    fun placeholder(name: String): String = "[emoji:$name]"

    /** 正文里是否含表情占位符 */
    fun contains(text: String): Boolean = tokenPattern.containsMatchIn(text)

    /**
     * 把正文切成「文本 / 表情」交替的段。
     *
     * @param knownNames 已知表情名集合：不在集合里的占位符原样保留为文本，
     *                   这样「没定义的表情」不会把一条消息硬拆成多段。
     */
    fun parse(text: String, knownNames: Set<String> = emptySet()): List<EmojiSegment> {
        if (text.isEmpty()) return emptyList()
        val result = mutableListOf<EmojiSegment>()
        var last = 0
        for (match in tokenPattern.findAll(text)) {
            val rawName = match.groupValues.getOrNull(1).orEmpty()
            // 代码段没有捕获组：整体跳过，留给文本
            if (rawName.isBlank()) continue
            val name = rawName.trim()
            if (name !in knownNames) continue

            if (match.range.first > last) {
                result.add(EmojiSegment.Text(text.substring(last, match.range.first)))
            }
            result.add(EmojiSegment.Emoji(name))
            last = match.range.last + 1
        }
        if (last < text.length) result.add(EmojiSegment.Text(text.substring(last)))
        return result
    }
}
