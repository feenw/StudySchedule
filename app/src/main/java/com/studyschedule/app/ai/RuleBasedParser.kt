package com.studyschedule.app.ai

import com.studyschedule.app.data.ScheduleCategory
import com.studyschedule.app.textimport.QqMessage
import java.time.LocalDate
import java.time.LocalTime

/**
 * 离线规则解析（兜底 / 隐私模式）。
 *
 * 只处理中文里高频的时间表述，并用"日程关键词"过滤闲聊：
 *  - 绝对日期：2026-11-29 / 2026年11月29日 / 11月29日 / 11.29
 *  - 相对日期：今天 / 明天 / 后天 / 大后天 / 周X / 下周X
 *  - 时间：14:30 / 下午2点 / 晚上7点半 / 7点30分
 *  - 时间段：18:30~19:00 / 18:30-19:00 / 18:30 至 19:00 → 得到 endTime（A4）
 *  - 地点：教3-203 / 图书馆三楼 / 报告厅 / 腾讯会议 → 得到 location（A4）
 *
 * 图片 OCR 场景下，标题不再机械取第一句，而是以「上交/截止 + 日期」那一行为锚，
 * 取锚行上方最近的一条正文（编号条目优先），避免把软件工具栏当成标题（A3）。
 */
object RuleBasedParser {

    private val weekdayNames = mapOf(
        "一" to 1, "二" to 2, "三" to 3, "四" to 4,
        "五" to 5, "六" to 6, "日" to 7, "天" to 7
    )

    private val eventKeywords = listOf(
        "交作业", "上交", "提交", "截止", "ddl", "DDL", "开会", "会议", "考试",
        "答辩", "讲座", "比赛", "活动", "上课", "实验", "打卡", "报名", "汇报",
        "作业", "报告", "论文", "点名", "选课", "预习", "复习", "抢票", "问卷",
        "调研", "调查", "扫码", "填写", "投票", "征集", "反馈"
    )

    /** 标题锚点：出现这些词的那一行，通常紧跟着日期/时间，是“元信息行” */
    private val anchorWords = listOf("上交", "提交", "截止", "交作业", "交到", "ddl", "DDL", "时间")

    /** 形如“一、”“2.”“（3）”的编号前缀 */
    private val numberPrefix = Regex("""^\s*[(（]?\s*(?:[一二三四五六七八九十]{1,3}|\d{1,2})\s*[、．.）)]\s*""")

    /** 粗糙的“像日期/时间”的判断，用于定位锚行 */
    private val dateLike = Regex(
        """(\d{1,2}\s*月\s*\d{1,2}|\d{4}\s*[-/.]\s*\d{1,2}\s*[-/.]\s*\d{1,2}|\d{1,2}\s*[./]\s*\d{1,2}|\d{1,2}\s*[:：]\s*\d{2}|今天|明天|后天|本周|下周|[周礼拜][一二三四五六日天])"""
    )

    /**
     * @param keepLongUndated 通知类来源专用。默认 false：既没日期又超过 120 字的文本会被丢弃，
     *        用于过滤群聊里的长段闲聊。开启后这类文本会被保留为「时间信息不明确」，
     *        由用户在确认页自己判断要不要补日期——通知往往就是这种长文本，丢掉等于漏接。
     */
    fun parse(
        messages: List<QqMessage>,
        today: LocalDate,
        keepLongUndated: Boolean = false
    ): List<ExtractedSchedule> {
        val results = mutableListOf<ExtractedSchedule>()
        for (message in messages) {
            val text = message.text
            if (text.isBlank()) continue
            if (isNoiseLine(text)) continue
            if (eventKeywords.none { text.contains(it, ignoreCase = true) }) continue

            val isBroadcast = text.contains("@全体成员") || text.contains("全体成员")
            // 没有明确日期时不臆造日期，统一归入“时间信息不明确”
            val time = findTime(text)
            val date = findDate(text, today)
            val longUndated = date == null && text.length > 120
            if (longUndated && !keepLongUndated) continue

            val endTime = findEndTime(text, time, date != null)
            val location = findLocation(text)

            // 只有日期没有时间点时，start 只写日期，标记为"时间未定"
            val startText = when {
                date == null -> null
                time != null -> date.atTime(time).toString()
                else -> date.toString()
            }
            val endText = if (date != null && endTime != null) date.atTime(endTime).toString() else null

            val title = buildTitle(text, message.lines)
            if (title.isBlank()) continue
            results.add(
                ExtractedSchedule(
                    title = title,
                    start = startText,
                    end = endText,
                    location = location,
                    sourceQuote = "${message.speaker}: ${text.take(80)}",
                    category = ScheduleCategory.infer(text),
                    timeUnspecified = time == null || date == null,
                    undated = date == null,
                    confidence = when {
                        longUndated -> 0.15
                        date == null -> 0.2
                        isBroadcast && time == null -> 0.3
                        else -> 0.4
                    }
                )
            )
        }
        return results.distinctBy { it.title }.take(20)
    }

