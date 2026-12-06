package me.rerere.rikkahub.data.service

import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

/**
 * 真正发出「续缓存」请求的唯一实现，定时 Worker 和设置页手动测试共用，
 * 避免两边拼出的提示词或参数不一致。
 */
object CacheKeepaliveRunner {
    const val PROMPT: String =
        "续会话缓存，请只回复\"1\"。不要解释、不要思考、不要调用工具、不要续写对话，只输出 1。"

    data class Result(
        val success: Boolean,
        val cachedTokens: Int?,
        val promptTokens: Int?,
        val completionTokens: Int?,
    )

    /**
     * 用快照原样消息 + 末尾一条固定 USER 消息请求一次。
     *
     * 不修改快照、不保存回复、不记录 usage；调用方只读取返回的 usage。
     */
    suspend fun send(
        snapshot: CacheKeepaliveSnapshot,
        providerManager: ProviderManager,
    ): Result {
        val keepaliveMessage = UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text(PROMPT)),
        )
        val result = runCatching {
            providerManager
                .getProviderByType(snapshot.providerSetting)
                .generateText(
                    providerSetting = snapshot.providerSetting,
                    messages = snapshot.messages + keepaliveMessage,
                    params = snapshot.params,
                )
        }
        val usage = result.getOrNull()?.usage
        return Result(
            success = result.isSuccess,
            cachedTokens = usage?.cachedTokens,
            promptTokens = usage?.promptTokens,
            completionTokens = usage?.completionTokens,
        )
    }
}
