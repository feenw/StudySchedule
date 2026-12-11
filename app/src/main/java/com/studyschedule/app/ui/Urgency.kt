package com.studyschedule.app.ui

/** 截止提醒分级：无 / 橙色（临近）/ 红色（紧急） */
object Urgency {

    const val NONE = 0
    const val ORANGE = 1
    const val RED = 2

    private const val DAY_MS = 24L * 3600 * 1000

    /**
     * @param remainingMs 距离截止的毫秒数，null 或 <=0 表示无截止或已过期
     * @param redDays 红色阈值（天）
     * @param orangeDays 橙色阈值（天）
     */
    fun level(remainingMs: Long?, redDays: Int, orangeDays: Int): Int {
        if (remainingMs == null || remainingMs <= 0L) return NONE
        val orange = maxOf(orangeDays, redDays)
        return when {
            remainingMs <= redDays * DAY_MS -> RED
            remainingMs <= orange * DAY_MS -> ORANGE
            else -> NONE
        }
    }

    fun label(remainingMs: Long): String {
        val hours = remainingMs / 3_600_000L
        return if (hours < 24L) "今天截止" else "剩 ${hours / 24} 天截止"
    }

    /** 只有开始时间、没有截止时刻的事件用"开始"措辞 */
    fun startLabel(remainingMs: Long): String {
        val hours = remainingMs / 3_600_000L
        return if (hours < 24L) "今天开始" else "${hours / 24} 天后开始"
    }
}
