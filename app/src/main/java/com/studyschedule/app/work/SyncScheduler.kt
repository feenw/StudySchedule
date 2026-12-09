package com.studyschedule.app.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.studyschedule.app.AppGraph
import com.studyschedule.app.notify.Notifications
import java.util.concurrent.TimeUnit

/** 统一调度后台同步与提醒检查 */
object SyncScheduler {

    const val SYNC_WORK = "xuexitong-periodic-sync"
    const val REMINDER_WORK = "deadline-reminder-check"
    const val OCR_PULL_WORK = "qq-bot-ocr-pull"
    const val CLEANUP_WORK = "expired-cleanup"
    const val LISTENER_KEEPALIVE_WORK = "notification-listener-keepalive"

    /**
     * 重新对齐后台任务。
     *
     * 注意：这里**不能**先 cancel 再 enqueue。周期任务一旦取消，下次触发时间会被重置为零点，
     * 而本方法每次冷启动都会调用——用户开得越勤，24 小时的清理和 1 小时的提醒就永远不会触发。
     * 正确做法是用 UPDATE 覆盖规格（保留原有排期），只在功能关闭时才 cancel。
     */
    fun schedule(context: Context) {
        Notifications.ensureChannels(context)
        val settings = AppGraph.settings
        val workManager = WorkManager.getInstance(context)

        // 通知监听保活：已授权但未绑定时自动请求重绑（最短周期 15 分钟）
        if (settings.qqNotifyCapture) {
            val keepAlive = PeriodicWorkRequestBuilder<ListenerKeepAliveWorker>(
                15, TimeUnit.MINUTES
            ).build()
            workManager.enqueueUniquePeriodicWork(
                LISTENER_KEEPALIVE_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                keepAlive
            )
        } else {
            workManager.cancelUniqueWork(LISTENER_KEEPALIVE_WORK)
        }

        if (settings.syncEnabled && settings.xuexitongCookie.isNotBlank()) {
            val request = PeriodicWorkRequestBuilder<PeriodicSyncWorker>(
                settings.syncIntervalHours.toLong(),
                TimeUnit.HOURS
            ).setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            ).build()
            workManager.enqueueUniquePeriodicWork(
                SYNC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            workManager.cancelUniqueWork(SYNC_WORK)
        }

        if (settings.remindersEnabled) {
            val request = PeriodicWorkRequestBuilder<DeadlineCheckWorker>(1, TimeUnit.HOURS).build()
            workManager.enqueueUniquePeriodicWork(
                REMINDER_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            workManager.cancelUniqueWork(REMINDER_WORK)
        }

        if (settings.ocrPullEnabled && settings.ocrServerConfigured) {
            val request = PeriodicWorkRequestBuilder<OcrPullWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                ).build()
            workManager.enqueueUniquePeriodicWork(
                OCR_PULL_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            workManager.cancelUniqueWork(OCR_PULL_WORK)
        }

        if (settings.autoCleanupDays >= 0) {
            val request = PeriodicWorkRequestBuilder<CleanupWorker>(24, TimeUnit.HOURS).build()
            workManager.enqueueUniquePeriodicWork(
                CLEANUP_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            workManager.cancelUniqueWork(CLEANUP_WORK)
        }
    }
}
