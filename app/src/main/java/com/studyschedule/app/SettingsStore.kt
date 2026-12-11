package com.studyschedule.app

import android.content.Context
import com.studyschedule.app.data.SecretCodec

/**
 * 本地设置（SharedPreferences）。
 *
 * 敏感项（AI Key、机器人 Secret、学习通 Cookie）通过 [SecretCodec] 以 AES-GCM 加密后存储，
 * 密钥在 Android Keystore 内，因此 prefs 文件里看不到明文。
 * 旧版本留下的明文值会在构造时自动升级为密文。
 */
class SettingsStore(context: Context) {

    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    init {
        migrateSecrets()
    }

    private fun decodeSecret(key: String): String =
        SecretCodec.decode(sp.getString(key, "") ?: "")

    private fun putSecret(key: String, value: String) {
        sp.edit().putString(key, SecretCodec.encode(value.trim())).apply()
    }

    /** 历史明文 → 密文的一次性升级；Keystore 不可用时保持原样，不做无意义的重写 */
    private fun migrateSecrets() {
        val keys = listOf(KEY_API_KEY, KEY_XT_COOKIE, KEY_BOT_SECRET, KEY_VISION_API_KEY)
        val editor = sp.edit()
        var changed = false
        keys.forEach { key ->
            val raw = sp.getString(key, "").orEmpty()
            if (raw.isNotEmpty() && !SecretCodec.isEncrypted(raw)) {
                val encoded = SecretCodec.encode(raw)
                if (encoded != raw) {
                    editor.putString(key, encoded)
                    changed = true
                }
            }
        }
        if (changed) editor.apply()
    }

    /** OpenAI 兼容接口的 Base URL，例如 https://api.deepseek.com */
    var apiBaseUrl: String
        get() = sp.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
        set(value) = sp.edit().putString(KEY_BASE_URL, value.trim()).apply()

    /** 用户自填的 API Key；为空时自动走离线规则解析（加密存储） */
    var apiKey: String
        get() = decodeSecret(KEY_API_KEY)
        set(value) = putSecret(KEY_API_KEY, value)

    /** 模型名，例如 deepseek-chat */
    var modelName: String
        get() = sp.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(value) = sp.edit().putString(KEY_MODEL, value.trim()).apply()

    /** 隐私模式：完全不出网，仅本地规则解析 */
    var privacyMode: Boolean
        get() = sp.getBoolean(KEY_PRIVACY, false)
        set(value) = sp.edit().putBoolean(KEY_PRIVACY, value).apply()

    /** 目标日历 ID，-1 表示自动选择 */
    var calendarId: Long
        get() = sp.getLong(KEY_CALENDAR_ID, -1L)
        set(value) = sp.edit().putLong(KEY_CALENDAR_ID, value).apply()

    /** 单次发送给 AI 的最大字符数，超出截断 */
    var maxChars: Int
        get() = sp.getInt(KEY_MAX_CHARS, 6000)
        set(value) = sp.edit().putInt(KEY_MAX_CHARS, value).apply()

    /** 学习通登录 Cookie（WebView 扫码登录后捕获，仅存本机） */
    var xuexitongCookie: String
        get() = decodeSecret(KEY_XT_COOKIE)
        set(value) = putSecret(KEY_XT_COOKIE, value)

    /** 最近一次学习通同步时间 */
    var xuexitongLastSync: Long
        get() = sp.getLong(KEY_XT_LAST_SYNC, 0L)
        set(value) = sp.edit().putLong(KEY_XT_LAST_SYNC, value).apply()

    /** 红色警示阈值（天）：截止前 N 天内显示红色 */
    var warnRedDays: Int
        get() = sp.getInt(KEY_WARN_RED, 2)
        set(value) = sp.edit().putInt(KEY_WARN_RED, value.coerceIn(0, 30)).apply()

    /** 橙色警示阈值（天）：截止前 N 天内显示橙色 */
    var warnOrangeDays: Int
        get() = sp.getInt(KEY_WARN_ORANGE, 5)
        set(value) = sp.edit().putInt(KEY_WARN_ORANGE, value.coerceIn(0, 30)).apply()

