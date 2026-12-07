package com.studyschedule.app.bot

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** QQ 机器人回复接口（被动回复，需要 msg_id） */
object QqBotApi {

    private val http = OkHttpClient()

    fun replyC2C(openId: String, msgId: String, content: String) {
        val token = QqBotRuntime.accessToken
        if (token.isBlank() || openId.isBlank()) return
        if (post(token, openId, msgId, content)) return
        // 被动回复失败时退化为主动消息（不带 msg_id）
        post(token, openId, "", content)
    }

    private fun post(token: String, openId: String, msgId: String, content: String): Boolean {
        val payload = JSONObject()
            .put("content", content.take(200))
            .put("msg_type", 0)
        if (msgId.isNotBlank()) {
            payload.put("msg_id", msgId)
            payload.put("msg_seq", 1)
        }
        val request = Request.Builder()
            .url("https://api.bot.qq.com/v2/users/$openId/messages")
            .header("Authorization", "QQBot $token")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                Log.i("QqBot", "reply ${response.code} ${body.take(120)}")
                response.isSuccessful
            }
        }.getOrDefault(false)
    }
}