    private val noiseRegex = Regex(
        "^(【)?(作业原文|考试原文|作业列表|考试列表|作业时间（解析）|考试时间（解析）|作业时间|考试时间)(】)?$"
    )

    /** 学习通页面的小节标题/占位行，不作为日程 */
    private fun isNoiseLine(text: String): Boolean {
        val trimmed = text.trim()
        if (noiseRegex.matches(trimmed)) return true
        if (trimmed.startsWith("课程：") && trimmed.length < 40) return true
        return false
    }

    // ---------------------------------------------------------------- 标题

    /**
     * A3：优先用 OCR 提供的逐行正文（保持阅读顺序）做锚定选标题；
     * 没有逐行信息时（纯文本消息）回退到“第一句，且跳过纯元信息行”。
     */
    private fun buildTitle(text: String, lines: List<String>): String {
        val picked = pickTitleFromLines(lines) ?: pickTitleFromText(text) ?: ""
        return sanitizeTitle(picked)
    }

    private fun pickTitleFromLines(lines: List<String>): String? {
        val raw = lines.map { it.trim() }.filter { it.length >= 2 }
        if (raw.isEmpty()) return null

        // 锚行：含“上交/截止/提交/时间”且含日期或时刻
        val anchorIdx = raw.indexOfFirst { line ->
            anchorWords.any { line.contains(it, ignoreCase = true) } &&
                dateLike.containsMatchIn(line)
        }

        if (anchorIdx > 0) {
            // 1) 锚行上方最近的编号条目（一、/1.）—— 最接近“这一条任务的标题”
            for (i in anchorIdx - 1 downTo 0) {
                val line = raw[i]
                if (numberPrefix.containsMatchIn(line) && line.length >= 4) {
                    return line.replace(numberPrefix, "").trim()
                }
            }
            // 2) 锚行上方最长的正文行
            raw.subList(0, anchorIdx)
                .filter { it.length >= 4 }
                .maxByOrNull { it.length }
                ?.let { return it }
        }

        // 3) 没有任何锚点时，取第一条编号条目（条目列表本身就说明了主题）
        raw.firstOrNull { numberPrefix.containsMatchIn(it) && it.length >= 4 }
            ?.let { return it.replace(numberPrefix, "").trim() }

        // 4) 兜底：最长的一行
        return raw.maxByOrNull { it.length }
    }

