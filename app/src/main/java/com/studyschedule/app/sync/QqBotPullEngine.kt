package com.studyschedule.app.sync

import android.content.Context
import com.studyschedule.app.data.ScheduleDedupe
import com.studyschedule.app.AppGraph
import com.studyschedule.app.SettingsStore
import com.studyschedule.app.ai.RuleBasedParser
import com.studyschedule.app.calendar.CalendarWriter
import com.studyschedule.app.textimport.QqMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * 从本地 OCR 服务拉取 QQ 机器人转发的聊天记录 + 图片识别文字，
 * 用规则解析成日程后写入数据库与系统日历。
 */
class QqBotPullEngine(private val context: Context) {

    data class Result(val pulled: Int, val inserted: Int, val error: String?)

    suspend fun pull(settings: SettingsStore): Result = withContext(Dispatchers.IO) {
        val base = settings.ocrServerUrl.trim().trimEnd('/')
        if (base.isBlank()) return@withContext Result(0, 0, "未配置 OCR 服务器地址")
        try {
            val body = httpGet("$base/items")
            val items = Json.parseToJsonElement(body).jsonObject["items"]?.jsonArray
                ?: return@withContext Result(0, 0, null)
            val dao = AppGraph.database.scheduleDao()
            val calendar = CalendarWriter(context, settings)
            val today = LocalDate.now()
            var inserted = 0
            val acked = mutableListOf<String>()

            items.forEach { element ->
                val obj = element.jsonObject
                val id = obj["id"]?.jsonPrimitive?.content ?: return@forEach
                val sender = obj["sender"]?.jsonPrimitive?.content ?: "QQ"
                val text = obj["text"]?.jsonPrimitive?.content.orEmpty()
                val ocr = obj["ocr_text"]?.jsonPrimitive?.content.orEmpty()
                val messages = buildList {
                    if (text.isNotBlank()) add(QqMessage(sender, text))
                    if (ocr.isNotBlank()) add(QqMessage("图片OCR", ocr))
                }
                if (messages.isEmpty()) {
                    acked += id
                    return@forEach
                }
                RuleBasedParser.parse(messages, today, keepLongUndated = true).forEach { extracted ->
                    val entity = TaskPlanner.toEntity(extracted, sender, source = "qq-bot")
                    if (ScheduleDedupe.existsDuplicate(dao, entity)) return@forEach
                    var toInsert = entity
                    val eventId = runCatching { calendar.insertEvent(toInsert) }.getOrNull()
                    if (eventId != null) toInsert = toInsert.copy(calendarEventId = eventId)
                    dao.insert(toInsert)
                    inserted++
                }
                acked += id
            }

            if (acked.isNotEmpty()) postAck(base, acked)
            Result(items.size, inserted, null)
        } catch (e: Exception) {
            Result(0, 0, e.message ?: "拉取失败")
        }
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 20000
        conn.requestMethod = "GET"
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun postAck(base: String, ids: List<String>) {
        val conn = URL("$base/ack").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        val payload = ids.joinToString(",", "{\"ids\":[", "]}") { "\"$it\"" }
        conn.outputStream.use { it.write(payload.toByteArray()) }
        runCatching { conn.responseCode }
        conn.disconnect()
    }
}
