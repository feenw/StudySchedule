package com.studyschedule.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.core.content.ContextCompat
import com.studyschedule.app.bot.QqBotRuntime
import com.studyschedule.app.bot.QqBotService
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.height
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.studyschedule.app.AppGraph
import android.widget.Toast
import com.studyschedule.app.notify.QqNotificationListener
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import android.provider.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.studyschedule.app.data.ScheduleCategory
import com.studyschedule.app.data.ScheduleItemEntity
import com.studyschedule.app.data.ScheduleTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 首页类型筛选：来源（学习通 / QQ）或分类 */
sealed interface ScheduleFilter {
    data object All : ScheduleFilter
    data object Xuexitong : ScheduleFilter
    data object QQ : ScheduleFilter
    data class Category(val key: String) : ScheduleFilter
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: ScheduleViewModel,
    onOpenConfirm: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenXuexitong: () -> Unit
) {
    val schedules by viewModel.schedules.collectAsState()
    val importState by viewModel.importState.collectAsState()
    val drafts by viewModel.drafts.collectAsState()
    var filter by remember { mutableStateOf<ScheduleFilter>(ScheduleFilter.All) }
    var sortMode by remember { mutableStateOf(AppGraph.settings.homeSortMode) }
    var collapseXuexitong by rememberSaveable { mutableStateOf(false) }
    var collapseUpcoming by rememberSaveable { mutableStateOf(false) }
    var collapsePast by rememberSaveable { mutableStateOf(false) }
    var collapseUndated by rememberSaveable { mutableStateOf(false) }
    var undatedEdit by remember { mutableStateOf<ScheduleItemEntity?>(null) }
    var botOn by remember { mutableStateOf(AppGraph.settings.botEnabled) }
    val botStatus by QqBotRuntime.status.collectAsState()
    val botRunning = botStatus.contains("运行中") || botStatus.contains("连接") ||
        botStatus.contains("鉴权") || botStatus.contains("已启动")
    var detailItem by remember { mutableStateOf<ScheduleItemEntity?>(null) }
    var editItem by remember { mutableStateOf<ScheduleItemEntity?>(null) }

    val context = LocalContext.current
    val settings = AppGraph.settings
    val warnRedDays = settings.warnRedDays
    val warnOrangeDays = settings.warnOrangeDays
    val wallpaperUri = settings.wallpaperUri

    LaunchedEffect(importState) {
        if (importState is ImportState.Parsed) {
            viewModel.consumeParsed()
            onOpenConfirm()
        }
    }

    // 打开首页时自动解析剪贴板中新的 QQ 合并转发，省去手动点击
    LaunchedEffect(Unit) {
        viewModel.tryAutoImportClipboard()
    }

    // 通知抓取开着、但系统没有真正绑定监听服务时给个提示。
    // 每次覆盖安装后 MIUI 都会解绑，表现为“通知照常弹，日程不进”，必须让用户看得见。
    val scope = rememberCoroutineScope()
    var listenerAlive by remember { mutableStateOf(true) }
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        // 从系统设置里开关通知使用权回来后要重新判定，否则红卡不会消失。
        // 同时主动请求一次重绑：覆盖安装后 MIUI 会解绑且不自动恢复，
        // 只在启动时请求一次是不够的（用户可能只是切回前台）。
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                QqNotificationListener.requestRebind(context)
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 机器人空闲自动停止后，设置里的开关已被同步关闭；这里跟着刷新，
    // 避免首页开关状态与实际运行状态不一致
    LaunchedEffect(resumeTick, botRunning) {
        botOn = AppGraph.settings.botEnabled
    }

    LaunchedEffect(resumeTick) {
        // 系统重新绑定监听服务实测要 10 秒左右（MIUI 上更慢），
        // 观察 30 秒仍然连不上才提示，避免冷启动误报
        repeat(60) {
            delay(500)
            if (QqNotificationListener.connected) {
                listenerAlive = true
                return@LaunchedEffect
            }
        }
        listenerAlive = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 自定义壁纸 + 半透明遮罩（保证文字可读）
        if (!wallpaperUri.isNullOrBlank()) {
            val bitmap = remember(wallpaperUri) { loadWallpaper(context, wallpaperUri) }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Color.Black.copy(alpha = if (isSystemInDarkTheme()) 0.55f else 0.3f)
                        )
                )
            }
        }

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("学习日程助手")
                            Text(
                                text = remember {
                                    java.time.LocalDate.now().format(
                                        java.time.format.DateTimeFormatter.ofPattern(
                                            "yyyy年M月d日 EEEE",
                                            java.util.Locale.CHINA
                                        )
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Default.Settings, contentDescription = "设置")
                        }
                    }
                )
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    BotStatusBanner(
                        enabled = botRunning,
                        status = botStatus,
                        onToggle = { on ->
                            botOn = on
                            AppGraph.settings.botEnabled = on
                            val serviceIntent = Intent(context, QqBotService::class.java)
                            if (on) {
                                ContextCompat.startForegroundService(context, serviceIntent)
                            } else {
                                context.stopService(serviceIntent)
                            }
                        }
                    )
                }

                if (settings.qqNotifyCapture && !listenerAlive) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "通知抓取未生效",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = "系统没有绑定监听服务（升级安装后常见）。" +
                                        "QQ 通知能弹出但日程不会进来。点「立即修复」后，" +
                                        "请把「学习日程助手」的开关关掉再打开一次。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                OutlinedButton(
                                    onClick = {
                                        // 权限通常早已授予，问题是系统没有绑定服务。
                                        // 因此先请求重绑并等待结果：成功就直接提示，不再把用户丢到通知使用权页；
                                        // 仍失败才说明真实原因（后台/自启动限制）并跳到应用详情页。
                                        QqNotificationListener.requestRebind(context)
                                        scope.launch {
                                            var recovered = false
                                            repeat(10) {
                                                delay(500)
                                                if (QqNotificationListener.connected) {
                                                    recovered = true
                                                    return@launch
                                                }
                                            }
                                            if (recovered) {
                                                listenerAlive = true
                                                Toast.makeText(
                                                    context,
                                                    "监听服务已恢复",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            } else {
                                                Toast.makeText(
                                                    context,
                                                    "通知使用权已授予，但系统未绑定服务。" +
                                                        "请在接下来的页面中允许自启动与后台运行",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                                openAppDetailSettings(context)
                                            }
                                        }
                                    }
                                ) {
                                    Text("立即修复")
                                }
                            }
                        }
                    }
                }

                item {
                    ImportCard(
                        state = importState,
                        onImport = { viewModel.importFromClipboard() },
                        onManual = {
                            viewModel.addManualDraft()
                            onOpenConfirm()
                        },
                        onXuexitong = onOpenXuexitong
                    )
                }

                if (drafts.isNotEmpty()) {
                    item {
                        OutlinedButton(
                            onClick = onOpenConfirm,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("继续编辑 ${drafts.size} 条待写入日程")
                        }
                    }
                }

                if (schedules.isEmpty()) {
                    item {
                        Text(
                            text = "还没有日程。\n\n使用方法：\n" +
                                "1. 在 QQ 群里多选消息 → 合并转发到「文件传输助手」\n" +
                                "2. 长按该合并消息 → 复制\n" +
                                "3. 回到本应用点击「读取剪贴板并解析」",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "我的日程（${schedules.size}）",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            FilterRow(
                                schedules = schedules,
                                filter = filter,
                                onFilter = { filter = it }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = sortMode == "type",
                                    onClick = {
                                        sortMode = "type"
                                        settings.homeSortMode = "type"
                                    },
                                    label = { Text("按类型") }
                                )
                                FilterChip(
                                    selected = sortMode == "deadline",
                                    onClick = {
                                        sortMode = "deadline"
                                        settings.homeSortMode = "deadline"
                                    },
                                    label = { Text("按截止时间") }
                                )
                            }
                            if (schedules.any { it.unread }) {
                                TextButton(onClick = { viewModel.markAllRead() }) {
                                    Text("全部标为已读")
                                }
                            }
                        }
                    }

                    val filtered = schedules.filter { matchesFilter(it, filter) }
                    val now = System.currentTimeMillis()
                    // 时间未定的条目只进「时间等信息未定」分组，不能被当成“已过期”再渲染一次
                    val upcomingAll = filtered.filter { !it.undated && !ScheduleTime.isPast(it, now) }
                    val xuexitongUpcoming = upcomingAll
                        .filter { it.source == "xuexitong" }
                        .sortedBy { it.endTime ?: it.startTime }
                    val upcoming = upcomingAll
                        .filter { it.source != "xuexitong" }
                        .sortedBy { it.startTime }
                    val past = filtered
                        .filter { !it.undated && ScheduleTime.isPast(it, now) }
                        .sortedByDescending { it.startTime }
                    val undated = filtered.filter { it.undated }

                    if (sortMode == "deadline") {
                        if (undated.isNotEmpty()) {
                            item {
                                SectionHeader("时间等信息未定", undated.size, collapseUndated) {
                                    collapseUndated = !collapseUndated
                                }
                            }
                            item {
                                AnimatedVisibility(
                                    visible = !collapseUndated,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        undated.forEach { item ->
                                            ScheduleCard(
                                                item = item,
                                                isPast = false,
                                                warnRedDays = warnRedDays,
                                                warnOrangeDays = warnOrangeDays,
                                                onClick = { viewModel.markRead(item); undatedEdit = item },
                                                onDelete = { viewModel.deleteSchedule(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        val upcomingSorted = upcomingAll.sortedBy {
                            ScheduleTime.effectiveEnd(it) ?: it.startTime
                        }
                        val pastSorted = filtered
                            .filter { !it.undated && ScheduleTime.isPast(it, now) }
                            .sortedByDescending { it.startTime }
                        if (upcomingSorted.isNotEmpty()) {
                            item {
                                SectionHeader("未过期（按截止时间）", upcomingSorted.size, collapseUpcoming) {
                                    collapseUpcoming = !collapseUpcoming
                                }
                            }
                            if (!collapseUpcoming) {
                                items(upcomingSorted, key = { it.id }) { item ->
                                    ScheduleCard(
                                        item = item,
                                        isPast = false,
                                        warnRedDays = warnRedDays,
                                        warnOrangeDays = warnOrangeDays,
                                        onClick = { viewModel.markRead(item); detailItem = item },
                                        onDelete = { viewModel.deleteSchedule(item) }
                                    )
                                }
                            }
                        }
                        if (pastSorted.isNotEmpty()) {
                            item {
                                SectionHeader("已过期", pastSorted.size, collapsePast) {
                                    collapsePast = !collapsePast
                                }
                            }
                            if (!collapsePast) {
                                items(pastSorted, key = { it.id }) { item ->
                                    ScheduleCard(
                                        item = item,
                                        isPast = true,
                                        warnRedDays = warnRedDays,
                                        warnOrangeDays = warnOrangeDays,
                                        onClick = { viewModel.markRead(item); detailItem = item },
                                        onDelete = { viewModel.deleteSchedule(item) }
                                    )
                                }
                            }
                        }
                    } else {
                        if (undated.isNotEmpty()) {
                            item {
                                SectionHeader("时间等信息未定", undated.size, collapseUndated) {
                                    collapseUndated = !collapseUndated
                                }
                            }
                            item {
                                AnimatedVisibility(
                                    visible = !collapseUndated,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        undated.forEach { item ->
                                            ScheduleCard(
                                                item = item,
                                                isPast = false,
                                                warnRedDays = warnRedDays,
                                                warnOrangeDays = warnOrangeDays,
                                                onClick = { viewModel.markRead(item); undatedEdit = item },
                                                onDelete = { viewModel.deleteSchedule(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (xuexitongUpcoming.isNotEmpty()) {
                            item {
                                SectionHeader("学习通待办", xuexitongUpcoming.size, collapseXuexitong) {
                                    collapseXuexitong = !collapseXuexitong
                                }
                            }
                            item {
                                AnimatedVisibility(
                                    visible = !collapseXuexitong,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        xuexitongUpcoming.forEach { item ->
                                            ScheduleCard(
                                                item = item,
                                                isPast = false,
                                                warnRedDays = warnRedDays,
                                                warnOrangeDays = warnOrangeDays,
                                                onClick = { viewModel.markRead(item); detailItem = item },
                                                onDelete = { viewModel.deleteSchedule(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (upcoming.isNotEmpty()) {
                            item {
                                SectionHeader("未过期", upcoming.size, collapseUpcoming) {
                                    collapseUpcoming = !collapseUpcoming
                                }
                            }
                            item {
                                AnimatedVisibility(
                                    visible = !collapseUpcoming,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        upcoming.forEach { item ->
                                            ScheduleCard(
                                                item = item,
                                                isPast = false,
                                                warnRedDays = warnRedDays,
                                                warnOrangeDays = warnOrangeDays,
                                                onClick = { viewModel.markRead(item); detailItem = item },
                                                onDelete = { viewModel.deleteSchedule(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (past.isNotEmpty()) {
                            item {
                                SectionHeader("已过期", past.size, collapsePast) {
                                    collapsePast = !collapsePast
                                }
                            }
                            item {
                                AnimatedVisibility(
                                    visible = !collapsePast,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        past.forEach { item ->
                                            ScheduleCard(
                                                item = item,
                                                isPast = true,
                                                warnRedDays = warnRedDays,
                                                warnOrangeDays = warnOrangeDays,
                                                onClick = { viewModel.markRead(item); detailItem = item },
                                                onDelete = { viewModel.deleteSchedule(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                text = "该类型下暂无日程",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    detailItem?.let { item ->
        ScheduleDetailDialog(
            item = item,
            onClose = { detailItem = null },
            onEdit = {
                editItem = item
                detailItem = null
            }
        )
    }

    editItem?.let { item ->
        EditScheduleDialog(
            item = item,
            onDismiss = { editItem = null },
            onSave = { updated ->
                viewModel.updateSchedule(updated)
                editItem = null
            }
        )
    }

    undatedEdit?.let { item ->
        UndatedEditDialog(
            item = item,
            onSave = { date ->
                viewModel.setUndatedDate(item, date)
                undatedEdit = null
            },
            onDelete = {
                viewModel.deleteSchedule(item)
                undatedEdit = null
            },
            onClose = { undatedEdit = null }
        )
    }
}

private fun matchesFilter(item: ScheduleItemEntity, filter: ScheduleFilter): Boolean =
    when (filter) {
        ScheduleFilter.All -> true
        ScheduleFilter.Xuexitong -> item.source == "xuexitong"
        ScheduleFilter.QQ -> item.source.startsWith("qq")
        is ScheduleFilter.Category -> item.category == filter.key
    }

/**
 * 跳到系统「通知使用权」列表页。
 * 不同 ROM 的入口不完全一致，逐个尝试；都打不开时返回 false，由调用方给出提示。
 */
/** 跳到本应用的系统详情页（MIUI 的自启动、后台限制都在这里） */
private fun openAppDetailSettings(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(android.net.Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun openNotificationListenerSettings(context: android.content.Context): Boolean {
    val intents = listOf(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
        Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"),
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    )
    for (intent in intents) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return true
        } catch (_: Exception) {
            // 换下一个候选入口
        }
    }
    return false
}

@Composable
private fun FilterRow(
    schedules: List<ScheduleItemEntity>,
    filter: ScheduleFilter,
    onFilter: (ScheduleFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilterChip(
            selected = filter == ScheduleFilter.All,
            onClick = { onFilter(ScheduleFilter.All) },
            label = { Text("全部") }
        )
        val xuexitongCount = schedules.count { it.source == "xuexitong" }
        if (xuexitongCount > 0) {
            FilterChip(
                selected = filter == ScheduleFilter.Xuexitong,
                onClick = { onFilter(ScheduleFilter.Xuexitong) },
                label = { Text("学习通 $xuexitongCount") }
            )
        }
        val qqCount = schedules.count { it.source.startsWith("qq") }
        if (qqCount > 0) {
            FilterChip(
                selected = filter == ScheduleFilter.QQ,
                onClick = { onFilter(ScheduleFilter.QQ) },
                label = { Text("QQ $qqCount") }
            )
        }
        ScheduleCategory.ALL.forEach { key ->
            val count = schedules.count { it.category == key }
            if (count > 0) {
                FilterChip(
                    selected = filter == ScheduleFilter.Category(key),
                    onClick = { onFilter(ScheduleFilter.Category(key)) },
                    label = { Text("${ScheduleCategory.label(key)} $count") }
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int, collapsed: Boolean = false, onToggle: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(vertical = 4.dp)
    ) {
        val rotation by animateFloatAsState(
            targetValue = if (collapsed) 0f else 90f,
            label = "section-arrow"
        )
        Text(
            text = "▶",
            modifier = Modifier.rotate(rotation),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "$title（$count）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ImportCard(
    state: ImportState,
    onImport: () -> Unit,
    onManual: () -> Unit,
    onXuexitong: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "从 QQ 群聊导入",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "在 QQ 中合并转发群消息 → 长按复制 → 回到这里点击下方按钮",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when (state) {
                is ImportState.Parsing -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "正在解析…（优先 AI，失败自动回退本地规则）",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                is ImportState.Error -> {
                    Text(
                        text = "⚠ ${state.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                        Text("重试：读取剪贴板并解析")
                    }
                }

                else -> {
                    Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                        Text("读取剪贴板并解析")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onManual) { Text("手动添加日程") }
                TextButton(onClick = onXuexitong) { Text("学习通同步") }
            }
        }
    }
}

@Composable
private fun ScheduleCard(
    item: ScheduleItemEntity,
    isPast: Boolean,
    warnRedDays: Int,
    warnOrangeDays: Int,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    val timeText = remember(item.startTime, item.endTime, item.timeSpecified) {
        displayTime(item, zone)
    }
    val now = System.currentTimeMillis()
    val deadline = ScheduleTime.effectiveEnd(item)
    val remaining = if (deadline != null && deadline > now) deadline - now else null
    val level = if (isPast) {
        Urgency.NONE
    } else {
        Urgency.level(remaining, warnRedDays, warnOrangeDays)
    }
    val urgentLabel = if (level > 0 && remaining != null) {
        Urgency.label(remaining)
    } else {
        null
    }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val containerColor = when (level) {
        2 -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        1 -> Color(0xFFFFE9C7)
        else -> null
    }
    val titleColor = when {
        isPast -> MaterialTheme.colorScheme.onSurfaceVariant
        level == 2 -> MaterialTheme.colorScheme.error
        level == 1 -> Color(0xFF3B1F00)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val chipLabelColor = if (level == 1) {
        Color(0xFF3B1F00)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val chipColors = AssistChipDefaults.assistChipColors(labelColor = chipLabelColor)
    val chipBorder = if (level == 1) {
        BorderStroke(0.dp, Color.Transparent)
    } else {
        AssistChipDefaults.assistChipBorder(
            enabled = true,
            borderColor = MaterialTheme.colorScheme.outlineVariant
        )
    }
    val bodyColor = if (level == 1) {
        Color(0xFF3B1F00)
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (containerColor != null) {
            CardDefaults.cardColors(containerColor = containerColor)
        } else {
            CardDefaults.cardColors()
        },
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 12.dp)
                .clickable { onClick() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.unread) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Color(0xFFE53935), CircleShape)
                        )
                    }
                }
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = bodyColor
                )
                if (urgentLabel != null) {
                    Text(
                        text = urgentLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = titleColor
                    )
                }
                if (!item.location.isNullOrBlank()) {
                    Text(
                        text = "📍 ${item.location}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (level == 1 && !dark) {
                            Color(0xFF5B2C06)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(
                        onClick = {},
                        colors = chipColors,
                        border = chipBorder,
                        label = {
                            Text(
                                text = ScheduleCategory.label(item.category),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                    AssistChip(
                        onClick = {},
                        colors = chipColors,
                        border = chipBorder,
                        label = {
                            Text(
                                text = sourceLabel(item.source),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                    if (item.calendarEventId == null) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    text = "未同步日历",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "删除")
            }
        }
    }
}

@Composable
private fun ScheduleDetailDialog(
    item: ScheduleItemEntity,
    onClose: () -> Unit,
    onEdit: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    val messageTimeText = item.messageTime?.let {
        Instant.ofEpochMilli(it).atZone(zone)
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA))
    } ?: "未提供"

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(item.title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DetailRow("时间", displayTime(item, zone))
                DetailRow("分类", ScheduleCategory.label(item.category))
                DetailRow("来源", sourceLabel(item.source))
                DetailRow("发件人", item.sender ?: "未知")
                DetailRow("原消息发送时间", messageTimeText)
                DetailRow(
                    "导入时间",
                    Instant.ofEpochMilli(item.createdAt).atZone(zone)
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA))
                )
                DetailRow("置信度", "${(item.confidence * 100).toInt()}%")
                Text(
                    text = "原消息内容",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = item.sourceQuote ?: "未记录",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onEdit) { Text("修改") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("关闭") }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

private val dateFormatter = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.CHINA)
private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

private fun displayTime(item: ScheduleItemEntity, zone: ZoneId): String {
    if (item.undated) return "时间等信息未定（待补充）"
    val start = Instant.ofEpochMilli(item.startTime).atZone(zone)
    val end = item.endTime?.let { Instant.ofEpochMilli(it).atZone(zone) }
    return if (!item.timeSpecified) {
        if (end != null && end.toLocalDate() != start.toLocalDate()) {
            "${start.format(dateFormatter)} – ${end.format(dateFormatter)}（全天）"
        } else {
            "${start.format(dateFormatter)}（全天）"
        }
    } else {
        when {
            end == null -> "${start.format(dateFormatter)} ${start.format(timeFormatter)}"
            end.toLocalDate() == start.toLocalDate() ->
                "${start.format(dateFormatter)} ${start.format(timeFormatter)}–${end.format(timeFormatter)}"
            else ->
                "${start.format(dateFormatter)} ${start.format(timeFormatter)} – " +
                    "${end.format(dateFormatter)} ${end.format(timeFormatter)}"
        }
    }
}

private fun sourceLabel(source: String): String = when (source) {
    "qq-ai" -> "QQ·AI"
    "qq-rule" -> "QQ·规则"
    "xuexitong" -> "学习通"
    else -> "手动"
}

/** 读取自定义壁纸，限制最大边 2000px 避免 OOM */
private fun loadWallpaper(context: Context, uriString: String): android.graphics.Bitmap? {
    return runCatching {
        val uri = Uri.parse(uriString)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > 2000 || bounds.outHeight / sample > 2000) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }.getOrNull()
}

@Composable
private fun UndatedEditDialog(
    item: ScheduleItemEntity,
    onSave: (java.time.LocalDate) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit
) {
    var text by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("补充日期") },
        text = {
            Column {
                Text(item.title, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = { Text("日期（yyyy-MM-dd）") },
                    singleLine = true,
                    isError = error != null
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
            TextButton(onClick = {
                val date = runCatching { java.time.LocalDate.parse(text.trim()) }.getOrNull()
                if (date == null) {
                    error = "格式应为 2026-12-05"
                } else {
                    onSave(date)
                }
            }) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDelete) {
                Text("删除")
            }
        }
    )
}

@Composable
private fun BotStatusBanner(
    enabled: Boolean,
    status: String,
    onToggle: (Boolean) -> Unit
) {
    val background = if (enabled) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.errorContainer
    val foreground = if (enabled) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onErrorContainer
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (enabled) {
                    "QQ机器人已自动启动，可合并转发消息导入日程"
                } else {
                    "QQ机器人已关闭"
                },
                color = foreground,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = status,
                color = foreground.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall
            )
        }
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
}
