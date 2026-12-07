package com.studyschedule.app

import com.studyschedule.app.ai.RuleBasedParser
import com.studyschedule.app.textimport.QqMergedMessageParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RuleParserTest {

    private val today = LocalDate.of(2026, 11, 29)

    @Test
    fun broadcastWithoutDate_goesToUndated() {
        val raw = "@全体成员 本次团日活动我们将和2607班一起合办，请大家参与投票确定大家空闲时间"
        val parsed = QqMergedMessageParser.parse(raw)
        val items = RuleBasedParser.parse(parsed.messages, today)

        // 没有日期时不臆造“明天”，而是归入“日期不明确”
        assertEquals(1, items.size)
        assertTrue(items[0].undated)
    }

    @Test
    fun broadcastWithTimeButNoDate_usesToday() {
        val raw = "@全体成员 今晚7点开会"
        val parsed = QqMergedMessageParser.parse(raw)
        val items = RuleBasedParser.parse(parsed.messages, today)

        assertEquals(1, items.size)
        assertTrue(items[0].start!!.startsWith("2026-11-29"))
    }

    @Test
    fun monthDayWithin90Days_keepsCurrentYear() {
        val date = RuleBasedParser.resolveMonthDay(11, 23, LocalDate.of(2026, 12, 1))
        assertEquals(LocalDate.of(2026, 11, 23), date)
    }

    @Test
    fun monthDayOver90Days_rollsToNextYear() {
        val date = RuleBasedParser.resolveMonthDay(7, 1, LocalDate.of(2026, 12, 1))
        assertEquals(LocalDate.of(2027, 7, 1), date)
    }

    @Test
    fun timestampLine_isAttachedToNextMessage() {
        val raw = "2026-11-29 12:47\n张三: 明天下午2点开会"
        val parsed = QqMergedMessageParser.parse(raw)

        assertEquals(1, parsed.messages.size)
        assertEquals("张三", parsed.messages[0].speaker)

        val items = RuleBasedParser.parse(parsed.messages, today)
        assertEquals(1, items.size)
        assertTrue(items[0].start!!.contains("14:00"))
    }
}
