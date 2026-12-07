package com.studyschedule.app.bot

import android.content.Context
import android.util.Log
import com.studyschedule.app.data.ScheduleDedupe
import com.studyschedule.app.AppGraph
import com.studyschedule.app.ai.ExtractedSchedule
import com.studyschedule.app.ai.LlmClient
import com.studyschedule.app.ai.RuleBasedParser
import com.studyschedule.app.calendar.CalendarWriter
import com.studyschedule.app.notify.Notifications
import com.studyschedule.app.sync.TaskPlanner
import com.studyschedule.app.textimport.QqMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate

/**
 * 机器人消息 → 按“消息块”合并图片 OCR 与上下文文字 → 规则解析 → 写库/日历。
 * 同一块内的图片和文字会合并成一条消息，避免一个任务被拆成多条、时间信息丢失。
 *
 * 图片处理链路（2026-12 改造）：
 *   1. B1（可选开关）：整图直接交多模态模型；
 *   2. 否则本地 ML Kit OCR（A1 逐行 + 坐标）→ 版面软过滤（A2，只标记不删除）
 *      → 规则解析（A3 锚定标题 / A4 结束时间与地点）；
 *   3. B2：若主题/时间/地点仍不明确，把**完整 OCR 原文**交给 LLM 做结构化兜底。
 */
