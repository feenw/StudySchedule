package com.studyschedule.app.sync

import com.studyschedule.app.ai.ExtractedSchedule
import com.studyschedule.app.ai.TimeFormats
import com.studyschedule.app.data.ScheduleCategory
import com.studyschedule.app.data.ScheduleItemEntity
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** AI/规则提取结果 → 数据库实体（学习通后台同步使用，与确认页映射保持一致） */
object TaskPlanner {

    fun toEntity(
        item: ExtractedSchedule,
        fallbackSender: String?,
        source: String = "xuexitong",
        zone: ZoneId = ZoneId.systemDefault()
    ): ScheduleItemEntity {
        val hasTimePart = item.start?.contains(':') == true
        val startDateTime = TimeFormats.parseDateTime(item.start)
        val endDateTime = TimeFormats.parseDateTime(item.end)
        val timeUnknown = item.timeUnspecified || !hasTimePart
        val timeSpecified = !timeUnknown && !item.undated

        val startMillis: Long
        val endMillis: Long?
        if (item.undated) {
            startMillis = System.currentTimeMillis()
            endMillis = null
        } else if (timeSpecified) {
            val start = startDateTime
                ?: LocalDate.now().plusDays(1).atTime(LocalTime.of(9, 0))
            startMillis = start.atZone(zone).toInstant().toEpochMilli()
            endMillis = endDateTime?.atZone(zone)?.toInstant()?.toEpochMilli()
        } else {
            val startDate = startDateTime?.toLocalDate() ?: LocalDate.now().plusDays(1)
            startMillis = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
            val endDate = endDateTime?.toLocalDate() ?: startDate
            endMillis = endDate.atStartOfDay(zone).toInstant().toEpochMilli()
        }

        return ScheduleItemEntity(
            title = item.title.trim().ifBlank { "未命名任务" }.take(60),
            startTime = startMillis,
            endTime = endMillis,
            location = item.location?.trim()?.takeIf { it.isNotBlank() },
            sourceQuote = item.sourceQuote?.take(200),
            sender = item.sender ?: fallbackSender,
            messageTime = null,
            confidence = item.confidence.toFloat().coerceIn(0f, 1f),
            source = source,
            category = ScheduleCategory.normalize(item.category),
            timeSpecified = timeSpecified,
            undated = item.undated,
            unread = true
        )
    }
}
