package com.studyschedule.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.studyschedule.app.data.ScheduleCategory
import com.studyschedule.app.data.ScheduleItemEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 首页详情弹窗点「修改」后打开的编辑框。
 *
 * 字段与确认页（[ConfirmScreen] 的 DraftCard）保持一致：标题、分类、时间未定、
 * 日期、开始/结束时间、地点。保存时直接产出更新后的实体，由
 * [ScheduleViewModel.updateSchedule] 负责同步数据库与系统日历。
 */
@Composable
fun EditScheduleDialog(
    item: ScheduleItemEntity,
    onDismiss: () -> Unit,
    onSave: (ScheduleItemEntity) -> Unit
) {
    val zone = remember(item.id) { ZoneId.systemDefault() }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }

    val startDateTime = remember(item.id) {
        Instant.ofEpochMilli(item.startTime).atZone(zone).toLocalDateTime()
    }
    val endDateTime = remember(item.id) {
        item.endTime?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
    }

    var title by remember(item.id) { mutableStateOf(item.title) }
    var category by remember(item.id) { mutableStateOf(item.category) }
    var timeUnknown by remember(item.id) { mutableStateOf(!item.timeSpecified) }
    var dateText by remember(item.id) { mutableStateOf(startDateTime.toLocalDate().toString()) }
    var timeText by remember(item.id) {
        mutableStateOf(if (item.timeSpecified) startDateTime.toLocalTime().format(timeFormatter) else "")
    }
    var endDateText by remember(item.id) {
        val endDate = endDateTime?.toLocalDate()
        mutableStateOf(
            if (!item.timeSpecified && endDate != null && endDate != startDateTime.toLocalDate()) {
                endDate.toString()
            } else {
                ""
            }
        )
    }
    var endTimeText by remember(item.id) {
        mutableStateOf(
            if (item.timeSpecified && endDateTime != null) {
                endDateTime.toLocalTime().format(timeFormatter)
            } else {
                ""
            }
        )
    }
    var location by remember(item.id) { mutableStateOf(item.location.orEmpty()) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }

    fun save() {
        val date = parseDateInput(dateText)
        if (date == null) {
            error = "日期格式应为 2026-12-05"
            return
        }
        if (title.isBlank()) {
            error = "标题不能为空"
            return
        }
        if (timeUnknown) {
            val endDate = if (endDateText.isBlank()) date else parseDateInput(endDateText)
            if (endDate == null) {
                error = "结束日期格式不正确"
                return
            }
            if (endDate.isBefore(date)) {
                error = "结束日期不能早于开始日期"
                return
            }
            val startMillis = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val endMillis = endDate.atStartOfDay(zone).toInstant().toEpochMilli()
            onSave(
                item.copy(
                    title = title.trim().take(60),
                    category = category,
                    startTime = startMillis,
                    endTime = endMillis,
                    location = location.trim().ifBlank { null },
                    timeSpecified = false,
                    undated = false,
                    notifiedStage = 0
                )
            )
            return
        }

        val time = parseTimeInput(timeText)
        if (time == null) {
            error = "开始时间格式应为 18:30"
            return
        }
        val endDate = if (endDateText.isBlank()) date else parseDateInput(endDateText)
        if (endDate == null) {
            error = "结束日期格式不正确"
            return
        }
        val endTime = if (endTimeText.isBlank()) null else parseTimeInput(endTimeText)
        if (endTimeText.isNotBlank() && endTime == null) {
            error = "结束时间格式应为 19:00"
            return
        }

        val start = date.atTime(time)
        if (endDate.isBefore(date)) {
            error = "结束日期不能早于开始日期"
            return
        }
        val end = endTime?.let { endDate.atTime(it) }
        if (end != null && !end.isAfter(start)) {
            error = "结束时间需晚于开始时间"
            return
        }

        onSave(
            item.copy(
                title = title.trim().take(60),
                category = category,
                startTime = start.atZone(zone).toInstant().toEpochMilli(),
                endTime = end?.atZone(zone)?.toInstant()?.toEpochMilli(),
                location = location.trim().ifBlank { null },
                timeSpecified = true,
                undated = false,
                notifiedStage = 0
            )
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改日程") },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it.take(60)
                        error = null
                    },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("分类", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ScheduleCategory.ALL.forEach { key ->
                        FilterChip(
                            selected = category == key,
                            onClick = { category = key },
                            label = { Text(ScheduleCategory.label(key)) }
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("时间未定")
                        Text(
                            text = "勾选后写为全天事件",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = timeUnknown,
                        onCheckedChange = {
                            timeUnknown = it
                            error = null
                        }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dateText,
                        onValueChange = {
                            dateText = it
                            error = null
                        },
                        label = { Text("日期") },
                        placeholder = { Text("2026-12-16") },
                        singleLine = true,
                        isError = parseDateInput(dateText) == null,
                        modifier = Modifier.weight(1f)
                    )
                    if (!timeUnknown) {
                        OutlinedTextField(
                            value = timeText,
                            onValueChange = {
                                timeText = it
                                error = null
                            },
                            label = { Text("开始时间") },
                            placeholder = { Text("18:30") },
                            singleLine = true,
                            isError = parseTimeInput(timeText) == null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = endDateText,
                        onValueChange = {
                            endDateText = it
                            error = null
                        },
                        label = { Text("结束日期（可选）") },
                        placeholder = { Text("跨天填写") },
                        singleLine = true,
                        isError = endDateText.isNotBlank() && parseDateInput(endDateText) == null,
                        modifier = Modifier.weight(1f)
                    )
                    if (!timeUnknown) {
                        OutlinedTextField(
                            value = endTimeText,
                            onValueChange = {
                                endTimeText = it
                                error = null
                            },
                            label = { Text("结束时间（可选）") },
                            placeholder = { Text("19:00") },
                            singleLine = true,
                            isError = endTimeText.isNotBlank() && parseTimeInput(endTimeText) == null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("地点（可选）") },
                    placeholder = { Text("教3-203") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun parseDateInput(text: String): LocalDate? =
    runCatching { LocalDate.parse(text.trim()) }.getOrNull()

private fun parseTimeInput(text: String): LocalTime? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    runCatching { return LocalTime.parse(trimmed) }
    return runCatching {
        val parts = trimmed.split(":")
        LocalTime.of(parts[0].toInt(), parts.getOrNull(1)?.toIntOrNull() ?: 0)
    }.getOrNull()
}
