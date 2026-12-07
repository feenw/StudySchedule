package com.studyschedule.app.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Serializable
data class ExtractedSchedule(
    val title: String = "",
    val start: String? = null,
    val end: String? = null,
    val location: String? = null,
    @SerialName("source_quote") val sourceQuote: String? = null,
    /** learning | sports | activity | lost_found | other */
    val category: String = "other",
    /** 原消息发送人（发言人昵称） */
    val sender: String? = null,
    /** true 表示原文只给了日期、没给具体时间点 */
    @SerialName("time_unspecified") val timeUnspecified: Boolean = false,
    /** true 表示原文完全没有日期，需要用户补充 */
    val undated: Boolean = false,
    val confidence: Double = 0.5
)

@Serializable
data class ExtractionResult(
    val schedules: List<ExtractedSchedule> = emptyList()
)

/**
 * AI 与规则解析共用的时间格式容错解析：
 * 支持 "2026-12-05T18:00"、空格分隔、"yyyy-MM-dd"（按截止语义取当天 23:59）等。
 */
object TimeFormats {

    private val dateTimePatterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy/MM/dd HH:mm",
        "yyyy.M.d HH:mm"
    )

    private val dateOnlyPatterns = listOf("yyyy-MM-dd", "yyyy/MM/dd", "yyyy.M.d")

    fun parseDateTime(value: String?): LocalDateTime? {
        if (value.isNullOrBlank() || value == "null") return null
        val text = value.trim()
        for (pattern in dateTimePatterns) {
            runCatching {
                return LocalDateTime.parse(text, DateTimeFormatter.ofPattern(pattern))
            }
        }
        for (pattern in dateOnlyPatterns) {
            runCatching {
                val date = LocalDate.parse(text, DateTimeFormatter.ofPattern(pattern))
                return date.atTime(23, 59)
            }
        }
        return null
    }
}
