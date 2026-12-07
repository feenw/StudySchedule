package com.studyschedule.app.textimport

import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

data class QqMessage(
    val speaker: String,
    val text: String,
    /** 原消息发送时间（仅在文本带时间戳时可得） */
    val timeMillis: Long? = null,
    /**
     * 逐行正文，保持原始阅读顺序。图片 OCR 场景用于锚定标题（A3）；
     * 纯文本消息留空，解析器会回退到“第一句”逻辑。
     */
    val lines: List<String> = emptyList()
)

data class QqMergedMessage(
    val rawText: String,
    val messages: List<QqMessage>
)

/**
 * 解析从 QQ「合并转发」消息复制出来的文本。
 *
 * 兼容的常见形态：
 *   多条消息
 *   2026-11-29 12:47
 *   张三: 明天下午2点开会
 *   昨天 09:15
 *   李四: 收到
 *
 * 时间戳行会作为下一条消息的发送时间；若文本不含时间戳（常见），
 * 消息的 timeMillis 为 null，由详情页标注"未提供"。
 */
object QqMergedMessageParser {

    private val headerRegex = Regex(
        "^(多条消息|查看\\d+条转发消息|聊天记录|消息记录|转发消息)\\s*$"
    )

    private val dateTimeRe = Regex(
        "^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})[ T](\\d{1,2}):(\\d{2})(?::(\\d{2}))?$"
    )
    private val dateOnlyRe = Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})$")
    private val relativeRe = Regex("^(昨天|前天|今天)\\s+(\\d{1,2}):(\\d{2})$")
    private val weekdayRe = Regex("^(?:星期|周|礼拜)([一二三四五六日天])\\s+(\\d{1,2}):(\\d{2})$")
    private val timeOnlyRe = Regex("^(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$")

    private val weekdayMap = mapOf(
        "一" to 1, "二" to 2, "三" to 3, "四" to 4,
        "五" to 5, "六" to 6, "日" to 7, "天" to 7
    )

    private val speakerRegex = Regex("^(.{1,24}?)\\s*[:：]\\s*(.*)$")

    fun parse(raw: String): QqMergedMessage {
        val messages = mutableListOf<QqMessage>()
        var pendingTime: Long? = null

        for (rawLine in raw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (headerRegex.matches(line)) continue

            if (isTimestamp(line)) {
                pendingTime = parseTimestamp(line)
                continue
            }

            if (line.startsWith("http://") || line.startsWith("https://")) {
                appendToLast(messages, line)
                continue
            }

            val match = speakerRegex.find(line)
            if (match != null) {
                val speaker = match.groupValues[1].trim()
                val text = match.groupValues[2].trim()
                val last = messages.lastOrNull()
                if (last != null && last.speaker == speaker && last.text.length + text.length < 800) {
                    messages[messages.size - 1] = last.copy(text = last.text + "\n" + text)
                } else {
                    messages.add(QqMessage(speaker, text, pendingTime))
                    pendingTime = null
                }
            } else {
                appendToLast(messages, line)
            }
        }
        // 兜底：若文本里没有任何「昵称: 内容」行（其他版本的复制格式），
        // 整段作为一个消息交给后续解析，避免直接失败。
        if (messages.isEmpty() && raw.trim().length >= 8) {
            messages.add(QqMessage("群聊内容", raw.trim()))
        }
        return QqMergedMessage(raw, messages)
    }

    private fun isTimestamp(line: String): Boolean =
        dateTimeRe.matches(line) || dateOnlyRe.matches(line) ||
            relativeRe.matches(line) || weekdayRe.matches(line) ||
            timeOnlyRe.matches(line)

    private fun parseTimestamp(line: String): Long? {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()

        dateTimeRe.find(line)?.let { m ->
            return runCatching {
                LocalDateTime.of(
                    m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                    m.groupValues[4].toInt(), m.groupValues[5].toInt(),
                    m.groupValues[6].toIntOrNull() ?: 0
                ).atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
        dateOnlyRe.find(line)?.let { m ->
            return runCatching {
                LocalDate.of(
                    m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()
                ).atStartOfDay(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
        relativeRe.find(line)?.let { m ->
            val days = when (m.groupValues[1]) {
                "昨天" -> -1L
                "前天" -> -2L
                else -> 0L
            }
            return runCatching {
                today.plusDays(days)
                    .atTime(LocalTime.of(m.groupValues[2].toInt(), m.groupValues[3].toInt()))
                    .atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
        weekdayRe.find(line)?.let { m ->
            val target = weekdayMap[m.groupValues[1]] ?: return null
            val diff = (target - today.dayOfWeek.value + 7) % 7
            return runCatching {
                today.plusDays(diff.toLong())
                    .atTime(LocalTime.of(m.groupValues[2].toInt(), m.groupValues[3].toInt()))
                    .atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
        timeOnlyRe.find(line)?.let { m ->
            return runCatching {
                today.atTime(LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt()))
                    .atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()
        }
        return null
    }

    private fun appendToLast(messages: MutableList<QqMessage>, line: String) {
        val last = messages.lastOrNull() ?: return
        messages[messages.size - 1] = last.copy(text = last.text + "\n" + line)
    }

    /** 发送给 AI 的归一化文本，超长截断 */
    fun normalizedText(message: QqMergedMessage, maxChars: Int = 6000): String {
        val joined = message.messages.joinToString("\n") { "${it.speaker}: ${it.text}" }
        return if (joined.length > maxChars) joined.take(maxChars) + "\n…（内容过长，已截断）" else joined
    }

    /** 基于归一化文本计算去重哈希 */
    fun textHash(message: QqMergedMessage): String {
        val normalized = normalizedText(message, maxChars = 100_000)
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