    /** 主题：system | light | dark */
    var themeMode: String
        get() = sp.getString(KEY_THEME, "system") ?: "system"
        set(value) = sp.edit().putString(KEY_THEME, value).apply()

    /** 自定义壁纸（content uri），null 表示不使用 */
    var wallpaperUri: String?
        get() = sp.getString(KEY_WALLPAPER, null)
        set(value) = sp.edit().putString(KEY_WALLPAPER, value).apply()

    /** 自动同步学习通（后台） */
    var syncEnabled: Boolean
        get() = sp.getBoolean(KEY_SYNC_ENABLED, true)
        set(value) = sp.edit().putBoolean(KEY_SYNC_ENABLED, value).apply()

    /** 自动同步间隔（小时） */
    var syncIntervalHours: Int
        get() = sp.getInt(KEY_SYNC_INTERVAL_HOURS, 6)
        set(value) = sp.edit().putInt(KEY_SYNC_INTERVAL_HOURS, value.coerceIn(1, 24)).apply()

    /** 截止提醒推送 */
    var remindersEnabled: Boolean
        get() = sp.getBoolean(KEY_REMINDERS, true)
        set(value) = sp.edit().putBoolean(KEY_REMINDERS, value).apply()

    /** 打开 App 时自动解析剪贴板中的 QQ 合并转发 */
    var autoImportClipboard: Boolean
        get() = sp.getBoolean(KEY_AUTO_IMPORT, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO_IMPORT, value).apply()

    /** 最近一次自动导入的剪贴板内容哈希，避免重复解析 */
    var lastAutoImportHash: String
        get() = sp.getString(KEY_LAST_AUTO_HASH, "") ?: ""
        set(value) = sp.edit().putString(KEY_LAST_AUTO_HASH, value).apply()

    /** 通过通知监听自动抓取 QQ 消息 */
    var qqNotifyCapture: Boolean
        get() = sp.getBoolean(KEY_QQ_NOTIFY, true)
        set(value) = sp.edit().putBoolean(KEY_QQ_NOTIFY, value).apply()

    /** 本地 OCR 服务地址（QQ 机器人转发 → 服务器 OCR → App 拉取） */
    var ocrServerUrl: String
        get() = sp.getString(KEY_OCR_SERVER, "") ?: ""
        set(value) = sp.edit().putString(KEY_OCR_SERVER, value.trim()).apply()

    /**
     * 是否真的配置过 OCR 服务器。
     * 旧版本的默认值是一个写死的局域网 IP（[LEGACY_OCR_SERVER]），
     * 那个值在别人机器上没有意义，还会让老用户一装上就朝陌生地址发请求，因此视为“未配置”。
     */
    val ocrServerConfigured: Boolean
        get() = ocrServerUrl.isNotBlank() && ocrServerUrl != LEGACY_OCR_SERVER

    /** 是否开启定时拉取 OCR 结果 */
    var ocrPullEnabled: Boolean
        get() = sp.getBoolean(KEY_OCR_PULL, true)
        set(value) = sp.edit().putBoolean(KEY_OCR_PULL, value).apply()

    /** 上次拉取的结果描述（失败原因也会写进来，供设置页展示，避免"开着却没反应"） */
    var lastPullSummary: String
        get() = sp.getString(KEY_PULL_SUMMARY, "") ?: ""
        set(value) = sp.edit().putString(KEY_PULL_SUMMARY, value).apply()

    /** 上次拉取发生时间（毫秒） */
    var lastPullAt: Long
        get() = sp.getLong(KEY_PULL_AT, 0L)
        set(value) = sp.edit().putLong(KEY_PULL_AT, value).apply()

    /** 上次因监听服务未绑定而提醒用户的时间（2 小时节流） */
    var lastListenerBrokenNotifyAt: Long
        get() = sp.getLong(KEY_LISTENER_BROKEN_AT, 0L)
        set(value) = sp.edit().putLong(KEY_LISTENER_BROKEN_AT, value).apply()

    /** 上次因拉取失败发通知的时间，用于节流（每 15 分钟拉一次，不能每次都弹） */
    var lastPullErrorNotifyAt: Long
        get() = sp.getLong(KEY_PULL_ERR_NOTIFY_AT, 0L)
        set(value) = sp.edit().putLong(KEY_PULL_ERR_NOTIFY_AT, value).apply()

