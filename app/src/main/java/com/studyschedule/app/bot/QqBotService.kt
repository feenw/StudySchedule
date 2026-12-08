package com.studyschedule.app.bot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

/** 保持机器人 WebSocket 常驻的前台服务 */
class QqBotService : Service() {

    private var client: QqBotClient? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var idleWatcher: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        val powerManager = getSystemService(POWER_SERVICE) as? PowerManager
        wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "studyschedule:qqbot"
        )?.apply { acquire(10 * 60 * 1000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (client == null) {
            client = QqBotClient(this).also { it.start() }
        }
        startIdleWatcher()
        return START_STICKY
    }

    private fun startIdleWatcher() {
        if (idleWatcher?.isAlive == true) return
        idleWatcher = Thread {
            try {
                while (true) {
                    Thread.sleep(15_000)
                    // WakeLock 只申请了 10 分钟，到期会被系统自动释放；
                    // 这里每 15 秒补一次，否则服务还活着、WebSocket 却在 Doze 里断掉
                    runCatching {
                        wakeLock?.let { if (!it.isHeld) it.acquire(10 * 60 * 1000L) }
                    }
                    val idle = System.currentTimeMillis() - (client?.lastActivityAt ?: 0)
                    if (idle >= IDLE_TIMEOUT_MS) {
                        val openId = QqBotRuntime.lastUserOpenId
                            .ifBlank { com.studyschedule.app.AppGraph.settings.botLastOpenId }
                        if (openId.isNotBlank()) {
                            runCatching {
                                QqBotApi.replyC2C(openId, "", "机器人已关闭，如需打开请启动软件")
                            }
                        }
                        // 自动停止时同步关闭设置里的开关，否则首页显示"已关闭"、
                        // 设置里开关却是开的，状态自相矛盾
                        com.studyschedule.app.AppGraph.settings.botEnabled = false
                        QqBotRuntime.setStatus("空闲 3 分钟，已自动停止")
                        stopSelf()
                        break
                    }
                    val remain = (IDLE_TIMEOUT_MS - idle) / 1000
                    QqBotRuntime.setStatus("运行中（${remain} 秒后自动停止）")
                }
            } catch (e: InterruptedException) {
                // 服务被手动关闭，正常退出监听线程
            }
        }.apply { isDaemon = true }
        idleWatcher?.start()
    }

    override fun onDestroy() {
        idleWatcher?.interrupt()
        idleWatcher = null
        client?.stop()
        client = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "QQ 机器人同步",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("QQ 机器人同步")
            .setContentText("正在接收私聊消息并识别图片")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    companion object {
        private const val CHANNEL_ID = "qq_bot_status"
        private const val NOTIFICATION_ID = 2001
        private const val IDLE_TIMEOUT_MS = 3 * 60 * 1000L
    }
}
