package com.studyschedule.app.ui

import android.Manifest
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.studyschedule.app.bot.QqBotApi
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.studyschedule.app.AppGraph
import com.studyschedule.app.ai.UsageTracker
import com.studyschedule.app.bot.QqBotRuntime
import com.studyschedule.app.notify.QqNotificationListener
import com.studyschedule.app.bot.QqBotService
import com.studyschedule.app.plugin.ImportPlugins
import com.studyschedule.app.calendar.CalendarInfo
import com.studyschedule.app.calendar.CalendarWriter
import com.studyschedule.app.work.DeadlineCheckWorker
import com.studyschedule.app.work.OcrPullWorker
import com.studyschedule.app.work.SyncScheduler
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenGuide: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { AppGraph.settings }
    val calendarWriter = remember { CalendarWriter(context, settings) }
    val scope = rememberCoroutineScope()

    var baseUrl by remember { mutableStateOf(settings.apiBaseUrl) }
    var apiKey by remember { mutableStateOf(settings.apiKey) }
    var model by remember { mutableStateOf(settings.modelName) }
    var privacy by remember { mutableStateOf(settings.privacyMode) }
    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    var selectedCalendar by remember { mutableStateOf(settings.calendarId) }
    var showKey by remember { mutableStateOf(false) }
    var warnRed by remember { mutableStateOf(settings.warnRedDays) }
    var warnOrange by remember { mutableStateOf(settings.warnOrangeDays) }
    var themeMode by remember { mutableStateOf(AppGraph.themeMode.value) }
    var wallpaperUri by remember { mutableStateOf(settings.wallpaperUri) }
    var syncEnabled by remember { mutableStateOf(settings.syncEnabled) }
    var syncIntervalHours by remember { mutableStateOf(settings.syncIntervalHours) }
    var remindersEnabled by remember { mutableStateOf(settings.remindersEnabled) }
    var autoImport by remember { mutableStateOf(settings.autoImportClipboard) }
    var qqNotify by remember { mutableStateOf(settings.qqNotifyCapture) }
    var ocrServer by remember { mutableStateOf(settings.ocrServerUrl) }
    var ocrPull by remember { mutableStateOf(settings.ocrPullEnabled) }
    var botAppId by remember { mutableStateOf(settings.botAppId) }
    var botSecret by remember { mutableStateOf(settings.botSecret) }
    var botEnabled by remember { mutableStateOf(settings.botEnabled) }
    var botAutoStart by remember { mutableStateOf(settings.botAutoStart) }
    var botContact by remember { mutableStateOf(settings.botContact) }
    var botName by remember { mutableStateOf(settings.botName) }
    var verifying by remember { mutableStateOf(false) }
    // 凭据齐全即视为已配置；不再内置凭据，改为用户自建
    var botConfigured by remember {
        mutableStateOf(settings.botAppId.isNotBlank() && settings.botSecret.isNotBlank())
    }
    var visionImage by remember { mutableStateOf(settings.visionImageEnabled) }
    var visionBase by remember { mutableStateOf(settings.visionApiBaseUrl) }
    var visionKey by remember { mutableStateOf(settings.visionApiKey) }
    var visionModel by remember { mutableStateOf(settings.visionModelName) }
    var showVisionKey by remember { mutableStateOf(false) }
    var cleanupDays by remember { mutableStateOf(settings.autoCleanupDays) }
    var showGuide by remember { mutableStateOf(false) }
    var usageRequests by remember { mutableStateOf(settings.llmRequests) }
    var usagePrompt by remember { mutableStateOf(settings.llmPromptTokens) }
    var usageCompletion by remember { mutableStateOf(settings.llmCompletionTokens) }
    val botStatus by QqBotRuntime.status.collectAsState()

    val wallpaperLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            settings.wallpaperUri = uri.toString()
            wallpaperUri = uri.toString()
        }
    }

    fun refreshCalendarsIfGranted() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            scope.launch { calendars = calendarWriter.listWritableCalendars() }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            scope.launch { calendars = calendarWriter.listWritableCalendars() }
        }
    }

    fun saveAll() {
        settings.apiBaseUrl = baseUrl
        settings.apiKey = apiKey
        settings.modelName = model
        settings.privacyMode = privacy
        val red = warnRed.coerceIn(0, 30)
        val orange = warnOrange.coerceAtLeast(red).coerceIn(0, 30)
        settings.warnRedDays = red
        settings.warnOrangeDays = orange
        settings.syncEnabled = syncEnabled
        settings.syncIntervalHours = syncIntervalHours
        settings.remindersEnabled = remindersEnabled
        settings.autoImportClipboard = autoImport
        settings.qqNotifyCapture = qqNotify
        settings.ocrServerUrl = ocrServer
        settings.ocrPullEnabled = ocrPull
        settings.botAppId = botAppId
        settings.botSecret = botSecret
        settings.botAutoStart = botAutoStart
        settings.visionImageEnabled = visionImage
        settings.visionApiBaseUrl = visionBase
        settings.visionApiKey = visionKey
        settings.visionModelName = visionModel
        settings.autoCleanupDays = cleanupDays
        SyncScheduler.schedule(context)
    }

    val dirty = baseUrl != settings.apiBaseUrl || apiKey != settings.apiKey ||
        model != settings.modelName || privacy != settings.privacyMode ||
        warnRed != settings.warnRedDays || warnOrange != settings.warnOrangeDays ||
        syncEnabled != settings.syncEnabled || syncIntervalHours != settings.syncIntervalHours ||
        remindersEnabled != settings.remindersEnabled || autoImport != settings.autoImportClipboard ||
        qqNotify != settings.qqNotifyCapture || ocrServer != settings.ocrServerUrl ||
        ocrPull != settings.ocrPullEnabled || botAppId != settings.botAppId ||
        botSecret != settings.botSecret || botAutoStart != settings.botAutoStart ||
        visionImage != settings.visionImageEnabled ||
        visionBase != settings.visionApiBaseUrl || visionKey != settings.visionApiKey ||
        visionModel != settings.visionModelName ||
        cleanupDays != settings.autoCleanupDays

    var showExitDialog by remember { mutableStateOf(false) }

    val attemptExit: () -> Unit = {
        if (dirty) showExitDialog = true else onBack()
    }

    BackHandler { attemptExit() }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("有未保存的更改") },
            text = { Text("是否保存当前设置后再退出？") },
            confirmButton = {
                TextButton(onClick = {
                    saveAll()
                    showExitDialog = false
                    Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                    onBack()
                }) { Text("保存并退出") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showExitDialog = false
                        onBack()
                    }) { Text("放弃更改") }
                    TextButton(onClick = { showExitDialog = false }) { Text("取消") }
                }
            }
        )
    }

    LaunchedEffect(Unit) { refreshCalendarsIfGranted() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = { attemptExit() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "AI 解析（OpenAI 兼容接口）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("API 地址") },
                placeholder = { Text("https://api.deepseek.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key") },
                singleLine = true,
                visualTransformation = if (showKey) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    TextButton(onClick = { showKey = !showKey }) {
                        Text(if (showKey) "隐藏" else "显示")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("模型名") },
                placeholder = { Text("deepseek-chat") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("隐私模式")
                    Text(
                        text = "开启后不联网，仅本地规则解析（0 消耗）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = privacy, onCheckedChange = { privacy = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("图片走多模态模型")
                    Text(
                        text = "拍屏、倾斜、有人遮挡时识别更准。" +
                            "开启后图片会发往你配置的 AI 服务（消耗流量与 tokens）；关闭则本地 OCR，" +
                            "仅在识别不明确时才联网兜底",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = visionImage, onCheckedChange = { visionImage = it })
            }
            if (visionImage) {
                Text(
                    text = "多模态接口（可单独配置，留空则沿用上面的文本接口）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = visionBase,
                    onValueChange = { visionBase = it },
                    label = { Text("多模态 API 地址") },
                    placeholder = { Text("https://dashscope.aliyuncs.com/compatible-mode/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = visionKey,
                    onValueChange = { visionKey = it },
                    label = { Text("多模态 API Key") },
                    singleLine = true,
                    visualTransformation = if (showVisionKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { showVisionKey = !showVisionKey }) {
                            Text(if (showVisionKey) "隐藏" else "显示")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = visionModel,
                    onValueChange = { visionModel = it },
                    label = { Text("多模态模型名") },
                    placeholder = { Text("qwen-vl-max / glm-4v / gpt-4o") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            HorizontalDivider()

            Text(
                text = "目标日历",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "选择日程写入哪个系统日历（需先授予日历权限）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCalendar == -1L,
                    onClick = {
                        selectedCalendar = -1L
                        settings.calendarId = -1L
                    },
                    label = { Text("自动") }
                )
                calendars.forEach { calendar ->
                    FilterChip(
                        selected = selectedCalendar == calendar.id,
                        onClick = {
                            selectedCalendar = calendar.id
                            settings.calendarId = calendar.id
                        },
                        label = { Text(calendar.displayName) }
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    val required = arrayOf(
                        Manifest.permission.READ_CALENDAR,
                        Manifest.permission.WRITE_CALENDAR
                    )
                    val granted = required.all {
                        ContextCompat.checkSelfPermission(context, it) ==
                            PackageManager.PERMISSION_GRANTED
                    }
                    if (granted) {
                        scope.launch { calendars = calendarWriter.listWritableCalendars() }
                    } else {
                        permissionLauncher.launch(required)
                    }
                }
            ) {
                Text("刷新日历列表")
            }

            HorizontalDivider()

            Text(
                text = "主题",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "system" to "跟随系统",
                    "light" to "浅色",
                    "dark" to "深色"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = themeMode == key,
                        onClick = {
                            themeMode = key
                            settings.themeMode = key
                            AppGraph.themeMode.value = key
                        },
                        label = { Text(label) }
                    )
                }
            }

            HorizontalDivider()

            Text(
                text = "截止警示阈值",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "红色：截止前 ${warnRed} 天内；橙色：截止前 ${warnOrange} 天内",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("红色阈值：${warnRed} 天", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = warnRed.toFloat(),
                onValueChange = { warnRed = it.roundToInt() },
                valueRange = 0f..15f,
                steps = 14
            )
            Text("橙色阈值：${warnOrange} 天", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = warnOrange.toFloat(),
                onValueChange = { warnOrange = it.roundToInt() },
                valueRange = 0f..30f,
                steps = 29
            )

            HorizontalDivider()

            Text(
                text = "自定义壁纸",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (wallpaperUri.isNullOrBlank()) "当前未设置" else "已设置壁纸",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { wallpaperLauncher.launch("image/*") }) {
                    Text("选择壁纸")
                }
                OutlinedButton(onClick = {
                    settings.wallpaperUri = null
                    wallpaperUri = null
                }) {
                    Text("清除壁纸")
                }
            }

            HorizontalDivider()

            Text(
                text = "导入插件",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            ImportPlugins.all.forEach { plugin ->
                val enabled = plugin.isEnabled(context)
                Text(
                    text = "${if (enabled) "●" else "○"} ${plugin.name} · ${plugin.statusText(context)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            HorizontalDivider()

            Text(
                text = "自动同步与提醒",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("自动同步学习通")
                    Text(
                        text = "后台按间隔读取作业与考试，覆盖旧任务",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = syncEnabled, onCheckedChange = { syncEnabled = it })
            }
            if (syncEnabled) {
                Text("同步间隔（小时）", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 6, 12, 24).forEach { hours ->
                        FilterChip(
                            selected = syncIntervalHours == hours,
                            onClick = { syncIntervalHours = hours },
                            label = { Text("${hours}h") }
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("截止提醒推送")
                    Text(
                        text = "截止前 3 天 / 1 天 / 3 小时各提醒一次",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = remindersEnabled, onCheckedChange = { remindersEnabled = it })
            }
            OutlinedButton(
                onClick = {
                    DeadlineCheckWorker.enqueueOnce(context)
                    Toast.makeText(context, "已触发提醒检查", Toast.LENGTH_SHORT).show()
                }
            ) {
                Text("立即检查提醒")
            }

            HorizontalDivider()

            Text(
                text = "QQ 消息自动同步",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("剪贴板自动导入")
                    Text(
                        text = "打开 App 时自动解析新复制的合并转发",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = autoImport, onCheckedChange = { autoImport = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("QQ 通知自动抓取")
                    Text(
                        text = "需授予通知使用权；仅抓取产生通知的消息。" +
                            "小米/红米等机型还需在「自启动」里允许本应用，否则系统不会绑定监听服务。" +
                            "覆盖安装后若出现「已授权但服务未连接」，把系统里的开关关掉再打开即可恢复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = qqNotify, onCheckedChange = { qqNotify = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        runCatching { context.startActivity(intent) }
                            .onFailure {
                                Toast.makeText(context, "无法打开通知使用权设置", Toast.LENGTH_SHORT).show()
                            }
                    }
                ) {
                    Text("去开启通知使用权")
                }
                OutlinedButton(
                    onClick = {
                        QqNotificationListener.requestRebind(context)
                        Toast.makeText(context, "已请求重新绑定通知监听", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("重新连接监听")
                }
            }

            HorizontalDivider()

            Text(
                text = "电脑端转发（可选，默认不用）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "图片识别用的是手机本地 OCR（ML Kit 中文模型），已内置、不需要任何配置。" +
                    "下面这一项只在你有一台常开电脑、想让它代收机器人消息时才需要填。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = ocrServer,
                onValueChange = { ocrServer = it },
                label = { Text("服务器地址") },
                placeholder = { Text("http://192.168.1.2:6190") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("定时拉取")
                    Text(
                        text = "每 15 分钟从电脑端拉取一次机器人消息",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = ocrPull, onCheckedChange = { ocrPull = it })
            }
            OutlinedButton(
                onClick = {
                    settings.ocrServerUrl = ocrServer
                    settings.ocrPullEnabled = ocrPull
                    SyncScheduler.schedule(context)
                    OcrPullWorker.enqueueOnce(context, force = true)
                    Toast.makeText(context, "已触发拉取，结果见下方", Toast.LENGTH_SHORT).show()
                }
            ) {
                Text("立即拉取")
            }
            // 把上次拉取结果摆出来：失败原因、时间都看得见，不再"开了却没反应"
            val pullSummary = settings.lastPullSummary
            if (pullSummary.isNotBlank()) {
                val at = settings.lastPullAt
                val timeText = if (at > 0L) {
                    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
                        .format(java.util.Date(at))
                } else {
                    ""
                }
                Text(
                    text = "上次拉取${if (timeText.isEmpty()) "" else "（$timeText）"}：$pullSummary",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (pullSummary.startsWith("失败")) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            HorizontalDivider()

            // ===== QQ 机器人：需用户自建，一次配置后零输入使用 =====
            Text(
                text = "QQ 机器人（需自建）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "机器人需要你自己在 QQ 开放平台创建一个（约 3 分钟），之后私聊它就能把群消息变成日程。" +
                    "每人独立一个机器人，互不干扰。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 第一步：没有凭据时给出创建指引与输入框
            if (!botConfigured) {
                Text(
                    text = "① 打开 QQ 开放平台，创建机器人",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://q.qq.com/qqbot/")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }.onFailure {
                            Toast.makeText(context, "无法打开浏览器，请手动访问 q.qq.com", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("打开 QQ 开放平台")
                }
                Text(
                    text = "② 在「开发设置」里复制 AppID 与 AppSecret，填到下面",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = botAppId,
                    onValueChange = { botAppId = it },
                    label = { Text("AppID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = botSecret,
                    onValueChange = { botSecret = it },
                    label = { Text("AppSecret（ClientSecret）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (botAppId.isBlank() || botSecret.isBlank()) {
                            Toast.makeText(context, "请先填写 AppID 与 AppSecret", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        scope.launch {
                            verifying = true
                            val profile = withContext(Dispatchers.IO) {
                                runCatching { QqBotApi.fetchProfile(botAppId, botSecret) }.getOrNull()
                            }
                            verifying = false
                            if (profile == null) {
                                Toast.makeText(
                                    context,
                                    "验证失败：请检查 AppID / AppSecret 是否正确，以及网络是否可用",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                settings.botAppId = botAppId
                                settings.botSecret = botSecret
                                settings.botName = profile.name
                                settings.botContact = profile.uin
                                botName = profile.name
                                botContact = profile.uin
                                botConfigured = true
                                Toast.makeText(
                                    context,
                                    "验证通过：${profile.name}（QQ ${profile.uin}）",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (verifying) "正在验证…" else "验证并保存")
                }
                Text(
                    text = "③ 回到开放平台，把你自己加入「沙箱 / 测试用户」，否则私聊机器人不会有响应",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                // 已配置：只展示结果与启动入口
                Text(
                    text = "机器人：${botName.ifBlank { "已配置" }}" +
                        if (botContact.isNotBlank()) "（QQ $botContact）" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                val botRunning = botStatus.startsWith("运行中") || botStatus.contains("已鉴权")
                Text(
                    text = "状态：$botStatus",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (botRunning) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Button(
                    onClick = {
                        val enable = !botEnabled
                        settings.botEnabled = enable
                        botEnabled = enable
                        val serviceIntent = Intent(context, QqBotService::class.java)
                        if (enable) {
                            ContextCompat.startForegroundService(context, serviceIntent)
                            Toast.makeText(context, "机器人已启动，去 QQ 私聊它吧", Toast.LENGTH_SHORT).show()
                        } else {
                            context.stopService(serviceIntent)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (botEnabled) "停止机器人" else "启动机器人")
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "三步开始使用",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text("① 点击上方「启动机器人」", style = MaterialTheme.typography.bodySmall)
                    Text("② 复制下方机器人号码，在 QQ 里搜索并私聊它", style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "③ 把群消息「合并转发」给它，或直接发文字、图片",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (botContact.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("机器人", botContact))
                            val candidates = listOfNotNull(
                                Intent().setClassName(
                                    "com.tencent.mobileqq",
                                    "com.tencent.mobileqq.activity.SplashActivity"
                                ),
                                context.packageManager.getLaunchIntentForPackage("com.tencent.mobileqq"),
                                Intent(Intent.ACTION_MAIN)
                                    .setPackage("com.tencent.mobileqq")
                                    .addCategory(Intent.CATEGORY_LAUNCHER)
                            )
                            var opened = false
                            for (candidate in candidates) {
                                candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                if (runCatching { context.startActivity(candidate) }.isSuccess) {
                                    opened = true
                                    break
                                }
                            }
                            Toast.makeText(
                                context,
                                if (opened) {
                                    "已复制「$botContact」，请在 QQ 中搜索并私聊"
                                } else {
                                    "已复制「$botContact」，请手动打开 QQ 搜索并私聊"
                                },
                                Toast.LENGTH_LONG
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("复制号码并打开 QQ")
                    }
                }
                Text(
                    text = "提示：机器人空闲 3 分钟后会自动停止，需要时回来点一下「启动机器人」即可。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = {
                        val serviceIntent = Intent(context, QqBotService::class.java)
                        context.stopService(serviceIntent)
                        settings.botEnabled = false
                        botEnabled = false
                        botConfigured = false
                    }
                ) {
                    Text("更换机器人（重新填写 AppID / AppSecret）")
                }
            }

            // 进阶设置：保留电池优化与自动拉起
            var showBotAdvanced by remember { mutableStateOf(false) }
            TextButton(onClick = { showBotAdvanced = !showBotAdvanced }) {
                Text(if (showBotAdvanced) "收起进阶设置" else "进阶设置（后台保活）")
            }
            if (showBotAdvanced) {
                if (botConfigured) {
                    OutlinedButton(
                        onClick = {
                            val serviceIntent = Intent(context, QqBotService::class.java)
                            context.stopService(serviceIntent)
                            ContextCompat.startForegroundService(context, serviceIntent)
                            Toast.makeText(context, "已重启机器人", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("重启机器人")
                    }
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                        runCatching { context.startActivity(intent) }
                            .onFailure {
                                Toast.makeText(context, "无法打开电池优化设置", Toast.LENGTH_SHORT).show()
                            }
                    }
                ) {
                    Text("关闭电池优化（推荐，防后台冻结）")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("打开应用自动拉起机器人")
                        Text(
                            text = "关闭后可在首页开关手动启动",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = botAutoStart,
                        onCheckedChange = {
                            botAutoStart = it
                            settings.botAutoStart = it
                        }
                    )
                }
            }

            HorizontalDivider()

            Text(
                text = "自动清理过期日程",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "超过保留天数的过期日程会被删除（含系统日历），默认保留 7 天",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(-1, 3, 7).forEach { days ->
                        FilterChip(
                            selected = cleanupDays == days,
                            onClick = { cleanupDays = days },
                            label = { Text(if (days < 0) "不清理" else "${days}天") }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(14, 30).forEach { days ->
                        FilterChip(
                            selected = cleanupDays == days,
                            onClick = { cleanupDays = days },
                            label = { Text("${days}天") }
                        )
                    }
                }
            }

            HorizontalDivider()

            Text(
                text = "AI 用量统计",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text("请求次数：$usageRequests 次")
            Text("输入 tokens：$usagePrompt")
            Text("输出 tokens：$usageCompletion")
            Text("合计 tokens：${usagePrompt + usageCompletion}")
            OutlinedButton(onClick = {
                UsageTracker.reset()
                usageRequests = 0
                usagePrompt = 0L
                usageCompletion = 0L
                Toast.makeText(context, "已重置统计", Toast.LENGTH_SHORT).show()
            }) {
                Text("重置统计")
            }

            HorizontalDivider()

            Text(
                text = "权限与推荐配置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            val calGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR
            ) == PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CALENDAR
            ) == PackageManager.PERMISSION_GRANTED
            val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                NotificationManagerCompat.from(context).areNotificationsEnabled()
            }
            val listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.packageName)
            // 授权 ≠ 连上：MIUI 覆盖安装后常保留授权却不重新绑定服务，
            // 只查授权名单会显示 ✅，用户就以为在正常工作。
            var listenerConnected by remember { mutableStateOf(QqNotificationListener.connected) }
            LaunchedEffect(Unit) {
                while (true) {
                    listenerConnected = QqNotificationListener.connected
                    delay(1500)
                }
            }
            val powerManager = context.getSystemService(PowerManager::class.java)
            val batteryIgnoring = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true

            Text("${if (calGranted) "✅" else "❌"} 日历权限（必需）")
            Text("${if (notifGranted) "✅" else "❌"} 通知权限")
            Text(
                when {
                    !listenerEnabled -> "❌ 通知使用权（可选）"
                    !listenerConnected -> "⚠️ 通知使用权：已授权，但服务未连接（系统没绑定）"
                    else -> "✅ 通知使用权（已连接）"
                }
            )
            if (listenerEnabled && !listenerConnected) {
                Text(
                    text = "处理办法：先点「重新连接监听」；若无变化，到系统通知使用权页把「学习日程助手」的开关" +
                        "关掉再打开一次，系统就会重新绑定。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text("${if (batteryIgnoring) "✅" else "⚠️"} 电池优化（推荐关闭）")
            Text("${if (apiKey.isBlank()) "⚠️" else "✅"} AI Key（推荐配置）")
            if (!calGranted) {
                OutlinedButton(onClick = {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_CALENDAR,
                            Manifest.permission.WRITE_CALENDAR
                        )
                    )
                }) {
                    Text("去授权日历")
                }
            }

            // 历史遗留问题：早期版本写入系统日历前不查重，反复同步会堆出重复事件
            var dedupeMessage by remember { mutableStateOf("") }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val removed = runCatching {
                            CalendarWriter(context, settings).deleteDuplicateEvents()
                        }.getOrDefault(0)
                        dedupeMessage = if (removed > 0) {
                            "已清理 $removed 条重复日程"
                        } else {
                            "未发现重复日程"
                        }
                    }
                }
            ) {
                Text("清理系统日历中的重复日程")
            }
            if (dedupeMessage.isNotBlank()) {
                Text(
                    text = dedupeMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()

            OutlinedButton(onClick = onOpenGuide) {
                Text("查看使用指引")
            }

            Button(
                onClick = {
                    saveAll()
                    Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("保存设置")
            }
            Text(
                text = "说明：\n" +
                    "- 默认接口 DeepSeek（https://api.deepseek.com / deepseek-chat），" +
                    "可换成任意 OpenAI 兼容服务\n" +
                    "- 隐私模式下完全不发起网络请求\n" +
                    "- 日程同时写入系统日历与本地数据库，删除时双向同步\n" +
                    "- API Key 仅保存在本机设置中",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