    private fun pickTitleFromText(text: String): String? {
        val cleaned = text
            .replace(Regex("\\[表情:[^]]*]"), " ")
            .replace(Regex("@全体成员|全体成员"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isBlank()) return null
        val sentences = cleaned.split(Regex("[。！？!?；;\\n]"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return sentences.firstOrNull { it.length >= 4 && !isMetaLine(it) }
            ?: sentences.firstOrNull { it.length >= 4 }
            ?: cleaned
    }

    /** “上交时间：12月16日 18:30” 这类纯元信息行不适合当标题 */
    private fun isMetaLine(sentence: String): Boolean {
        val hit = anchorWords.any { sentence.contains(it, ignoreCase = true) }
        return hit && dateLike.containsMatchIn(sentence) && sentence.length <= 40
    }

    private fun sanitizeTitle(input: String): String {
        var title = input
            .replace(Regex("\\[表情:[^]]*]"), " ")
            .replace(Regex("@全体成员|全体成员"), " ")
            .replace(numberPrefix, "")
            // 去掉“（不少于1500字，50分）”这类字数/分值说明，避免挤占标题
            .replace(Regex("[（(][^）)]{0,20}(?:字|分|分钟)[^）)]{0,10}[）)]\\s*$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('，', '。', '、', '；', ':', '：', '-', '—', '·')
        if (title.isEmpty()) return ""
        return title.take(22)
    }

    // ---------------------------------------------------------------- 日期

    internal fun findDate(text: String, today: LocalDate): LocalDate? {
        Regex("(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})[日号]?").find(text)?.let { match ->
            val year = match.groupValues[1].toInt()
            val month = match.groupValues[2].toInt()
            val day = match.groupValues[3].toInt()
            return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        }
        Regex("(\\d{1,2})月(\\d{1,2})[日号]").find(text)?.let { match ->
            return resolveMonthDay(
                match.groupValues[1].toInt(),
                match.groupValues[2].toInt(),
                today
            )
        }
        Regex("(?<!\\d)(\\d{1,2})[./](\\d{1,2})(?!\\d)").find(text)?.let { match ->
            val month = match.groupValues[1].toInt()
            val day = match.groupValues[2].toInt()
            if (month in 1..12 && day in 1..31) return resolveMonthDay(month, day, today)
        }
        when {
            text.contains("大后天") -> return today.plusDays(3)
            text.contains("后天") -> return today.plusDays(2)
            text.contains("明天") -> return today.plusDays(1)
            text.contains("今天") || text.contains("今晚") -> return today
        }
        Regex("下[周礼拜]([一二三四五六日天])").find(text)?.let { match ->
            val target = weekdayNames[match.groupValues[1]] ?: return null
            return nextWeekday(today, target, nextWeek = true)
        }
        Regex("[周礼拜]([一二三四五六日天])").find(text)?.let { match ->
            val target = weekdayNames[match.groupValues[1]] ?: return null
            return nextWeekday(today, target, nextWeek = false)
        }
        return null
    }

    internal fun resolveMonthDay(month: Int, day: Int, today: LocalDate): LocalDate? {
        var date = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
        // 今年已过去但不超过 90 天的日期仍按今年算（避免 11.23 被滚到明年）
        if (date.isBefore(today.minusDays(90))) {
            date = runCatching { LocalDate.of(today.year + 1, month, day) }.getOrNull() ?: return date
        }
        return date
    }

    private fun nextWeekday(today: LocalDate, target: Int, nextWeek: Boolean): LocalDate {
        return if (nextWeek) {
            val daysToNextMonday = 8 - today.dayOfWeek.value
            today.plusDays(daysToNextMonday + (target - 1).toLong())
        } else {
            val diff = (target - today.dayOfWeek.value + 7) % 7
            today.plusDays(diff.toLong())
        }
    }

    // ---------------------------------------------------------------- 时间

    internal fun findTime(text: String): LocalTime? {
        val match = Regex(
            "(上午|下午|晚上|中午|早上|凌晨)?\\s*(\\d{1,2})[:：点](\\d{1,2})?\\s*分?\\s*半?"
        ).find(text) ?: return null

        val meridiem = match.groupValues[1]
        var hour = match.groupValues[2].toIntOrNull() ?: return null
        var minute = match.groupValues[3].toIntOrNull() ?: 0
        if (match.value.contains("半")) minute = 30
        if (hour > 23 || minute > 59) return null

        when (meridiem) {
            "下午", "晚上" -> if (hour < 12) hour += 12
            "中午" -> if (hour < 12) hour = 12
        }
        return runCatching { LocalTime.of(hour, minute) }.getOrNull()
    }

    /** 时间段：18:30~19:00 / 18:30-19:00 / 18:30 至 19:00（A4） */
    private val rangeRegex = Regex(
        """(\d{1,2}\s*[:：点]\s*\d{1,2})\s*(?:[~～]|[-—–]|至|到)\s*(\d{1,2}\s*[:：点]\s*\d{1,2})"""
    )

    private fun timeOfToken(token: String): LocalTime? {
        val m = Regex("""(\d{1,2})\s*[:：点]\s*(\d{1,2})""").find(token) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h > 23 || min > 59) return null
        return runCatching { LocalTime.of(h, min) }.getOrNull()
    }

    internal fun findEndTime(text: String, start: LocalTime?, hasDate: Boolean): LocalTime? {
        if (!hasDate) return null
        val match = rangeRegex.find(text) ?: return null
        var end = timeOfToken(match.groupValues[2]) ?: return null

        // 区间前的“下午/晚上”修饰，避免 2:00~4:00 被当成凌晨
        val prefix = text.substring(maxOf(0, match.range.first - 8), match.range.first)
        if ((prefix.contains("下午") || prefix.contains("晚上")) && end.hour < 12) {
            end = end.plusHours(12)
        } else if (prefix.contains("中午") && end.hour < 12) {
            end = end.plusHours(12)
        }

        // 结束早于开始：可能是跨天，本解析器无法可靠判断，留空交给人工
        if (start != null && !end.isAfter(start)) return null
        return end
    }

    // ---------------------------------------------------------------- 地点

    private val locationPatterns = listOf(
        Regex("""(?:地点|教室|上课地点|会议地点|集合地点|考场)\s*[:：]?\s*([^\s，。；、]{2,20})"""),
        Regex("""(教\s*[0-9一二三四五六七八九十]{1,3}\s*[-－—]\s*\d{2,4})"""),
        Regex("""([A-Za-z]?\d{1,2}\s*[-－]\s*\d{3,4}\s*(?:教室|室)?)"""),
        Regex("""((?:图书馆|实验楼|教学楼|行政楼|宿舍楼|体育馆|报告厅|大礼堂|食堂|操场)[^\s，。；、]{0,10})"""),
        Regex("""(腾讯会议|钉钉会议|线上会议|云教室|雨课堂|线上)""")
    )

    internal fun findLocation(text: String): String? {
        for (pattern in locationPatterns) {
            val match = pattern.find(text) ?: continue
            val raw = match.groupValues.getOrNull(1).orEmpty().ifBlank { match.value }
            val cleaned = raw.trim().trim('，', '。', '；', ',', '.', '、', '：', ':', '（', '）', '(', ')')
            if (cleaned.length in 2..24) return cleaned.replace(Regex("\\s+"), "")
        }
        return null
    }
}
