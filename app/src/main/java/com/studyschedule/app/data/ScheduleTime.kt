package com.studyschedule.app.data

import java.time.Instant
import java.time.ZoneId

/**
 * 时间判定工具。
 *
 * 全天日程（timeSpecified = false）在库里只记录了日期，截止时刻按当天 23:59:59.999 计算，
 * 否则当天创建的全天任务会在中午之后被误判为"已过期"。
 */
object ScheduleTime {

    /** 有效截止时刻：全天日程取结束日当天 23:59:59.999 */
    fun effectiveEnd(
        item: ScheduleItemEntity,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val end = item.endTime ?: return null
        if (item.timeSpecified) return end
        val endDate = Instant.ofEpochMilli(end).atZone(zone).toLocalDate()
        return endDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    }

    /**
     * 警示与提醒使用的截止时刻。
     *
     * 只有开始时间的日程（会议、考试、讲座等）此前拿不到截止时刻，
     * 导致临期既不显示红/橙警示，也不会发提醒。这里退化为开始时间。
     * 时间未定的条目 startTime 只是创建时刻，不参与判定。
     */
    fun warnDeadline(
        item: ScheduleItemEntity,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if (item.undated) return null
        return effectiveEnd(item, zone) ?: item.startTime
    }

    /** 是否已经过期（全天日程按当天结束判断） */
    fun isPast(
        item: ScheduleItemEntity,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        // 时间未定的条目，startTime 只是“创建时刻”，不能用来判断过期
        if (item.undated) return false
        val end = effectiveEnd(item, zone) ?: item.startTime
        return end < now
    }
}
