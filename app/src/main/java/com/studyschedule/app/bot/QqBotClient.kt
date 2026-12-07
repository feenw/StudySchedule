package com.studyschedule.app.bot

import android.content.Context
import android.util.Log
import com.studyschedule.app.AppGraph
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * QQ 官方机器人 WebSocket 客户端：
 * AccessToken → Gateway → Identify → 心跳 → 接收 MESSAGE_CREATE 事件。
 */
class QqBotClient(private val context: Context) {

    private val settings = AppGraph.settings
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var heartbeat: Thread? = null
    private var lastSeq: Int? = null
    @Volatile
    private var lastAckAt: Long = 0L
    @Volatile
    private var heartbeatInterval: Long = 45000L

    /** 最近一次收到任何事件的时间，用于空闲自动停止 */
    @Volatile
    var lastActivityAt: Long = System.currentTimeMillis()
        private set
    private var token: String = ""
    private var tokenExpireAt: Long = 0L
    private val processor = BotMessageProcessor(context)

    @Volatile
    private var running = false

    fun start() {
        if (running) return
        running = true
        Thread {
            while (running) {
                try {
                    ensureToken()
                    val gateway = gatewayUrl()
                    QqBotRuntime.setStatus("正在连接机器人网关…")
                    connectAndAwait(gateway)
                } catch (e: Exception) {
                    QqBotRuntime.setStatus("连接失败：${e.message}")
                }
                if (running) Thread.sleep(4000)
            }
        }.apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        heartbeat?.interrupt()
        webSocket?.close(1000, "stop")
        webSocket = null
        QqBotRuntime.setStatus("已停止")
    }

    private fun ensureToken() {
        if (token.isNotBlank() && System.currentTimeMillis() < tokenExpireAt - 60_000) return
        val body = JSONObject()
            .put("appId", settings.botAppId)
            .put("clientSecret", settings.botSecret)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("https://api.bot.qq.com/app/getAppAccessToken")
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            val json = JSONObject(response.body?.string() ?: "{}")
            val accessToken = json.optString("access_token")
            if (accessToken.isBlank()) {
                throw IllegalStateException(json.optString("message", "获取 access_token 失败"))
            }
            token = accessToken
            tokenExpireAt = System.currentTimeMillis() + json.optLong("expires_in", 7200) * 1000L
            QqBotRuntime.accessToken = accessToken
            Log.i("QqBot", "access_token ok")
        }
    }

    private fun gatewayUrl(): String {
        val request = Request.Builder()
            .url("https://api.bot.qq.com/gateway/bot")
            .header("Authorization", "QQBot $token")
            .build()
        http.newCall(request).execute().use { response ->
            val json = JSONObject(response.body?.string() ?: "{}")
            val url = json.optString("url")
            if (url.isBlank()) throw IllegalStateException("获取 gateway 失败")
            Log.i("QqBot", "gateway=$url")
            return url
        }
    }

    private fun connectAndAwait(url: String) {
        val closed = CountDownLatch(1)
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i("QqBot", "websocket open")
                QqBotRuntime.setStatus("连接成功，等待鉴权…")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { handlePayload(text) }
                    .onFailure { QqBotRuntime.setStatus("处理消息失败：${it.message}") }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w("QqBot", "websocket failure: ${t.message}")
                QqBotRuntime.setStatus("连接断开：${t.message}")
                closed.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closed.countDown()
            }
        }
        webSocket = http.newWebSocket(Request.Builder().url(url).build(), listener)
        closed.await()
    }

    private fun handlePayload(text: String) {
        val json = JSONObject(text)
        when (json.optInt("op")) {
            10 -> {
                val interval = json.optJSONObject("d")?.optLong("heartbeat_interval", 45000) ?: 45000
                heartbeatInterval = interval
                identify()
                startHeartbeat(interval)
            }
            11 -> {
                lastAckAt = System.currentTimeMillis()
            }
            0 -> {
                lastSeq = json.optInt("s")
                lastActivityAt = System.currentTimeMillis()
                val type = json.optString("t")
                when {
                    type == "READY" -> {
                        lastAckAt = System.currentTimeMillis()
                        Log.i("QqBot", "READY")
                        QqBotRuntime.setStatus("运行中（已鉴权）")
                    }
                    type.endsWith("MESSAGE_CREATE") -> {
                        val data = json.optJSONObject("d")
                        Log.i(
                            "QqBot",
                            "event=$type content=${data?.optString("content")?.take(100)}"
                        )
                        data?.let { processor.onEvent(type, it) }
                    }
                }
            }
        }
    }

    private fun identify() {
        val payload = JSONObject()
            .put("token", "QQBot $token")
            .put("intents", 1 shl 25)
            .put("shard", JSONArray().put(0).put(1))
            .put(
                "properties",
                JSONObject()
                    .put("\$os", "android")
                    .put("\$browser", "studyschedule")
                    .put("\$device", "android")
            )
        webSocket?.send(JSONObject().put("op", 2).put("d", payload).toString())
        QqBotRuntime.setStatus("已发送鉴权，等待 READY…")
    }

    private fun startHeartbeat(interval: Long) {
        heartbeat?.interrupt()
        val thread = Thread {
            while (running) {
                try {
                    Thread.sleep(interval)
                } catch (e: InterruptedException) {
                    return@Thread
                }
                val payload = JSONObject().put("op", 1).put("d", lastSeq ?: JSONObject.NULL)
                webSocket?.send(payload.toString())
                val stale = System.currentTimeMillis() - lastAckAt > interval * 2 + 10_000
                if (stale) {
                    Log.w("QqBot", "heartbeat stale, reconnecting")
                    QqBotRuntime.setStatus("心跳超时，正在重连…")
                    webSocket?.close(4000, "stale")
                    webSocket = null
                    return@Thread
                }
            }
        }
        thread.isDaemon = true
        thread.start()
        heartbeat = thread
    }
}
