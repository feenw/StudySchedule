package com.studyschedule.app.sync

import android.content.Context
import com.studyschedule.app.AppGraph
import com.studyschedule.app.SettingsStore
import com.studyschedule.app.ai.ExtractedSchedule
import com.studyschedule.app.ai.LlmClient
import com.studyschedule.app.ai.RuleBasedParser
import com.studyschedule.app.calendar.CalendarWriter
import com.studyschedule.app.data.ScheduleItemEntity
import com.studyschedule.app.sync.ExtractionSanitizer
import com.studyschedule.app.textimport.QqMessage
import com.studyschedule.app.xuexitong.XuexitongClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * 后台学习通同步：抓取 → AI/规则解析 → 覆盖写入数据库与系统日历。
 * 与前台确认页共用同一套时间映射（TaskPlanner）。
 */
class XuexitongSyncEngine(private val context: Context) {

    data class Result(val inserted: Int, val changed: Boolean, val error: String?)

    suspend fun sync(settings: SettingsStore): Result = withContext(Dispatchers.IO) {
        val cookie = settings.xuexitongCookie
        if (cookie.isBlank()) return@withContext Result(0, false, "未登录学习通")
        try {
            val client = XuexitongClient(cookie)
            val courses = client.fetchCourses()
            if (courses.isEmpty()) return@withContext Result(0, false, "未获取到课程")
            val examWindows = runCatching { client.fetchExamWindows() }.getOrDefault(emptyMap())
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            val entities = mutableListOf<ScheduleItemEntity>()

            courses.take(8).forEach { course ->
                val text = runCatching { client.fetchTasksText(course, examWindows) }
                    .getOrDefault("")
                if (text.isBlank()) return@forEach
                ExtractionSanitizer.clean(extract(text, course.name, today, settings)).forEach { item ->
                    entities += TaskPlanner.toEntity(item, course.name, zone = zone)
                }
            }

            val dao = AppGraph.database.scheduleDao()
            val calendar = CalendarWriter(context, settings)
            val old = dao.getBySource("xuexitong")
            fun signature(item: ScheduleItemEntity) =
                "${item.title}|${item.startTime}|${item.endTime}"
            val oldSignatures = old.map(::signature).sorted()
            val newSignatures = entities.map(::signature).sorted()
            if (oldSignatures == newSignatures) {
                // 没有变化：不动数据库与日历，也不发通知
                settings.xuexitongLastSync = System.currentTimeMillis()
                return@withContext Result(0, false, null)
            }

            // 覆盖式同步：先清理旧的学习通日程及其日历事件
            old.forEach { oldItem ->
                oldItem.calendarEventId?.let { runCatching { calendar.deleteEvent(it) } }
                dao.deleteById(oldItem.id)
            }

            var inserted = 0
            entities.forEach { entity ->
                var toInsert = entity
                val eventId = runCatching { calendar.insertEvent(toInsert) }.getOrNull()
                if (eventId != null) toInsert = toInsert.copy(calendarEventId = eventId)
                dao.insert(toInsert)
                inserted++
            }
            settings.xuexitongLastSync = System.currentTimeMillis()
            Result(inserted, true, null)
        } catch (e: Exception) {
            Result(0, false, e.message ?: "同步失败")
        }
    }

    private suspend fun extract(
        text: String,
        courseName: String,
        today: LocalDate,
        settings: SettingsStore
    ): List<ExtractedSchedule> {
        if (!settings.privacyMode && settings.apiKey.isNotBlank()) {
            val ai = runCatching {
                LlmClient(settings.apiBaseUrl, settings.apiKey, settings.modelName)
                    .extractXuexitongTasks(text, today)
                    .schedules
                    .filter { it.title.isNotBlank() }
            }.getOrNull()
            if (!ai.isNullOrEmpty()) return ai
        }
        val messages = text.lines().filter { it.isNotBlank() }.map { QqMessage(courseName, it) }
        return RuleBasedParser.parse(messages, today)
    }
}