    /**
     * 机器人联系方式（QQ 号或名称），用于设置页引导用户去 QQ 里找到它。
     * 由管理员填写一次，所有用户开箱即可看到「复制并打开 QQ」。
     */
    var botContact: String
        get() = sp.getString(KEY_BOT_CONTACT, "") ?: ""
        set(value) = sp.edit().putString(KEY_BOT_CONTACT, value.trim()).apply()

    /** 机器人显示名称（自动获取，供界面展示） */
    var botName: String
        get() = sp.getString(KEY_BOT_NAME, "") ?: ""
        set(value) = sp.edit().putString(KEY_BOT_NAME, value.trim()).apply()

    /** QQ 官方机器人 AppID（App 内直连） */
    var botAppId: String
        get() = sp.getString(KEY_BOT_APPID, DEFAULT_BOT_APPID) ?: DEFAULT_BOT_APPID
        set(value) = sp.edit().putString(KEY_BOT_APPID, value.trim()).apply()

    /** QQ 官方机器人 ClientSecret（仅存本机，注意不要外传 APK） */
    var botSecret: String
        get() = decodeSecret(KEY_BOT_SECRET).ifBlank { DEFAULT_BOT_SECRET }
        set(value) = putSecret(KEY_BOT_SECRET, value)

    /** 是否启用 App 内机器人客户端 */
    var botEnabled: Boolean
        get() = sp.getBoolean(KEY_BOT_ENABLED, false)
        set(value) = sp.edit().putBoolean(KEY_BOT_ENABLED, value).apply()

    /** 自动清理过期日程：保留天数，-1 表示不清理 */
    var autoCleanupDays: Int
        get() = sp.getInt(KEY_CLEANUP_DAYS, 7)
        set(value) = sp.edit().putInt(KEY_CLEANUP_DAYS, value).apply()

    /** 首页排序：type（按类型分组）| deadline（按截止时间） */
    var homeSortMode: String
        get() = sp.getString(KEY_HOME_SORT, "type") ?: "type"
        set(value) = sp.edit().putString(KEY_HOME_SORT, value).apply()

    /** 最近一次私聊机器人用户的 openid（用于空闲关闭时通知） */
    var botLastOpenId: String
        get() = sp.getString(KEY_BOT_LAST_OPENID, "") ?: ""
        set(value) = sp.edit().putString(KEY_BOT_LAST_OPENID, value).apply()

    /** 打开 App 时是否自动拉起机器人 */
    var botAutoStart: Boolean
        get() = sp.getBoolean(KEY_BOT_AUTOSTART, false)
        set(value) = sp.edit().putBoolean(KEY_BOT_AUTOSTART, value).apply()

    /**
     * B1：图片直接交给多模态模型识别（默认关）。
     * 关闭时走本地 OCR + 规则解析，仅在识别不明确时才用 AI 结构化（B2）。
     */
    var visionImageEnabled: Boolean
        get() = sp.getBoolean(KEY_VISION_IMAGE, false)
        set(value) = sp.edit().putBoolean(KEY_VISION_IMAGE, value).apply()

    /**
     * B1 专用接口（三项任一留空则该字段回退到上面的文本接口）。
     * 文本模型（如 deepseek-chat）不能看图，因此多模态可以单独配一套。
     */
    var visionApiBaseUrl: String
        get() = sp.getString(KEY_VISION_BASE_URL, "") ?: ""
        set(value) = sp.edit().putString(KEY_VISION_BASE_URL, value.trim()).apply()

    var visionApiKey: String
        get() = decodeSecret(KEY_VISION_API_KEY)
        set(value) = putSecret(KEY_VISION_API_KEY, value)

    var visionModelName: String
        get() = sp.getString(KEY_VISION_MODEL, "") ?: ""
        set(value) = sp.edit().putString(KEY_VISION_MODEL, value.trim()).apply()

    /** 解析后实际生效的多模态接口（空则回退到文本接口） */
    fun resolvedVision(): Triple<String, String, String> = Triple(
        visionApiBaseUrl.ifBlank { apiBaseUrl },
        visionApiKey.ifBlank { apiKey },
        visionModelName.ifBlank { modelName }
    )

