package com.studyschedule.app.sync

import android.content.Context
import com.studyschedule.app.data.ScheduleDedupe
import com.studyschedule.app.AppGraph
import com.studyschedule.app.SettingsStore
import com.studyschedule.app.ai.ExtractedSchedule
import com.studyschedule.app.calendar.CalendarWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** QQ 通知自动抓取后的入库：去重 + 写系统日历 */
object QqAutoSaver {

    suspend fun save(
        context: Context,
        items: List<ExtractedSchedule>,
        senderFallback: String?,
        settings: SettingsStore
    ): Int = withContext(Dispatchers.IO) {
        val dao = AppGraph.database.scheduleDao()
        val calendar = CalendarWriter(context, settings)
        val zone = ZoneId.systemDefault()
        var saved = 0
        items.forEach { item ->
            val entity = TaskPlanner.toEntity(item, senderFallback, source = "qq-notify", zone = zone)
            if (ScheduleDedupe.existsDuplicate(dao, entity)) {
                return@forEach
            }
            var toInsert = entity
            val eventId = runCatching { calendar.insertEvent(toInsert) }.getOrNull()
            if (eventId != null) toInsert = toInsert.copy(calendarEventId = eventId)
            dao.insert(toInsert)
            saved++
        }
        saved
    }
}
