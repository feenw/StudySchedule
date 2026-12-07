package com.studyschedule.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.studyschedule.app.data.ScheduleCategory
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmScreen(viewModel: ScheduleViewModel, onDone: () -> Unit) {
    val drafts by viewModel.drafts.collectAsState()
    val lastImportInfo by viewModel.lastImportInfo.collectAsState()
    var savedCount by remember { mutableStateOf<Int?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            viewModel.confirmAndSave { savedCount = it }
        }
    }

    fun requestSave() {
        val required = arrayOf(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR
        )
        val granted = required.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            viewModel.confirmAndSave { savedCount = it }
        } else {
            permissionLauncher.launch(required)
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清除全部待写入日程？") },
            text = { Text("将清空当前列表中的 ${drafts.size} 条草稿，此操作不会影响已写入的日程。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearDrafts()
                    showClearConfirm = false
                }) { Text("清除") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("确认日程") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.Default.Close, contentDescription = "关闭")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (savedCount != null) {
            SavedPanel(
                count = savedCount ?: 0,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                onDone = onDone
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    lastImportInfo?.let { info ->
                        item {
                            Text(
                                text = if (info.duplicate) {
                                    "提示：该内容此前已导入过，注意避免重复"
                                } else {
                                    "解析完成（${if (info.fromAi) "AI 提取" else "规则/手动"}）"
                                },
                                color = if (info.duplicate) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (drafts.isEmpty()) {
                        item {
                            Text(
                                text = "没有待确认的日程。",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(drafts, key = { it.localId }) { draft ->
                        DraftCard(
                            draft = draft,
                            onUpdate = viewModel::updateDraft,
                            onToggle = { viewModel.toggleDraft(draft.localId) },
                            onRemove = { viewModel.removeDraft(draft.localId) }
                        )
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = viewModel::addManualDraft) {
                                Text("添加一条")
                            }
                            OutlinedButton(
                                onClick = { showClearConfirm = true },
                                enabled = drafts.isNotEmpty()
                            ) {
                                Text("全部清除")
                            }
                        }
                    }
                }
                Button(
                    onClick = { requestSave() },
                    enabled = drafts.any { it.include },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Text("写入系统日历（${drafts.count { it.include }} 项）")
                }
            }
        }
    }
}

@Composable
private fun DraftCard(
    draft: DraftSchedule,
    onUpdate: (DraftSchedule) -> Unit,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    var dateText by remember(draft.localId) { mutableStateOf(draft.date.toString()) }
    var timeText by remember(draft.localId) { mutableStateOf(draft.time?.toString() ?: "") }
    var endDateText by remember(draft.localId) { mutableStateOf(draft.endDate?.toString() ?: "") }
    var endTimeText by remember(draft.localId) { mutableStateOf(draft.endTime?.toString() ?: "") }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = draft.include, onCheckedChange = { onToggle() })
                Text(
                    text = when {
                        draft.manual -> "手动"
                        draft.fromAi -> "AI 提取"
                        else -> "规则"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "置信 ${(draft.confidence * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "移除")
                }
            }
            OutlinedTextField(
                value = draft.title,
                onValueChange = { onUpdate(draft.copy(title = it.take(60))) },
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
                        selected = draft.category == key,
                        onClick = { onUpdate(draft.copy(category = key)) },
                        label = { Text(ScheduleCategory.label(key)) }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("时间未定")
                    Text(
                        text = "原文只给日期时勾选，将写入全天事件",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = draft.timeUnknown,
                    onCheckedChange = { onUpdate(draft.copy(timeUnknown = it)) }
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { text ->
                        dateText = text
                        parseDateInput(text)?.let { onUpdate(draft.copy(date = it)) }
                    },
                    label = { Text("日期") },
                    placeholder = { Text("2026-12-05") },
                    singleLine = true,
                    isError = parseDateInput(dateText) == null,
                    modifier = Modifier.weight(1f)
                )
                if (!draft.timeUnknown) {
                    OutlinedTextField(
                        value = timeText,
                        onValueChange = { text ->
                            timeText = text
                            parseTimeInput(text)?.let { onUpdate(draft.copy(time = it)) }
                        },
                        label = { Text("开始时间") },
                        placeholder = { Text("18:00") },
                        singleLine = true,
                        isError = timeText.isNotBlank() && parseTimeInput(timeText) == null,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (!draft.timeUnknown) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = endDateText,
                        onValueChange = { text ->
                            endDateText = text
                            onUpdate(
                                draft.copy(
                                    endDate = if (text.isBlank()) null else parseDateInput(text)
                                )
                            )
                        },
                        label = { Text("结束日期（可选）") },
                        placeholder = { Text("跨天时填写") },
                        singleLine = true,
                        isError = endDateText.isNotBlank() && parseDateInput(endDateText) == null,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endTimeText,
                        onValueChange = { text ->
                            endTimeText = text
                            onUpdate(
                                draft.copy(
                                    endTime = if (text.isBlank()) null else parseTimeInput(text)
                                )
                            )
                        },
                        label = { Text("结束时间（可选）") },
                        placeholder = { Text("16:00") },
                        singleLine = true,
                        isError = endTimeText.isNotBlank() && parseTimeInput(endTimeText) == null,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Text(
                    text = "将写为全天事件（结束日默认为开始日）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedTextField(
                value = draft.location ?: "",
                onValueChange = { onUpdate(draft.copy(location = it.ifBlank { null })) },
                label = { Text("地点（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (!draft.sourceQuote.isNullOrBlank()) {
                Text(
                    text = "“${draft.sourceQuote.take(60)}”",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SavedPanel(count: Int, modifier: Modifier, onDone: () -> Unit) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text("已保存 $count 项日程", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "已尝试同步到系统日历（需日历权限），可在系统日历或其他日历 App 中查看；本应用内可随时删除管理。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = onDone) { Text("返回首页") }
    }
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
