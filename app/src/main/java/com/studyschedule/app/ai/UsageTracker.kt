package com.studyschedule.app.ai

import com.studyschedule.app.AppGraph

/** 记录 AI 请求次数与 token 用量（仅本机统计） */
object UsageTracker {

    fun record(promptTokens: Long, completionTokens: Long) {
        val settings = AppGraph.settings
        settings.llmRequests += 1
        settings.llmPromptTokens += promptTokens
        settings.llmCompletionTokens += completionTokens
    }

    fun reset() {
        val settings = AppGraph.settings
        settings.llmRequests = 0
        settings.llmPromptTokens = 0
        settings.llmCompletionTokens = 0
    }
}
