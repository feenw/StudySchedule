package com.studyschedule.app.calendar

import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import com.studyschedule.app.SettingsStore
import com.studyschedule.app.data.ScheduleItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

data class CalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val isPrimary: Boolean
)

/**
 * 系统日历读写（CalendarContract）。
 * 只写用户选择的日历；默认优先主日历。删除日程时同步删除事件。
 */
class CalendarWriter(
    private val context: Context,
    private val settings: SettingsStore
) {

    suspend fun listWritableCalendars(): List<CalendarInfo> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.IS_PRIMARY
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val args = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        val list = mutableListOf<CalendarInfo>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    list.add(
                        CalendarInfo(
                            id = cursor.getLong(0),
                            displayName = cursor.getString(1) ?: "日历",
                            accountName = cursor.getString(2) ?: "",
                            isPrimary = cursor.getInt(3) != 0
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // 未授权时返回空列表，由界面引导授权
        } catch (_: Exception) {
        }
        list
    }

    fun pickCalendarId(calendars: List<CalendarInfo>): Long {
        val preferred = settings.calendarId
        if (preferred > 0 && calendars.any { it.id == preferred }) return preferred
        return calendars.firstOrNull { it.isPrimary }?.id
            ?: calendars.firstOrNull()?.id
            ?: -1L
    }

    /** 构造写入系统日历的字段集合；calendarId 为 null 时不设置所属日历（用于更新已有事件） */
    private fun eventValues(item: ScheduleItemEntity, calendarId: Long?): ContentValues {
        val values = ContentValues().apply {
            if (calendarId != null) put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, item.title)
            if (!item.timeSpecified) {
                // 时间未定 → 全天事件；跨天时覆盖到结束日
                val zone = ZoneId.systemDefault()
                val startDate = Instant.ofEpochMilli(item.startTime).atZone(zone).toLocalDate()
                val endDate = item.endTime?.let {
                    Instant.ofEpochMilli(it).atZone(zone).toLocalDate()
                } ?: startDate
                put(
                    CalendarContract.Events.DTSTART,
                    startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                )
                put(
                    CalendarContract.Events.DTEND,
                    endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                )
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
            } else {
                val start = item.startTime
                val end = item.endTime ?: (start + 60 * 60 * 1000L)
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, end)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            }
            if (!item.location.isNullOrBlank()) {
                put(CalendarContract.Events.EVENT_LOCATION, item.location)
            }
            put(CalendarContract.Events.HAS_ALARM, 1)
            put(
                CalendarContract.Events.DESCRIPTION,
                buildString {
                    if (!item.sourceQuote.isNullOrBlank()) appendLine("来源：${item.sourceQuote}")
                    append("由 学习日程助手 创建")
                }
            )
        }
        return values
    }

    /** 写入一条日程，返回系统日历事件 ID；失败返回 null */
    suspend fun insertEvent(item: ScheduleItemEntity): Long? = withContext(Dispatchers.IO) {
        val calendars = listWritableCalendars()
        val calendarId = pickCalendarId(calendars)
        if (calendarId <= 0) return@withContext null

        val values = eventValues(item, calendarId)

        // 写入前先查重：同一日历里已有「同名 + 同起始时间」的事件就直接复用，
        // 否则反复同步/重新导入会在系统日历里堆出大量重复事件
        val dtStart = values.getAsLong(CalendarContract.Events.DTSTART)
        findExistingEvent(calendarId, item.title, dtStart)?.let { return@withContext it }

        val eventUri = runCatching {
            context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
        }.getOrNull() ?: return@withContext null
        val eventId = eventUri.lastPathSegment?.toLongOrNull() ?: return@withContext null

        // 默认提前 60 分钟提醒
        runCatching {
            val reminder = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, 60)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, reminder)
        }
        eventId
    }

    /**
     * 更新已有的系统日历事件，返回有效的事件 ID；失败返回 null。
     * 若事件已被用户在系统日历里删掉（更新命中 0 行），则退化为新建一条。
     */
    suspend fun updateEvent(eventId: Long, item: ScheduleItemEntity): Long? =
        withContext(Dispatchers.IO) {
            val values = eventValues(item, calendarId = null).apply {
                // 从“全天”改回具体时间时必须显式清掉 ALL_DAY，否则系统日历仍按全天显示
                if (item.timeSpecified) put(CalendarContract.Events.ALL_DAY, 0)
                if (item.location.isNullOrBlank()) putNull(CalendarContract.Events.EVENT_LOCATION)
            }
            val rows = runCatching {
                context.contentResolver.update(
                    CalendarContract.Events.CONTENT_URI,
                    values,
                    "${CalendarContract.Events._ID} = ?",
                    arrayOf(eventId.toString())
                )
            }.getOrDefault(0)
            if (rows > 0) eventId else insertEvent(item)
        }

    /** 删除系统日历事件；事件不存在时静默成功 */
    suspend fun deleteEvent(eventId: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.delete(
                CalendarContract.Events.CONTENT_URI,
                "${CalendarContract.Events._ID} = ?",
                arrayOf(eventId.toString())
            ) > 0
        }.getOrDefault(false)
    }

    /** 同一日历中「同名 + 同起始时间」的既有事件 ID */
    private fun findExistingEvent(calendarId: Long, title: String, dtStart: Long): Long? {
        if (dtStart <= 0L) return null
        return runCatching {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events._ID),
                "${CalendarContract.Events.CALENDAR_ID} = ? AND " +
                    "${CalendarContract.Events.TITLE} = ? AND " +
                    "${CalendarContract.Events.DTSTART} = ? AND " +
                    "${CalendarContract.Events.DELETED} = 0",
                arrayOf(calendarId.toString(), title, dtStart.toString()),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        }.getOrNull()
    }

    /**
     * 清理本应用写入的重复事件：按「日历 + 标题 + 起始时间」分组，每组只保留最早的一条。
     * 仅处理描述中带有本应用标记的事件，不会触碰用户自己的日程。
     */
    suspend fun deleteDuplicateEvents(): Int = withContext(Dispatchers.IO) {
        val groups = mutableMapOf<Triple<Long, String, Long>, MutableList<Long>>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(
                    CalendarContract.Events._ID,
                    CalendarContract.Events.CALENDAR_ID,
                    CalendarContract.Events.TITLE,
                    CalendarContract.Events.DTSTART
                ),
                "${CalendarContract.Events.DESCRIPTION} LIKE ? AND ${CalendarContract.Events.DELETED} = 0",
                arrayOf("%学习日程助手%"),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val calendarId = cursor.getLong(1)
                    val title = cursor.getString(2) ?: ""
                    val dtStart = cursor.getLong(3)
                    groups.getOrPut(Triple(calendarId, title, dtStart)) { mutableListOf() }.add(id)
                }
            }
        }
        var removed = 0
        groups.values.filter { it.size > 1 }.forEach { ids ->
            ids.sorted().drop(1).forEach { eventId ->
                if (deleteEvent(eventId)) removed++
            }
        }
        removed
    }
}
