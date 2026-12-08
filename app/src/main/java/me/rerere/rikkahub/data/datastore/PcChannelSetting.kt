package me.rerere.rikkahub.data.datastore

import kotlinx.serialization.Serializable

/**
 * 电脑通道设置：手机通过局域网 HTTP 调电脑上的守护脚本（tools/rkh-pc-agent.py）。
 *
 * 地址形如 http://192.168.1.10:8765，token 由脚本启动时指定；
 * 关闭开关时 pc_* 工具不会注册给模型。
 */
@Serializable
data class PcChannelSetting(
    val enabled: Boolean = false,
    /** 电脑端地址，含协议和端口 */
    val baseUrl: String = "",
    /** 脚本启动时用的 --token，两边必须一致 */
    val token: String = "",
) {
    /** 配置是否完整到能发请求 */
    val isUsable: Boolean
        get() = enabled && baseUrl.isNotBlank() && token.isNotBlank()
}
