package com.studyschedule.app.notify

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.studyschedule.app.AppGraph
import com.studyschedule.app.ai.RuleBasedParser
import com.studyschedule.app.sync.QqAutoSaver
import com.studyschedule.app.textimport.QqMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.time.LocalDate

/**
 * QQ 通知监听：只在 QQ 产生通知时读取标题/正文，识别其中含时间信息的消息并自动入库。
 *
 * 不读取 QQ 数据、不操作 QQ 界面；覆盖范围仅限 QQ 主动发出的通知（如 @全体成员/@我）。
 *
 * 注意（2026-12 修复）：服务必须 `android:exported="true"`，否则 system_server 无法绑定，
 * `onNotificationPosted` 永远不会被回调——表现为“通知正常弹出但一条日程都不加”。
 */
class QqNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        Log.i(TAG, "listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        connected = false
        Log.w(TAG, "listener disconnected（系统回收或未授予通知使用权）")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        val pkg = notification.packageName
        if (pkg != QQ_PKG && pkg != TIM_PKG) return
        val settings = runCatching { AppGraph.settings }.getOrNull() ?: return
        if (!settings.qqNotifyCapture) return

        val extras = notification.notification.extras
        val title = firstText(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
        )
        val text = collectBody(extras)
        Log.i(TAG, "posted from=$pkg titleLen=${title.length} bodyLen=${text.length} body=${text.take(60)}")

        if (text.length < MIN_BODY) {
            Log.i(TAG, "skip: 正文太短（${text.length}）")
            return
        }

        val hash = sha256("$pkg|$title|$text")
        if (isSeen(this, hash)) {
            Log.i(TAG, "skip: 同内容已处理过")
            return
        }

        scope.launch {
            val today = LocalDate.now()
            val messages = listOf(QqMessage(title.ifBlank { "QQ 群消息" }, text))
            val extracted = RuleBasedParser.parse(messages, today, keepLongUndated = true)
                .filter { it.title.isNotBlank() }
            Log.i(TAG, "parsed=${extracted.size}")
            if (extracted.isEmpty()) {
                Log.i(TAG, "skip: 规则未识别出含日期/时间的事项")
            } else {
                val saved = QqAutoSaver.save(
                    this@QqNotificationListener,
                    extracted,
                    title,
                    settings
                )
                Log.i(TAG, "saved=$saved")
                if (saved > 0) {
                    Notifications.showAutoImport(this@QqNotificationListener, saved)
                }
            }
            remember(this@QqNotificationListener, hash)
        }
    }

    /**
     * QQ 的通知正文不一定在 EXTRA_TEXT：群消息经常只在 EXTRA_TEXT_LINES，
     * 多行会话还可能塞进 EXTRA_BIG_TEXT 或 EXTRA_MESSAGES。这里全部收一遍。
     */
    private fun collectBody(extras: Bundle): String {
        val parts = mutableListOf<String>()

        listOf(
            Notification.EXTRA_TEXT,
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUMMARY_TEXT,
            Notification.EXTRA_INFO_TEXT,
            Notification.EXTRA_SUB_TEXT
        ).forEach { key ->
            extras.getCharSequence(key)?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { parts += it }
        }

        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { line ->
            line?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
        }

        // MessagingStyle 走的 EXTRA_MESSAGES（Parcelable[] of Bundle）
        runCatching {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.forEach { parcelable ->
                val bundle = parcelable as? Bundle ?: return@forEach
                bundle.getCharSequence("text")?.toString()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { parts += it }
            }
        }

        return parts.distinct().joinToString("\n")
    }

    private fun firstText(vararg values: CharSequence?): String =
        values.firstOrNull { !it.isNullOrBlank() }?.toString()?.trim().orEmpty()

    companion object {
        private const val TAG = "QqNotify"
        private const val QQ_PKG = "com.tencent.mobileqq"
        private const val TIM_PKG = "com.tencent.tim"
        private const val MIN_BODY = 6
        private const val PREFS = "qq_notify_seen"
        private const val KEY_SEEN = "seen_hashes"

        /** 监听服务当前是否已被系统绑定（供设置页展示诊断状态） */
        @Volatile
        var connected: Boolean = false
            private set

        fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
                .joinToString("") { "%02x".format(it) }

        /**
         * 请求系统重新绑定监听服务。
         * 授予通知使用权、或在 MIUI 上打开“自启动”后，系统不一定会立刻重连，
         * 这时代码里主动 requestRebind 一下比让用户重启手机靠谱。
         */
        fun requestRebind(context: Context) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(context, QqNotificationListener::class.java)
                )
            }
        }

        /** 去重窗口：只压住同一条通知的重复投递，过了这个时间同一句话仍然可以再入库 */
        private const val SEEN_TTL_MS = 10 * 60 * 1000L
        private const val SEEN_MAX = 80

        private fun isSeen(context: Context, hash: String): Boolean {
            val now = System.currentTimeMillis()
            return readSeen(context).any { (h, ts) -> h == hash && now - ts < SEEN_TTL_MS }
        }

        private fun remember(context: Context, hash: String) {
            val now = System.currentTimeMillis()
            val kept = readSeen(context)
                .filter { (_, ts) -> now - ts < SEEN_TTL_MS }
                .toMutableList()
            kept.add(hash to now)
            while (kept.size > SEEN_MAX) kept.removeAt(0)
            val encoded = kept.map { "${it.first}:${it.second}" }.toSet()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_SEEN, encoded).apply()
        }

        /** 旧版本存的是纯 hash（无时间戳），按“已过期”处理，避免继续永久屏蔽 */
        private fun readSeen(context: Context): List<Pair<String, Long>> =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_SEEN, emptySet())
                ?.mapNotNull { entry ->
                    val sep = entry.lastIndexOf(':')
                    if (sep <= 0) return@mapNotNull null
                    val ts = entry.substring(sep + 1).toLongOrNull() ?: return@mapNotNull null
                    entry.substring(0, sep) to ts
                }
                ?: emptyList()
    }
}
