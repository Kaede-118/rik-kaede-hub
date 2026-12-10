package me.rerere.rikkahub.web.routes

import android.content.Context
import android.util.Log
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 前端日志在 filesDir 里的文件名 */
private const val CLIENT_LOG_FILE = "webui-client.log"
/** 日志文件上限：超过就只保留最近一半，避免无限增长 */
private const val CLIENT_LOG_MAX_BYTES = 256 * 1024

/**
 * 前端报错收集。
 *
 * WebUI 白屏（React Router 的 Oops 页、未捕获异常、Promise 拒绝）时前端自己看不到控制台，
 * 于是把错误 POST 到 `/api/client-log`：写 Logcat（tag 为 [CLIENT_LOG_TAG]）并追加到
 * `filesDir/webui-client.log`。排查时浏览器直接打开 `GET /api/client-log` 就能看到最近日志，
 * 不用开 F12。
 *
 * 这两个端点不需要鉴权：报错发生在登录/加载早期，带 token 反而会把错误本身挡掉。
 */
private const val CLIENT_LOG_TAG = "WebUIClientLog"

fun Route.clientLogRoutes(context: Context) {
    /** 接收前端上报：请求体就是错误文本（JSON 或纯文本都接受） */
    post("/client-log") {
        val body = call.receiveText().take(16_000)
        Log.e(CLIENT_LOG_TAG, body)
        val file = File(context.filesDir, CLIENT_LOG_FILE)
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        runCatching {
            file.appendText("---- $stamp ----\n$body\n")
            if (file.length() > CLIENT_LOG_MAX_BYTES) {
                val kept = file.readText().takeLast(CLIENT_LOG_MAX_BYTES / 2)
                file.writeText(kept)
            }
        }.onFailure { Log.e(CLIENT_LOG_TAG, "写入日志文件失败", it) }
        call.respond(mapOf("ok" to true))
    }

    /** 读取最近日志：浏览器直接打开就能看 */
    get("/client-log") {
        val file = File(context.filesDir, CLIENT_LOG_FILE)
        if (!file.exists()) {
            call.respondText("(暂无前端报错日志)")
            return@get
        }
        call.respondText(file.readText())
    }
}