class BotMessageProcessor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seenPrefs = context.getSharedPreferences("qq_bot_seen", Context.MODE_PRIVATE)

    private val imageUrlRegex = Regex("URL:(https://multimedia\\.nt\\.qq\\.com\\.cn/download\\?[^\\s\\\\]+)")
    private val blockRegex = Regex("={2,}\\s*消息\\s*\\d+\\s*={2,}")

    private data class Block(
        val sender: String,
        val text: String,
        val urls: List<String>
    )

    /** OCR 结果：text 为全文（正文在前、界面行在后，一字不删）；lines 仅正文，用于挑标题 */
    private data class OcrText(val text: String, val lines: List<String>) {
        val isBlank: Boolean get() = text.isBlank()
    }

    fun onEvent(type: String, data: JSONObject) {
        scope.launch {
            runCatching { process(data) }
                .onFailure { Log.e("QqBot", "process failed: ${it.message}", it) }
        }
    }

    private suspend fun process(data: JSONObject) {
        val messageId = data.optString("id").ifBlank { return }
        if (seen(messageId)) return

        val content = data.optString("content")
        val author = data.optJSONObject("author")
        val sender = author?.optString("username").orEmpty().ifBlank { "QQ 机器人" }
        val openId = author?.optString("user_openid").orEmpty()
        if (openId.isNotBlank()) {
            QqBotRuntime.lastUserOpenId = openId
            AppGraph.settings.botLastOpenId = openId
        }

        val trimmed = content.trim()
        if (trimmed == "退出" || trimmed == "停止" || trimmed == "关闭机器人") {
            runCatching {
                QqBotApi.replyC2C(openId, messageId, "已停止后台同步，需要时打开 App 即可重新启动")
            }
            context.stopService(android.content.Intent(context, QqBotService::class.java))
            markSeen(messageId)
            return
        }

        val attachments = mutableListOf<String>()
        data.optJSONArray("attachments")?.let { array ->
            for (index in 0 until array.length()) {
                val url = array.optJSONObject(index)?.optString("url").orEmpty()
                if (url.isNotBlank()) attachments += url
            }
        }

        val blocks = parseBlocks(content, attachments)
        if (blocks.isEmpty()) return

        val messages = buildMessages(blocks, sender)
        if (messages.isEmpty()) return

        val settings = AppGraph.settings
        val aiReady = settings.apiKey.isNotBlank() && !settings.privacyMode
        // B1 走独立配置：三项留空时回退到文本接口
        val (visionBase, visionKey, visionModel) = settings.resolvedVision()
        val visionReady = settings.visionImageEnabled && visionKey.isNotBlank() && !settings.privacyMode
        val today = LocalDate.now()

        val allUrls = blocks.flatMap { it.urls }.distinct()
        var parsed: List<ExtractedSchedule> = emptyList()
        var usedVision = false

        // B1：整图交给多模态模型（设置里可开关，可用和文本解析不同的服务）
        if (visionReady && allUrls.isNotEmpty()) {
            val visionResult = runVision(allUrls, today, visionBase, visionKey, visionModel)
            if (visionResult.isNotEmpty()) {
                parsed = visionResult
                usedVision = true
            }
        }

        if (!usedVision) {
            // 用户主动发给机器人的内容：长文本即使没日期也保留，避免"发了却没反应"
            val ruleResult = RuleBasedParser.parse(messages, today, keepLongUndated = true)
            parsed = ruleResult

            // B2：主题/时间/地点不明确时，用完整 OCR 原文交给 LLM 结构化
            if (aiReady && needsRefinement(messages, ruleResult)) {
                val refined = refineWithLlm(messages, today)
                if (!refined.isNullOrEmpty()) {
                    Log.i("QqBot", "B2 refined ${ruleResult.size} -> ${refined.size}")
                    parsed = refined
                }
            }
        }

        parsed = parsed.distinctBy { it.title.take(12) }
        Log.i(
            "QqBot",
            "msg=$messageId blocks=${blocks.size} parsed=${parsed.size} vision=$usedVision"
        )

        if (parsed.isNotEmpty()) {
            val dao = AppGraph.database.scheduleDao()
            val calendar = CalendarWriter(context, AppGraph.settings)
            parsed.forEach { item ->
                val entity = TaskPlanner.toEntity(item, sender, source = "qq-bot")
                if (ScheduleDedupe.existsDuplicate(dao, entity)) return@forEach
                var toInsert = entity
                val eventId = runCatching { calendar.insertEvent(toInsert) }.getOrNull()
                if (eventId != null) toInsert = toInsert.copy(calendarEventId = eventId)
                dao.insert(toInsert)
            }
            Notifications.showBotPull(context, parsed.size)
        }

        val undatedCount = parsed.count { it.undated }
        val reply = when {
            parsed.isEmpty() -> "已收到，但没识别到日程（需要包含日期和时间）"
            undatedCount == parsed.size -> "已收到 ${parsed.size} 条，时间等信息未定，请在首页「时间等信息未定」里补充"
            undatedCount > 0 -> "已记录 ${parsed.size - undatedCount} 条日程，另有 $undatedCount 条时间等信息未定"
            else -> "已记录 ${parsed.size} 条日程，可打开「学习日程助手」查看"
        }
        runCatching { QqBotApi.replyC2C(openId, messageId, reply) }
        markSeen(messageId)
    }

    /** 逐块处理：块内文字与图片 OCR 合并，避免一个任务被拆成多条 */
    private suspend fun buildMessages(blocks: List<Block>, fallbackSender: String): List<QqMessage> {
        val messages = mutableListOf<QqMessage>()
        var lastIndex = -1
        for (block in blocks) {
            val ocr = ocrFor(block.urls)
            val text = cleanLine(block.text)
            val speaker = block.sender.ifBlank { fallbackSender }
            when {
                text.isNotBlank() && !ocr.isBlank -> {
                    messages += QqMessage(
                        speaker,
                        "$text ${ocr.text}",
                        lines = listOf(text) + ocr.lines
                    )
                    lastIndex = messages.size - 1
                }
                text.isNotBlank() -> {
                    messages += QqMessage(speaker, text)
                    lastIndex = messages.size - 1
                }
                !ocr.isBlank && lastIndex >= 0 -> {
                    val prev = messages[lastIndex]
                    messages[lastIndex] = prev.copy(
                        text = prev.text + " " + ocr.text,
                        lines = prev.lines + ocr.lines
                    )
                }
                !ocr.isBlank -> {
                    messages += QqMessage(speaker, ocr.text, lines = ocr.lines)
                    lastIndex = messages.size - 1
                }
            }
        }
        return messages
    }

    /** 解析合并转发：每个“消息 N”一块，块内保留文字与图片 URL */
    private fun parseBlocks(content: String, attachments: List<String>): List<Block> {
        if (!content.contains("消息 ")) {
            val urls = imageUrlRegex.findAll(content).map { it.groupValues[1] }.toList() + attachments
            val text = cleanLine(content)
            return if (text.isBlank() && urls.isEmpty()) emptyList()
            else listOf(Block("", text, urls))
        }
        val result = mutableListOf<Block>()
        val rawBlocks = content.replace("[群聊的聊天记录]", "")
            .split(blockRegex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        for (block in rawBlocks) {
            var sender = ""
            val text = StringBuilder()
            val urls = mutableListOf<String>()
            imageUrlRegex.findAll(block).forEach { urls += it.groupValues[1] }
            for (rawLine in block.lines()) {
                var line = rawLine.trim()
                if (line.isEmpty()) continue
                if (line.startsWith("[发送者]")) {
                    sender = line.removePrefix("[发送者]").trim()
                    continue
                }
                if (line.startsWith("[附件")) continue
                if (line.startsWith("[表情")) continue
                if (line.startsWith("[消息内容]")) line = line.removePrefix("[消息内容]").trim()
                if (line.startsWith("URL:")) continue
                if (line.isBlank()) continue
                text.append(line).append(' ')
            }
            result += Block(sender, text.toString().trim(), urls)
        }
        if (attachments.isNotEmpty() && result.isNotEmpty()) {
            val last = result.removeAt(result.lastIndex)
            result += last.copy(urls = last.urls + attachments)
        }
        return result
    }

    /**
     * 图片 → 结构化逐行 OCR。
     * A2 的软过滤只改变「正文 / 界面」的分类：界面行被排到全文末尾、并排除出标题候选，
     * 但一个字符都不会删除。
     */
    private suspend fun ocrFor(urls: List<String>): OcrText {
        if (urls.isEmpty()) return OcrText("", emptyList())
        val texts = mutableListOf<String>()
        val contentLines = mutableListOf<String>()
        urls.distinctBy { fileId(it) }.take(6).forEach { url ->
            val bitmap = MlKitOcr.download(url) ?: return@forEach
            val result = MlKitOcr.recognizeStructured(bitmap)
            if (result.isEmpty) return@forEach
            val split = OcrLayout.split(result)
            if (split.isEmpty) return@forEach
            val joined = OcrLayout.joinForParsing(split)
            if (joined.isNotBlank()) {
                texts += joined
                contentLines += split.content
            }
            Log.i(
                "QqBot",
                "ocr lines=${result.lines.size} content=${split.content.size} chrome=${split.chrome.size}"
            )
        }
        if (texts.isEmpty()) return OcrText("", emptyList())
        return OcrText(
            texts.joinToString(" ").replace(Regex("\\s+"), " ").trim(),
            contentLines
        )
    }

    /**
     * B2 触发条件：只对含 OCR 行的消息生效。
     * 命中任一即认为“不明确”：没解析出东西 / 标题像界面文字 / 缺日期 / 缺时刻 /
     * 原文里明显提到地点却没提取到。
     */
    private fun needsRefinement(messages: List<QqMessage>, parsed: List<ExtractedSchedule>): Boolean {
        if (messages.none { it.lines.isNotEmpty() }) return false
        if (parsed.isEmpty()) return true
        val fullText = messages.joinToString(" ") { it.text }
        val locationMentioned = Regex("(教\\s*\\d|教室|教学楼|报告厅|礼堂|考场|地点)").containsMatchIn(fullText)
        return parsed.any { item ->
            val titleSuspicious = item.title.length < 3 || OcrLayout.looksLikeUiText(item.title)
            val locationMissing = item.location.isNullOrBlank() && locationMentioned
            titleSuspicious || item.undated || item.timeUnspecified || locationMissing
        }
    }

    private suspend fun refineWithLlm(
        messages: List<QqMessage>,
        today: LocalDate
    ): List<ExtractedSchedule>? {
        val settings = AppGraph.settings
        val fullText = messages.joinToString("\n") { it.text }
        if (fullText.isBlank()) return null
        return runCatching {
            LlmClient(settings.apiBaseUrl, settings.apiKey, settings.modelName)
                .extractFromOcr(fullText.take(settings.maxChars), today)
                .schedules
        }.onFailure { Log.w("QqBot", "B2 refine failed: ${it.message}") }.getOrNull()
    }

    private suspend fun runVision(
        urls: List<String>,
        today: LocalDate,
        baseUrl: String,
        apiKey: String,
        model: String
    ): List<ExtractedSchedule> {
        val url = urls.firstOrNull() ?: return emptyList()
        val bitmap = MlKitOcr.download(url) ?: return emptyList()
        val base64 = ImagePayload.toBase64Jpeg(bitmap) ?: return emptyList()
        val result = runCatching {
            LlmClient(baseUrl, apiKey, model)
                .extractFromImage(base64, today)
                .schedules
        }
        result.onFailure { Log.w("QqBot", "B1 vision failed: ${it.message}") }
        return result.getOrNull().orEmpty()
    }

    private fun cleanLine(text: String): String =
        text.replace(Regex("\\[群聊的聊天记录]"), "")
            .replace(blockRegex, " ")
            .replace(Regex("\\[发送者][^\\n]*"), " ")
            .replace(Regex("\\[表情:[^]]*]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun fileId(url: String): String =
        Regex("[?&]fileid=([^&]+)").find(url)?.groupValues?.get(1) ?: url

    private fun seen(id: String): Boolean =
        seenPrefs.getStringSet("ids", emptySet())?.contains(id) == true

    private fun markSeen(id: String) {
        val ids = seenPrefs.getStringSet("ids", emptySet())?.toMutableSet() ?: mutableSetOf()
        ids.add(id)
        while (ids.size > 200) ids.remove(ids.first())
        seenPrefs.edit().putStringSet("ids", ids).apply()
    }
}
