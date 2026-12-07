package com.studyschedule.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "schedule_items")
data class ScheduleItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** 开始时间，epoch millis */
    val startTime: Long,
    /** 结束时间，epoch millis；null 表示按默认 1 小时处理 */
    val endTime: Long? = null,
    val location: String? = null,
    /** AI/规则提取所依据的原句 */
    val sourceQuote: String? = null,
    /** 置信度 0..1 */
    val confidence: Float = 0f,
    /** qq-ai | qq-rule | xuexitong | manual */
    val source: String = "manual",
    /** 分类：learning | sports | activity | lost_found | other */
    val category: String = ScheduleCategory.OTHER,
    /** false 表示只有日期、没有具体时间点（按全天事件处理） */
    val timeSpecified: Boolean = true,
    /** 原消息发送人（QQ 昵称） */
    val sender: String? = null,
    /** 原消息发送时间（仅在合并转发文本带时间戳时可得） */
    val messageTime: Long? = null,
    /** 写入系统日历后的事件 ID，用于删除时同步 */
    val calendarEventId: Long? = null,
    /** 已发送的提醒阶段：0 未提醒，1 三天，2 一天，3 三小时 */
    val notifiedStage: Int = 0,
    /** true 表示原文没有日期，等待用户补充 */
    val undated: Boolean = false,
    /** true 表示新导入、尚未查看 */
    val unread: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
