package me.rerere.rikkahub.data.ai.tools

import android.content.Context
import android.util.Base64
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.emoji.EmojiManager
import me.rerere.rikkahub.data.model.EmojiPlaceholder

/**
 * 表情包工具组：让人和模型共用同一套表情。
 *
 * 设计要点：
 *  - 表情本体是应用私有目录里的图片，正文里用占位符 [emoji:名字] 引用；
 *  - emoji_send 不直接产出图片 part，而是返回占位符文本，由模型写进正文，
 *    这样「正文 → 表情 → 正文」可以自然穿插（与手机端、Web 端渲染一致）；
 *  - emoji_view 返回 Image part，模型需要「看」某张表情时才调用，
 *    不要每次收到表情都调，避免白烧 token（见工具描述）。
 *
 * @param context       用于定位私有目录
 * @param settingsStore 读表情元数据
 */
fun createEmojiTools(context: Context, settingsStore: SettingsStore): List<Tool> {
    val manager = EmojiManager(context, settingsStore)
    return listOf(
        buildEmojiListTool(manager),
        buildEmojiSendTool(manager),
        buildEmojiAddTool(manager),
        buildEmojiDeleteTool(manager),
        buildEmojiRenameTool(manager),
        buildEmojiViewTool(manager),
    )
}

/** 列出全部表情（名字 + MIME + 添加时间） */
private fun buildEmojiListTool(manager: EmojiManager): Tool = Tool(
    name = "emoji_list",
    description = "List every emoji available in this app.\n\n" +
        "Returns a JSON array of {name, mimeType, addedAt}. Use the name when calling " +
        "emoji_send or when writing a placeholder into your reply.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {},
            // 必须显式给空数组：required 为 null 会序列化成 null，部分上游会拒绝整个 tools 字段
            required = emptyList(),
        )
    },
    execute = {
        val items = manager.all()
        val payload = buildJsonObject {
            put("count", items.size)
            put("emojis", buildJsonArray {
                items.forEach { entry ->
                    add(buildJsonObject {
                        put("name", entry.name)
                        put("mimeType", entry.mimeType)
                        put("addedAt", entry.addedAt)
                    })
                }
            })
        }
        listOf(UIMessagePart.Text(payload.toString()))
    },
)

/** 发送一个表情：返回占位符，由模型原样写进回复正文 */
private fun buildEmojiSendTool(manager: EmojiManager): Tool = Tool(
    name = "emoji_send",
    description = "Send an emoji from this app's emoji pack.\n\n" +
        "Call with the emoji name. The result is a placeholder like [emoji:name]; " +
        "put that placeholder verbatim into your reply text (on its own line works best " +
        "when you want the image between two paragraphs). The chat UI renders it as " +
        "the real image. If you need to actually look at the picture, use emoji_view.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Emoji name, as returned by emoji_list")
                })
            },
            required = listOf("name"),
        )
    },
    execute = { args ->
        val name = args.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: error("name is required")
        val entry = manager.find(name)
            ?: error("未找到表情：" + name + "（可先用 emoji_list 查看已有的名字）")
        val placeholder = EmojiPlaceholder.placeholder(entry.name)
        listOf(
            UIMessagePart.Text(
                placeholder + "\n把上面这一串原样放进你的回复正文，聊天界面会渲染成图片。"
            )
        )
    },
)

/** 添加表情：从 URL 或本地文件 */
private fun buildEmojiAddTool(manager: EmojiManager): Tool = Tool(
    name = "emoji_add",
    description = "Add a new emoji to the pack from an image URL or a local file path.\n\n" +
        "Args:\n" +
        "- url: http/https image URL (downloaded, max 8MB)\n" +
        "- path: local absolute path of an image file\n" +
        "- name: emoji name (optional; defaults to the file name); it must be unique " +
        "and is what you write in [emoji:name]\n" +
        "Provide exactly one of url / path.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("url", buildJsonObject {
                    put("type", "string")
                    put("description", "http/https image URL")
                })
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "Local absolute image path")
                })
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional emoji name (unique)")
                })
            },
            required = emptyList(),
        )
    },
    execute = { args ->
        val obj = args.jsonObject
        val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val path = obj["path"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        require(url != null || path != null) { "url 或 path 至少给一个" }
        require(!(url != null && path != null)) { "url 和 path 只能给一个" }
        val result = if (url != null) {
            manager.addFromUrl(name, url)
        } else {
            manager.addFromFile(name, path!!)
        }
        result.fold(
            onSuccess = { entry ->
                listOf(
                    UIMessagePart.Text(
                        "已添加表情 " + entry.name + "（" + entry.mimeType + "），" +
                            "正文里写作 " + EmojiPlaceholder.placeholder(entry.name)
                    )
                )
            },
            onFailure = { error -> error("添加表情失败：" + (error.message ?: error.toString())) },
        )
    },
)

/** 删除一个表情：元数据与图片文件一起删 */
private fun buildEmojiDeleteTool(manager: EmojiManager): Tool = Tool(
    name = "emoji_delete",
    description = "Delete an emoji from the pack by name.\n\n" +
        "Removes both the metadata and the image file. Returns whether it was found.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Emoji name to delete, as returned by emoji_list")
                })
            },
            required = listOf("name"),
        )
    },
    execute = { args ->
        val name = args.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: error("name is required")
        val deleted = manager.delete(name)
        check(deleted) { "未找到表情：" + name }
        listOf(UIMessagePart.Text("已删除表情 " + name))
    },
)

/** 改表情的占位符名字（图片不动，历史消息里的旧占位符不再匹配） */
private fun buildEmojiRenameTool(manager: EmojiManager): Tool = Tool(
    name = "emoji_rename",
    description = "Rename an emoji's placeholder name.\n\n" +
        "Args:\n" +
        "- name: current emoji name\n" +
        "- new_name: new placeholder name (1-32 chars, no brackets, must be unique)\n" +
        "The image and file are kept; the new name becomes what you write in [emoji:new_name]. " +
        "Old placeholders already written in earlier messages will no longer resolve.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Current emoji name")
                })
                put("new_name", buildJsonObject {
                    put("type", "string")
                    put("description", "New placeholder name")
                })
            },
            required = listOf("name", "new_name"),
        )
    },
    execute = { args ->
        val obj = args.jsonObject
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: error("name is required")
        val newName = obj["new_name"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: error("new_name is required")
        val result = manager.rename(name, newName)
        result.fold(
            onSuccess = { entry ->
                listOf(
                    UIMessagePart.Text(
                        "已把表情 " + name + " 改名为 " + entry.name +
                            "，正文里写作 " + EmojiPlaceholder.placeholder(entry.name)
                    )
                )
            },
            onFailure = { error -> error("改名失败：" + (error.message ?: error.toString())) },
        )
    },
)

/** 按名字查看表情图片本身，返回 Image part 供模型「看图」 */
private fun buildEmojiViewTool(manager: EmojiManager): Tool = Tool(
    name = "emoji_view",
    description = "View the actual picture of an emoji (returns the image so you can see it).\n\n" +
        "Only call this when you genuinely need to know what an emoji looks like; " +
        "normal sending does not require it, and calling it for every emoji wastes tokens.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Emoji name, as returned by emoji_list")
                })
            },
            required = listOf("name"),
        )
    },
    execute = { args ->
        val name = args.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: error("name is required")
        val entry = manager.find(name)
            ?: error("未找到表情：" + name)
        val file = manager.fileOf(entry)
        require(file.isFile) { "表情文件丢失：" + file.absolutePath }
        val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        listOf(UIMessagePart.Image(url = "data:" + entry.mimeType + ";base64," + b64))
    },
)
