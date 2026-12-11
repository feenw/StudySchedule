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

    /** 机器人自身信息：名称与 QQ 号（用于引导用户去 QQ 里找到它） */
    data class BotProfile(val name: String, val uin: String)

    /**
     * 查询机器人自身信息。
     * 先用 AppID/Secret 换取 access_token，再调用 /users/@me。
     * 名称取 username，QQ 号从 share_url 的 robot_uin 参数解析。
     */
    fun fetchProfile(appId: String, secret: String): BotProfile? {
        val token = fetchToken(appId, secret)
        if (token == null) {
            Log.w("QqBot", "profile: 取 token 失败 appId=${appId.take(4)}*** secretBlank=${secret.isBlank()}")
            return null
        }
        return fetchProfileWithToken(token)
    }

    fun fetchProfileWithToken(token: String): BotProfile? {
        if (token.isBlank()) return null
        val request = Request.Builder()
            .url("https://api.sgroup.qq.com/users/@me")
            .header("Authorization", "QQBot $token")
            .get()
            .build()
        return try {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.w("QqBot", "profile: /users/@me ${response.code} ${body.take(120)}")
                    return@use null
                }
                val json = JSONObject(body)
                val name = json.optString("username")
                val share = json.optString("share_url")
                val uin = Regex("robot_uin=(\\d+)").find(share)?.groupValues?.getOrNull(1).orEmpty()
                Log.i("QqBot", "profile: name=$name uin=$uin")
                if (name.isBlank() && uin.isBlank()) null else BotProfile(name, uin)
            }
        } catch (e: Exception) {
            Log.w("QqBot", "profile: 请求异常 ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

    private fun fetchToken(appId: String, secret: String): String? {
        if (appId.isBlank() || secret.isBlank()) return null
        val payload = JSONObject()
            .put("appId", appId)
            .put("clientSecret", secret)
        val request = Request.Builder()
            .url("https://bots.qq.com/app/getAppAccessToken")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.w("QqBot", "profile: token ${response.code} ${body.take(120)}")
                    return@use null
                }
                JSONObject(body).optString("access_token").takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) {
            Log.w("QqBot", "profile: token 异常 ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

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
