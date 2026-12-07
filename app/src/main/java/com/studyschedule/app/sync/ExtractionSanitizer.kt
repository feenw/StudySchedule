package com.studyschedule.app.sync

import com.studyschedule.app.ai.ExtractedSchedule

/** 清理学习通解析结果中的小节标题/重复项 */
object ExtractionSanitizer {

    private val noiseTitles = setOf(
        "作业原文", "考试原文", "作业列表", "考试列表",
        "作业时间", "考试时间", "作业时间（解析）", "考试时间（解析）",
        "作业", "考试", "任务列表", "作业列表（解析）"
    )

    fun clean(items: List<ExtractedSchedule>): List<ExtractedSchedule> =
        items.filter { item ->
            val title = item.title.trim()
            title.length >= 2 && title !in noiseTitles
        }.distinctBy { item ->
            val title = item.title.trim().lowercase()
            "$title|${item.start.orEmpty()}|${item.end.orEmpty()}"
        }
}
