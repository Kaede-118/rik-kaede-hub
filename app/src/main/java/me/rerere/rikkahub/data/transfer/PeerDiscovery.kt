package me.rerere.rikkahub.data.transfer

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

/**
 * 电脑端发现：优先用缓存地址，失败再扫同网段。
 *
 * 顺序：
 * 1. 先试上次可用的地址（缓存在 SharedPreferences）；
 * 2. 不通就扫本机所在 /24 网段的 8081 端口，逐个探 /api/peer/status；
 * 3. 探到就缓存下来，下次直接用。
 *
 * 只扫 /24、每个地址 250ms 超时、并发 32 —— 一轮最多两百多个探测，
 * 局域网里通常一两秒出结果，不会把手机拖住。
 */
object PeerDiscovery {
    private const val PREFS = "transfer_peer"
    private const val KEY_CACHED = "cached_url"
    private const val DEFAULT_PORT = 8081
    private const val CONNECT_TIMEOUT_MS = 250
    private const val READ_TIMEOUT_MS = 400
    private const val PARALLELISM = 32

    /** 上次探到的可用地址 */
    fun cached(context: Context): String? =
        prefs(context).getString(KEY_CACHED, null)?.takeIf { it.isNotBlank() }

    private fun setCached(context: Context, url: String) {
        prefs(context).edit().putString(KEY_CACHED, url).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 解析一个可用的电脑地址：手动配置 > 缓存 > 扫描。
     *
     * @param configured 用户手填的地址（优先，填了就不再扫）
     * @param port 扫描用的端口
     */
    suspend fun resolvePeer(context: Context, configured: String?, port: Int = DEFAULT_PORT): String? =
        withContext(Dispatchers.IO) {
            // 1) 手填优先
            val manual = configured?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
            if (manual != null && probe(manual)) {
                setCached(context, manual)
                return@withContext manual
            }

            // 2) 上次可用地址
            cached(context)?.let { if (probe(it)) return@withContext it }

            // 3) 扫同网段
            val found = scan(port)
            if (found != null) setCached(context, found)
            found
        }

    /** 探一个地址是否是我们电脑端（/api/peer/status 能回 ok） */
    fun probe(baseUrl: String): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(baseUrl.trimEnd('/') + "/api/peer/status").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
            }
            val code = connection.responseCode
            if (code != 200) return false
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            body.contains("\"ok\"") && body.contains("true")
        } catch (_: Exception) {
            false
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    /** 扫本机所在 /24 网段，返回第一个命中的 http://ip:port */
    private suspend fun scan(port: Int): String? {
        val local = localIpv4() ?: return null
        val prefix = local.substringBeforeLast('.', "")
        if (prefix.isEmpty()) return null
        val candidates = (1..254).map { prefix + "." + it }

        return coroutineScope {
            candidates.chunked(PARALLELISM).firstNotNullOfOrNull { batch ->
                val results = batch.map { ip ->
                    async(Dispatchers.IO) {
                        val url = "http://" + ip + ":" + port
                        url.takeIf { probe(it) }
                    }
                }.awaitAll()
                results.firstOrNull { it != null }
            }
        }
    }

    /** 本机在局域网里的 IPv4（优先私网段），拿不到返回 null */
    fun localIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress.orEmpty() }
            .firstOrNull { addr ->
                addr.startsWith("192.") || addr.startsWith("10.") || addr.startsWith("172.")
            }
    }.getOrNull()
}
