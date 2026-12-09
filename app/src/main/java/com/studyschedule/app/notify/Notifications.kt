package com.studyschedule.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.studyschedule.app.MainActivity
import com.studyschedule.app.data.ScheduleItemEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Notifications {

    const val CHANNEL_DEADLINE = "deadline_reminder"
    const val CHANNEL_SYNC = "sync_status"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DEADLINE,
                    "截止提醒",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_SYNC,
                    "同步状态",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
    }

    fun canNotify(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun showDeadline(context: Context, item: ScheduleItemEntity, remainingLabel: String) {
        if (!canNotify(context)) return
        val deadlineText = item.endTime?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
        } ?: "-"
        val notification = NotificationCompat.Builder(context, CHANNEL_DEADLINE)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("即将截止：${item.title}")
            .setContentText("$deadlineText 截止（$remainingLabel）")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(item.id.toInt(), notification)
    }

    fun showSync(context: Context, inserted: Int) {
        if (!canNotify(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("学习通同步完成")
            .setContentText("已更新 $inserted 条任务，可在首页查看")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(1001, notification)
    }

    fun showLoginExpired(context: Context) {
        if (!canNotify(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("学习通登录已失效")
            .setContentText("自动同步已暂停，请打开应用重新登录")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(1002, notification)
    }

    fun showAutoImport(context: Context, count: Int) {
        if (!canNotify(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("已自动添加 QQ 日程")
            .setContentText("从 QQ 通知中识别到 $count 条日程，可在首页查看")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(1003, notification)
    }

    fun showBotPull(context: Context, count: Int) {
        if (!canNotify(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("QQ 机器人同步完成")
            .setContentText("解析出 $count 条日程，可在首页查看")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(1004, notification)
    }

    /**
     * 通知抓取失效提醒。
     * 用户通常不会一直开着 App，仅靠首页红卡很容易错过；
     * 监听服务未绑定时主动发一条通知，点击直达系统通知使用权页面。
     */
    fun showListenerBroken(context: Context) {
        if (!canNotify(context)) return
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(
            context,
            1006,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("通知抓取未生效")
            .setContentText("点击进入通知使用权页面，把「学习日程助手」的开关关掉再打开")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        NotificationManagerCompat.from(context).notify(1006, notification)
    }

    /** 拉取失败提示：否则用户只会看到"开了定时拉取却永远没反应" */
    fun showBotPullError(context: Context, message: String) {
        if (!canNotify(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("电脑端拉取失败")
            .setContentText(message.take(60))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        NotificationManagerCompat.from(context).notify(1005, notification)
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
