package me.rerere.rikkahub.data.transfer

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 手机 → 电脑的发送端。
 *
 * 电脑侧跑一个同样协议的接收端（默认 http://127.0.0.1:8081），
 * 地址与 token 存在 SharedPreferences 里，由设置页/中转站页维护。
 *
 * 上传走 POST {peer}/api/transfer/upload?name=<name>，body 为原始字节流，
 * 边写边更新 [TransferStore] 的进度，通知栏和气泡都读同一份记录。
 */
object PeerClient {
    private const val PREFS = "transfer_peer"
    private const val KEY_URL = "url"
    private const val KEY_TOKEN = "token"

    /** 电脑侧地址，形如 http://192.168.1.100:8081 */
    fun peerUrl(context: Context): String? =
        prefs(context).getString(KEY_URL, null)?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }

    /** 电脑侧 token；为空表示对方不校验 */
    fun peerToken(context: Context): String? =
        prefs(context).getString(KEY_TOKEN, null)?.trim()?.takeIf { it.isNotEmpty() }

    /** 记住电脑地址与 token（换网后由这里更新） */
    fun setPeer(context: Context, url: String, token: String?) {
        prefs(context).edit()
            .putString(KEY_URL, url.trim().trimEnd('/'))
            .putString(KEY_TOKEN, token?.trim())
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 把本地文件发给电脑。
     *
     * 失败不抛异常：写进记录（FAILED + 原因），界面据此显示红色气泡与「重传」。
     *
     * @param displayName 对端保存用的文件名，默认取文件本身的 name
     * @return 传完之后的最新记录
     */
    suspend fun send(
        context: Context,
        file: File,
        displayName: String = file.name,
    ): TransferRecord = withContext(Dispatchers.IO) {
        val peer = peerUrl(context)
        val record = TransferRecord(
            direction = TransferDirection.SENT,
            fileName = displayName,
            sourcePath = file.absolutePath,
            sizeBytes = file.length(),
            peerLabel = peer ?: "未配置电脑",
            status = TransferStatus.SENDING,
        )
        TransferStore.add(context, record)

        if (peer == null) {
            TransferStore.update(context, record.id) {
                it.copy(status = TransferStatus.FAILED, error = "还没设置电脑地址")
            }
            return@withContext TransferStore.records.value.first { it.id == record.id }
        }
        if (!file.isFile) {
            TransferStore.update(context, record.id) {
                it.copy(status = TransferStatus.FAILED, error = "源文件不存在")
            }
            return@withContext TransferStore.records.value.first { it.id == record.id }
        }

        var connection: HttpURLConnection? = null
        try {
            val encoded = java.net.URLEncoder.encode(displayName, "UTF-8")
            val target = URL(peer + "/api/transfer/upload?name=" + encoded)
            connection = (target.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8_000
                readTimeout = 60_000
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("X-Peer-Name", "手机")
                peerToken(context)?.let { setRequestProperty("Authorization", "Bearer " + it) }
                setFixedLengthStreamingMode(file.length())
            }

            val total = file.length().coerceAtLeast(1L)
            var sent = 0L
            var lastReport = 0L
            file.inputStream().use { input ->
                connection.outputStream.use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        sent += read
                        // 进度别刷太勤：每 200ms 或最后一段才写一次 StateFlow
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 200 || sent >= total) {
                            lastReport = now
                            val fraction = (sent.toFloat() / total).coerceIn(0f, 1f)
                            TransferStore.update(context, record.id) { it.copy(progress = fraction) }
                        }
                    }
                    output.flush()
                }
            }

            val code = connection.responseCode
            if (code in 200..299) {
                TransferStore.update(context, record.id) {
                    it.copy(status = TransferStatus.SUCCESS, progress = 1f, error = null)
                }
            } else {
                val message = connection.errorStream?.bufferedReader()?.use { it.readText() }?.take(200)
                TransferStore.update(context, record.id) {
                    it.copy(status = TransferStatus.FAILED, error = "HTTP " + code + (message?.let { m -> " " + m } ?: ""))
                }
            }
        } catch (e: Exception) {
            TransferStore.update(context, record.id) {
                it.copy(status = TransferStatus.FAILED, error = e.message?.take(200) ?: "传输失败")
            }
        } finally {
            runCatching { connection?.disconnect() }
        }
        TransferStore.records.value.first { it.id == record.id }
    }

    /**
     * 把一段纯文本发给电脑（电脑侧落成文本记录，可复制）。
     *
     * 失败同样只落到记录里，不抛异常。
     */
    suspend fun sendText(context: Context, text: String): TransferRecord = withContext(Dispatchers.IO) {
        val peer = peerUrl(context)
        val record = TransferRecord(
            direction = TransferDirection.SENT,
            kind = TransferKind.TEXT,
            fileName = text.lineSequence().first().take(40),
            text = text,
            sizeBytes = text.toByteArray().size.toLong(),
            peerLabel = peer ?: "未配置电脑",
            status = TransferStatus.SENDING,
        )
        TransferStore.add(context, record)

        if (peer == null) {
            TransferStore.update(context, record.id) {
                it.copy(status = TransferStatus.FAILED, error = "还没设置电脑地址")
            }
            return@withContext TransferStore.records.value.first { it.id == record.id }
        }

        var connection: HttpURLConnection? = null
        try {
            val body = buildString {
                append("{\"text\":")
                append(""" + escapeJson(text) + """)
                append(",\"from\":\"手机\"}")
            }.toByteArray()
            val target = URL(peer + "/api/transfer/text")
            connection = (target.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8_000
                readTimeout = 30_000
                setRequestProperty("Content-Type", "application/json")
                peerToken(context)?.let { setRequestProperty("Authorization", "Bearer " + it) }
                setFixedLengthStreamingMode(body.size)
            }
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            TransferStore.update(context, record.id) {
                if (code in 200..299) it.copy(status = TransferStatus.SUCCESS, progress = 1f)
                else it.copy(status = TransferStatus.FAILED, error = "HTTP " + code)
            }
        } catch (e: Exception) {
            TransferStore.update(context, record.id) {
                it.copy(status = TransferStatus.FAILED, error = e.message?.take(200) ?: "发送失败")
            }
        } finally {
            runCatching { connection?.disconnect() }
        }
        TransferStore.records.value.first { it.id == record.id }
    }

    /**
     * 主动向电脑报到：把本机的 web 地址与 token 告诉电脑端。
     *
     * App 启动、换网后调用；电脑侧据此刷新手机地址，不用手改配置。
     * 失败静默（电脑没开是常态），下一次启动或换网再试。
     */
    suspend fun notifyHello(context: Context, port: Int, selfToken: String?) = withContext(Dispatchers.IO) {
        val peer = peerUrl(context) ?: return@withContext
        val selfUrl = "http://" + localIpv4() + ":" + port
        runCatching {
            val body = buildString {
                append("{\"url\":\"" + escapeJson(selfUrl) + "\"")
                append(",\"token\":\"" + escapeJson(selfToken.orEmpty()) + "\"}")
            }.toByteArray()
            val connection = (URL(peer + "/api/peer/hello").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 3_000
                readTimeout = 5_000
                setRequestProperty("Content-Type", "application/json")
            }
            connection.outputStream.use { it.write(body) }
            connection.responseCode
            connection.disconnect()
        }
    }

    /** 本机在局域网里的 IPv4（优先 192./10./172. 网段），拿不到就回环 */
    private fun localIpv4(): String {
        return runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().toList()
                .asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList().asSequence() }
                .filterIsInstance<java.net.Inet4Address>()
                .map { it.hostAddress.orEmpty() }
                .firstOrNull { addr ->
                    addr.startsWith("192.") || addr.startsWith("10.") || addr.startsWith("172.")
                }
        }.getOrNull() ?: "127.0.0.1"
    }

    /** 最小 JSON 字符串转义，够发一段普通文字 */
    private fun escapeJson(raw: String): String = buildString {
        raw.forEach { ch ->
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') append(" ") else append(ch)
            }
        }
    }
}
