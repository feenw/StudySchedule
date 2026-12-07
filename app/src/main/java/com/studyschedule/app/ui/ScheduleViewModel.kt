package com.studyschedule.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.studyschedule.app.data.ScheduleDedupe
import com.studyschedule.app.AppGraph
import com.studyschedule.app.ai.ExtractedSchedule
import com.studyschedule.app.ai.LlmClient
import com.studyschedule.app.ai.RuleBasedParser
import com.studyschedule.app.ai.TimeFormats
import com.studyschedule.app.calendar.CalendarWriter
import com.studyschedule.app.data.ImportRecordEntity
import com.studyschedule.app.data.ScheduleCategory
import com.studyschedule.app.data.ScheduleItemEntity
import com.studyschedule.app.sync.ExtractionSanitizer
import com.studyschedule.app.textimport.ClipboardSource
import com.studyschedule.app.textimport.QqMessage
import com.studyschedule.app.textimport.QqMergedMessageParser
import com.studyschedule.app.xuexitong.XuexitongClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class ImportInfo(val fromAi: Boolean, val duplicate: Boolean)

sealed interface ImportState {
    data object Idle : ImportState
    data object Parsing : ImportState
    data class Parsed(val fromAi: Boolean, val duplicate: Boolean) : ImportState
    data class Error(val message: String) : ImportState
}

sealed interface XuexitongState {
    data object Idle : XuexitongState
    data object NeedsLogin : XuexitongState
    data class Syncing(val progress: String) : XuexitongState
    data class Done(val count: Int) : XuexitongState
    data class Error(val message: String) : XuexitongState
}

class ScheduleViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppGraph.database.scheduleDao()
    private val importDao = AppGraph.database.importDao()
    private val settings = AppGraph.settings
    private val calendarWriter = CalendarWriter(app, settings)
    private val zone: ZoneId = ZoneId.systemDefault()

    val schedules = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _drafts = MutableStateFlow<List<DraftSchedule>>(emptyList())
    val drafts = _drafts.asStateFlow()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState = _importState.asStateFlow()

    private val _lastImportInfo = MutableStateFlow<ImportInfo?>(null)
    val lastImportInfo = _lastImportInfo.asStateFlow()

    private val _xuexitongState = MutableStateFlow<XuexitongState>(XuexitongState.Idle)
    val xuexitongState = _xuexitongState.asStateFlow()

    private val _xuexitongLoggedIn = MutableStateFlow(settings.xuexitongCookie.isNotBlank())
    val xuexitongLoggedIn = _xuexitongLoggedIn.asStateFlow()

    private var currentHash: String = ""
    private var nextLocalId: Long = 1L

    /** 首页导航消费一次后复位，避免返回时重复跳转确认页 */
    fun consumeParsed() {
        if (_importState.value is ImportState.Parsed) {
            _importState.value = ImportState.Idle
        }
    }

    fun dismissError() {
        if (_importState.value is ImportState.Error) {
            _importState.value = ImportState.Idle
        }
    }

    fun importFromClipboard() {
        if (_importState.value is ImportState.Parsing) return
        viewModelScope.launch {
            _importState.value = ImportState.Parsing
            val outcome = runCatching { doImport() }
            _importState.value = outcome.fold(
                onSuccess = { it },
                onFailure = { ImportState.Error("解析失败：${it.message ?: "未知错误"}") }
            )
        }
    }

    /** 打开 App 时自动解析剪贴板中新的 QQ 合并转发（同一内容只触发一次） */
    fun tryAutoImportClipboard() {
        if (!settings.autoImportClipboard) return
        if (_importState.value is ImportState.Parsing) return
        val raw = runCatching { ClipboardSource(getApplication()).read() }.getOrNull() ?: return
        if (raw.length < 12) return
        val parsed = runCatching { QqMergedMessageParser.parse(raw) }.getOrNull() ?: return
        val looksLikeForward = raw.contains("转发") || raw.contains("聊天记录") || parsed.messages.size >= 2
        if (!looksLikeForward) return
        val hash = sha256(raw)
        if (hash == settings.lastAutoImportHash) return
        settings.lastAutoImportHash = hash
        importFromClipboard()
    }

    private fun sha256(value: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private suspend fun doImport(): ImportState {
        val raw = ClipboardSource(getApplication()).read()
            ?: return ImportState.Error("剪贴板为空或内容太短。请先在 QQ 中长按合并转发的消息并复制。")

        val parsed = QqMergedMessageParser.parse(raw)
        if (parsed.messages.isEmpty()) {
            return ImportState.Error("未识别到群聊消息。请在 QQ 中「多选消息 → 合并转发」，再长按合并消息复制。")
        }

        currentHash = QqMergedMessageParser.textHash(parsed)
        val duplicate = importDao.find(currentHash) != null
        val today = LocalDate.now()
        val text = QqMergedMessageParser.normalizedText(parsed, settings.maxChars)

        var fromAi = false
        var extracted: List<ExtractedSchedule> = emptyList()

        if (!settings.privacyMode && settings.apiKey.isNotBlank()) {
            try {
                extracted = LlmClient(settings.apiBaseUrl, settings.apiKey, settings.modelName)
                    .extractSchedules(text, today)
                    .schedules
                    .filter { it.title.isNotBlank() }
                fromAi = extracted.isNotEmpty()
            } catch (_: Exception) {
                extracted = emptyList()
            }
        }

        if (extracted.isEmpty()) {
            extracted = RuleBasedParser.parse(parsed.messages, today)
            fromAi = false
        } else if (fromAi) {
            // AI 可能漏掉没有时间线索的 @全体成员 群公告，用规则解析补齐
            extracted = supplementBroadcastItems(extracted, parsed.messages, today)
        }

        if (extracted.isEmpty()) {
            val hint = if (settings.privacyMode) "隐私模式下仅做本地规则解析。" else "AI 与规则解析均未提取到日程。"
            return ImportState.Error("$hint 可在确认页手动添加日程。")
        }

        _drafts.value = extracted.map { item ->
            item.toDraft(fromAi, matchSourceMessage(item, parsed.messages))
        }
        _lastImportInfo.value = ImportInfo(fromAi, duplicate)
        return ImportState.Parsed(fromAi, duplicate)
    }

    /** 从解析结果回找对应的原始消息（用于回填发件人与发送时间） */
    private fun matchSourceMessage(item: ExtractedSchedule, messages: List<QqMessage>): QqMessage? {
        val quote = item.sourceQuote.orEmpty()
        if (quote.length < 4) return null
        val normalizedQuote = normalizeForMatch(quote)
        if (normalizedQuote.length < 4) return null
        val probe = normalizedQuote.take(20)
        return messages.firstOrNull { message ->
            val text = normalizeForMatch(message.text)
            text.contains(probe) || normalizedQuote.contains(text.take(20))
        }
    }

    /** 匹配用归一化：统一中英文标点、去掉空白，避免 AI 改写标点导致匹配失败 */
    private fun normalizeForMatch(text: String): String =
        text.replace('：', ':')
            .replace('“', '"')
            .replace('”', '"')
            .replace(Regex("[\\s\"'…。，,、]"), "")

    /** 补齐 AI 遗漏的 @全体成员 群公告 */
    private fun supplementBroadcastItems(
        items: List<ExtractedSchedule>,
        messages: List<QqMessage>,
        today: LocalDate
    ): List<ExtractedSchedule> {
        val broadcasts = messages.filter {
            it.text.contains("@全体成员") || it.text.contains("全体成员")
        }
        if (broadcasts.isEmpty()) return items

        val covered = items.mapNotNull { item ->
            normalizeForMatch(item.sourceQuote.orEmpty()).takeIf { it.length >= 4 }
        }
        val missing = broadcasts.filter { message ->
            val text = normalizeForMatch(message.text)
            covered.none { q -> text.contains(q.take(20)) || q.contains(text.take(20)) }
        }
        if (missing.isEmpty()) return items

        val extra = RuleBasedParser.parse(missing, today).map { it.copy(confidence = 0.3) }
        if (extra.isEmpty()) return items
        val existingTitles = items.map { it.title }.toSet()
        return items + extra.filterNot { it.title in existingTitles }
    }

    private fun ExtractedSchedule.toDraft(
        fromAi: Boolean,
        source: QqMessage?,
        origin: String? = null
    ): DraftSchedule {
        val hasTimePart = start?.contains(':') == true
        val startDateTime = TimeFormats.parseDateTime(start)
        val endDateTime = TimeFormats.parseDateTime(end)
        val timeUnknown = timeUnspecified || !hasTimePart
        return DraftSchedule(
            localId = nextLocalId++,
            title = title.take(40),
            date = startDateTime?.toLocalDate() ?: LocalDate.now().plusDays(1),
            time = if (timeUnknown) null else startDateTime?.toLocalTime(),
            timeUnknown = timeUnknown,
            endDate = endDateTime?.toLocalDate(),
            endTime = endDateTime?.toLocalTime(),
            location = location?.trim()?.takeIf { it.isNotBlank() },
            sourceQuote = sourceQuote?.take(120),
            sender = sender ?: source?.speaker,
            messageTime = source?.timeMillis,
            confidence = confidence.toFloat().coerceIn(0f, 1f),
            fromAi = fromAi,
            origin = origin,
            category = ScheduleCategory.normalize(category)
        )
    }

    fun updateDraft(updated: DraftSchedule) {
        _drafts.value = _drafts.value.map { if (it.localId == updated.localId) updated else it }
    }

    fun toggleDraft(localId: Long) {
        _drafts.value = _drafts.value.map {
            if (it.localId == localId) it.copy(include = !it.include) else it
        }
    }

    fun removeDraft(localId: Long) {
        _drafts.value = _drafts.value.filterNot { it.localId == localId }
    }

    /** 清空全部待写入日程（确认页「全部清除」） */
    fun clearDrafts() {
        _drafts.value = emptyList()
    }

    fun addManualDraft() {
        _drafts.value = _drafts.value + DraftSchedule(
            localId = nextLocalId++,
            title = "",
            date = LocalDate.now().plusDays(1),
            time = LocalTime.of(9, 0),
            timeUnknown = false,
            endDate = null,
            endTime = null,
            location = null,
            sourceQuote = null,
            confidence = 1f,
            fromAi = false,
            manual = true,
            category = ScheduleCategory.OTHER
        )
    }

    fun discardDrafts() {
        _drafts.value = emptyList()
        _lastImportInfo.value = null
    }

    fun confirmAndSave(onFinished: (Int) -> Unit) {
        val selected = _drafts.value.filter { it.include }
        if (selected.isEmpty()) return
        viewModelScope.launch {
            // 学习通属于"同步覆盖"数据：先清理旧的同源日程（含系统日历事件），避免重复与过期数据
            if (selected.any { it.origin == "xuexitong" }) {
                dao.getBySource("xuexitong").forEach { old ->
                    old.calendarEventId?.let { eventId ->
                        runCatching { calendarWriter.deleteEvent(eventId) }
                    }
                    dao.deleteById(old.id)
                }
            }
            var saved = 0
            for (draft in selected) {
                val timeSpecified = !draft.timeUnknown
                val startMillis: Long
                val endMillis: Long?
                if (timeSpecified) {
                    val start = draft.date.atTime(draft.time ?: LocalTime.of(9, 0))
                    val end = when {
                        draft.endDate != null && draft.endTime != null ->
                            draft.endDate.atTime(draft.endTime)
                        draft.endTime != null -> {
                            val sameDay = draft.date.atTime(draft.endTime)
                            if (sameDay.isAfter(start)) sameDay else sameDay.plusDays(1)
                        }
                        else -> null
                    }
                    startMillis = start.atZone(zone).toInstant().toEpochMilli()
                    endMillis = end?.atZone(zone)?.toInstant()?.toEpochMilli()
                } else {
                    // 时间未定：按全天事件处理，结束日缺省为开始日
                    startMillis = draft.date.atStartOfDay(zone).toInstant().toEpochMilli()
                    endMillis = (draft.endDate ?: draft.date)
                        .atStartOfDay(zone).toInstant().toEpochMilli()
                }
                var entity = ScheduleItemEntity(
                    title = draft.title.trim().ifBlank { "未命名日程" }.take(60),
                    startTime = startMillis,
                    endTime = endMillis,
                    location = draft.location?.trim()?.ifBlank { null },
                    sourceQuote = draft.sourceQuote?.take(200),
                    sender = draft.sender,
                    messageTime = draft.messageTime,
                    confidence = draft.confidence,
                    source = draft.origin ?: when {
                        draft.manual -> "manual"
                        draft.fromAi -> "qq-ai"
                        else -> "qq-rule"
                    },
                    category = ScheduleCategory.normalize(draft.category),
                    timeSpecified = timeSpecified,
                    unread = true
                )
                // 去重：同一起始时间 + 标题相似即视为已存在，跳过
                if (ScheduleDedupe.existsDuplicate(dao, entity)) {
                    continue
                }
                val eventId = runCatching { calendarWriter.insertEvent(entity) }.getOrNull()
                if (eventId != null) entity = entity.copy(calendarEventId = eventId)
                dao.insert(entity)
                saved++
            }
            if (currentHash.isNotBlank()) {
                importDao.insert(ImportRecordEntity(textHash = currentHash, itemCount = saved))
            }
            _drafts.value = emptyList()
            _lastImportInfo.value = null
            _importState.value = ImportState.Idle
            onFinished(saved)
        }
    }

    fun deleteSchedule(item: ScheduleItemEntity) {
        viewModelScope.launch {
            item.calendarEventId?.let { eventId ->
                runCatching { calendarWriter.deleteEvent(eventId) }
            }
            dao.deleteById(item.id)
        }
    }

    fun markRead(item: ScheduleItemEntity) {
        if (!item.unread) return
        viewModelScope.launch { dao.markRead(item.id) }
    }

    fun markAllRead() {
        viewModelScope.launch { dao.markAllRead() }
    }

    /**
     * 用户在详情弹窗点「修改」后保存的改动。
     * 同步更新数据库与系统日历：已有事件走 update（保留事件 ID 与提醒），
     * 事件已被系统日历删除或原本未同步时退化为新建。
     */
    fun updateSchedule(updated: ScheduleItemEntity) {
        viewModelScope.launch {
            val oldEventId = updated.calendarEventId
            val newEventId = runCatching {
                if (oldEventId != null) {
                    calendarWriter.updateEvent(oldEventId, updated)
                } else {
                    calendarWriter.insertEvent(updated)
                }
            }.getOrNull()
            // 日历写失败（如无权限）时保留原 ID，避免把已有事件“忘掉”
            dao.update(updated.copy(calendarEventId = newEventId ?: oldEventId))
        }
    }

    /** 给“日期不明确”的日程补日期（按全天处理） */
    fun setUndatedDate(item: ScheduleItemEntity, date: LocalDate) {
        viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            item.calendarEventId?.let { eventId ->
                runCatching { calendarWriter.deleteEvent(eventId) }
            }
            val updated = item.copy(
                startTime = start,
                endTime = start,
                timeSpecified = false,
                undated = false,
                notifiedStage = 0
            )
            val eventId = runCatching { calendarWriter.insertEvent(updated) }.getOrNull()
            dao.update(updated.copy(calendarEventId = eventId))
        }
    }

    // ---------- 学习通（M2） ----------

    fun saveXuexitongCookie(cookie: String) {
        val merged = cookie.trim()
        if (!(merged.contains("_uid=") || merged.contains("UID="))) {
            _xuexitongState.value = XuexitongState.Error("未检测到登录状态，请完成扫码登录后再点完成")
            return
        }
        settings.xuexitongCookie = merged
        _xuexitongLoggedIn.value = true
        _xuexitongState.value = XuexitongState.Idle
        // 登录成功后启用后台定时同步
        com.studyschedule.app.work.SyncScheduler.schedule(getApplication())
    }

    fun syncXuexitong() {
        if (_xuexitongState.value is XuexitongState.Syncing) return
        viewModelScope.launch {
            val cookie = settings.xuexitongCookie
            if (cookie.isBlank()) {
                _xuexitongState.value = XuexitongState.NeedsLogin
                return@launch
            }
            _xuexitongState.value = XuexitongState.Syncing("正在获取课程列表…")
            try {
                val client = XuexitongClient(cookie)
                val courses = client.fetchCourses()
                if (courses.isEmpty()) {
                    throw java.io.IOException("未获取到课程，请重新登录学习通")
                }
                val examWindows = runCatching { client.fetchExamWindows() }
                    .getOrDefault(emptyMap())

                val today = LocalDate.now()
                val collected = mutableListOf<DraftSchedule>()
                val limit = minOf(courses.size, 8)
                val dump = StringBuilder()
                dump.appendLine("courses=${courses.size} limit=$limit")
                courses.forEach { dump.appendLine("- ${it.name} | ${it.courseId}/${it.classId}/${it.cpi}") }
                courses.take(8).forEachIndexed { index, course ->
                    _xuexitongState.value = XuexitongState.Syncing(
                        "读取《${course.name}》 ${index + 1}/$limit …"
                    )
                    val pageText = runCatching {
                        client.fetchTasksText(
                            course,
                            examWindows = examWindows,
                            debugDir = getApplication<android.app.Application>().filesDir
                        )
                    }.getOrDefault("")
                    dump.appendLine("=== ${course.name} (${course.courseId}/${course.classId}) len=${pageText.length}")
                    dump.appendLine(pageText)
                    if (pageText.isNotBlank()) {
                        val items = ExtractionSanitizer.clean(
                            extractXuexitongTasks(pageText, course.name, today)
                        )
                        collected += items.map { item ->
                            item.toDraft(
                                fromAi = true,
                                source = QqMessage(course.name, ""),
                                origin = "xuexitong"
                            )
                        }
                    }
                }
                runCatching {
                    java.io.File(getApplication<android.app.Application>().filesDir, "last_sync.txt")
                        .writeText(dump.toString())
                }
                settings.xuexitongLastSync = System.currentTimeMillis()
                if (collected.isEmpty()) {
                    _xuexitongState.value = XuexitongState.Done(0)
                } else {
                    _drafts.value = collected
                    _lastImportInfo.value = ImportInfo(fromAi = true, duplicate = false)
                    _xuexitongState.value = XuexitongState.Done(collected.size)
                }
            } catch (e: Exception) {
                _xuexitongState.value = XuexitongState.Error("同步失败：${e.message ?: "未知错误"}")
            }
        }
    }

    private suspend fun extractXuexitongTasks(
        pageText: String,
        courseName: String,
        today: LocalDate
    ): List<ExtractedSchedule> {
        if (!settings.privacyMode && settings.apiKey.isNotBlank()) {
            val ai = runCatching {
                LlmClient(settings.apiBaseUrl, settings.apiKey, settings.modelName)
                    .extractXuexitongTasks(pageText, today)
                    .schedules
                    .filter { it.title.isNotBlank() }
            }.getOrNull()
            if (!ai.isNullOrEmpty()) return ai
        }
        // 规则兜底：按行解析
        val messages = pageText.lines()
            .filter { it.isNotBlank() }
            .map { QqMessage(courseName, it) }
        return RuleBasedParser.parse(messages, today)
    }
}
