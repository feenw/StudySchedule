package com.studyschedule.app.ui

import com.studyschedule.app.data.ScheduleCategory
import java.time.LocalDate
import java.time.LocalTime

/** 确认页中可编辑的日程草稿（尚未写库/写日历） */
data class DraftSchedule(
    val localId: Long,
    val title: String,
    val date: LocalDate,
    /** 开始时间；timeUnknown 为 true 时忽略 */
    val time: LocalTime?,
    /** true 表示原文没有具体时间点，写为全天事件 */
    val timeUnknown: Boolean,
    /** 结束日期（跨天事件用，null 表示与开始同日） */
    val endDate: LocalDate?,
    /** 结束时间（null 表示不设结束） */
    val endTime: LocalTime?,
    val location: String?,
    val sourceQuote: String?,
    /** 原消息发送人 */
    val sender: String? = null,
    /** 原消息发送时间（epoch millis，可能为空） */
    val messageTime: Long? = null,
    val confidence: Float,
    val fromAi: Boolean,
    val manual: Boolean = false,
    /** 来源覆盖：qq-ai / qq-rule / xuexitong / manual；null 表示按 manual/fromAi 推断 */
    val origin: String? = null,
    val category: String = ScheduleCategory.OTHER,
    val include: Boolean = true
)
