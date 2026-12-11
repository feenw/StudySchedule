package com.studyschedule.app

import com.studyschedule.app.ui.Urgency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UrgencyTest {

    private val day = 24L * 3600 * 1000

    @Test
    fun redWhenWithinRedThreshold() {
        // 红色阈值 2 天：剩 1 天 → 红色
        assertEquals(Urgency.RED, Urgency.level(1 * day, redDays = 2, orangeDays = 5))
        // 恰好 2 天 → 红色（含边界）
        assertEquals(Urgency.RED, Urgency.level(2 * day, redDays = 2, orangeDays = 5))
    }

    @Test
    fun orangeBetweenRedAndOrangeThresholds() {
        // 剩 4 天，红色 2 天 / 橙色 5 天 → 橙色
        assertEquals(Urgency.ORANGE, Urgency.level(4 * day, redDays = 2, orangeDays = 5))
    }

    @Test
    fun noneBeyondOrangeThreshold() {
        assertEquals(Urgency.NONE, Urgency.level(6 * day, redDays = 2, orangeDays = 5))
    }

    @Test
    fun noneWhenNoDeadlineOrExpired() {
        assertEquals(Urgency.NONE, Urgency.level(null, redDays = 2, orangeDays = 5))
        assertEquals(Urgency.NONE, Urgency.level(-day, redDays = 2, orangeDays = 5))
        assertEquals(Urgency.NONE, Urgency.level(0L, redDays = 2, orangeDays = 5))
    }

    @Test
    fun labelShowsHoursOrDays() {
        assertEquals("今天截止", Urgency.label(3 * 3600 * 1000L))
        assertEquals("剩 4 天截止", Urgency.label(4 * day + 5 * 3600 * 1000L))
    }

    @Test
    fun orangeThresholdBelowRedIsClamped() {
        // 橙阈值误设小于红阈值时，按红阈值判断，不出现“红区间外却是橙”的错乱
        assertEquals(Urgency.RED, Urgency.level(2 * day, redDays = 5, orangeDays = 1))
        assertEquals(Urgency.NONE, Urgency.level(6 * day, redDays = 5, orangeDays = 1))
    }

    // ---- 以下为「只有开始时间的事件没有临期警示」这一缺陷的回归用例 ----

    private fun entity(
        start: Long,
        end: Long? = null,
        undated: Boolean = false
    ) = com.studyschedule.app.data.ScheduleItemEntity(
        title = "测试日程",
        startTime = start,
        endTime = end,
        undated = undated
    )

    @Test
    fun warnDeadlineFallsBackToStartWhenNoEndTime() {
        val start = System.currentTimeMillis() + 3600_000L
        assertEquals(start, com.studyschedule.app.data.ScheduleTime.warnDeadline(entity(start)))
    }

    @Test
    fun warnDeadlinePrefersEndTime() {
        val start = System.currentTimeMillis()
        val end = start + 3 * 3600_000L
        assertEquals(end, com.studyschedule.app.data.ScheduleTime.warnDeadline(entity(start, end)))
    }

    @Test
    fun warnDeadlineIsNullForUndatedItems() {
        val now = System.currentTimeMillis()
        assertNull(com.studyschedule.app.data.ScheduleTime.warnDeadline(entity(now, undated = true)))
    }

    @Test
    fun startLabelForEventsWithoutDeadline() {
        assertEquals("今天开始", Urgency.startLabel(38 * 60_000L))
        assertEquals("4 天后开始", Urgency.startLabel(4 * day + 5 * 3600 * 1000L))
    }

    @Test
    fun eventTonightIsRed() {
        // 今天 20:00 的会议，剩不到 1 小时 → 红色
        assertEquals(Urgency.RED, Urgency.level(38 * 60_000L, redDays = 2, orangeDays = 5))
    }
}