    /** 是否已看过首次使用引导 */
    var onboardingDone: Boolean
        get() = sp.getBoolean(KEY_ONBOARDING_DONE, false)
        set(value) = sp.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()

    /** AI 请求次数 */
    var llmRequests: Int
        get() = sp.getInt(KEY_LLM_REQUESTS, 0)
        set(value) = sp.edit().putInt(KEY_LLM_REQUESTS, value).apply()

    /** AI 输入 tokens 累计 */
    var llmPromptTokens: Long
        get() = sp.getLong(KEY_LLM_PROMPT, 0L)
        set(value) = sp.edit().putLong(KEY_LLM_PROMPT, value).apply()

    /** AI 输出 tokens 累计 */
    var llmCompletionTokens: Long
        get() = sp.getLong(KEY_LLM_COMPLETION, 0L)
        set(value) = sp.edit().putLong(KEY_LLM_COMPLETION, value).apply()

    companion object {
        const val DEFAULT_BASE_URL = "https://api.deepseek.com"
        const val DEFAULT_MODEL = "deepseek-chat"
        /** 旧版本的默认 OCR 地址（写死的内网 IP），现已停用，仅用于识别历史配置 */
        const val LEGACY_OCR_SERVER = "http://10.77.187.210:6190"
        // 凭据来自 local.properties（不提交到版本库），未配置时为空，需在设置页填写
        val DEFAULT_BOT_APPID: String = BuildConfig.BOT_APP_ID
        val DEFAULT_BOT_SECRET: String = BuildConfig.BOT_APP_SECRET

        private const val KEY_BASE_URL = "api_base_url"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_MODEL = "model_name"
        private const val KEY_PRIVACY = "privacy_mode"
        private const val KEY_CALENDAR_ID = "calendar_id"
        private const val KEY_MAX_CHARS = "max_chars"
        private const val KEY_XT_COOKIE = "xuexitong_cookie"
        private const val KEY_XT_LAST_SYNC = "xuexitong_last_sync"
        private const val KEY_WARN_RED = "warn_red_days"
        private const val KEY_WARN_ORANGE = "warn_orange_days"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_WALLPAPER = "wallpaper_uri"
        private const val KEY_SYNC_ENABLED = "sync_enabled"
        private const val KEY_SYNC_INTERVAL_HOURS = "sync_interval_hours"
        private const val KEY_REMINDERS = "reminders_enabled"
        private const val KEY_AUTO_IMPORT = "auto_import_clipboard"
        private const val KEY_LAST_AUTO_HASH = "last_auto_import_hash"
        private const val KEY_QQ_NOTIFY = "qq_notify_capture"
        private const val KEY_OCR_SERVER = "ocr_server_url"
        private const val KEY_OCR_PULL = "ocr_pull_enabled"
    private const val KEY_PULL_SUMMARY = "pull_summary"
    private const val KEY_PULL_AT = "pull_at"
    private const val KEY_PULL_ERR_NOTIFY_AT = "pull_err_notify_at"
    private const val KEY_LISTENER_BROKEN_AT = "listener_broken_at"
        private const val KEY_BOT_CONTACT = "bot_contact"
    private const val KEY_BOT_NAME = "bot_name"
    private const val KEY_BOT_APPID = "bot_app_id"
        private const val KEY_BOT_SECRET = "bot_app_secret"
        private const val KEY_BOT_ENABLED = "bot_enabled"
        private const val KEY_CLEANUP_DAYS = "auto_cleanup_days"
        private const val KEY_HOME_SORT = "home_sort_mode"
        private const val KEY_BOT_LAST_OPENID = "bot_last_openid"
        private const val KEY_BOT_AUTOSTART = "bot_autostart"
        private const val KEY_VISION_IMAGE = "vision_image_enabled"
        private const val KEY_VISION_BASE_URL = "vision_api_base_url"
        private const val KEY_VISION_API_KEY = "vision_api_key"
        private const val KEY_VISION_MODEL = "vision_model_name"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_LLM_REQUESTS = "llm_requests"
        private const val KEY_LLM_PROMPT = "llm_prompt_tokens"
        private const val KEY_LLM_COMPLETION = "llm_completion_tokens"
    }
}
