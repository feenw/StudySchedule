package com.studyschedule.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.studyschedule.app.AppGraph
import com.studyschedule.app.notify.Notifications
import com.studyschedule.app.sync.QqBotPullEngine

/** 定时从本地 OCR 服务拉取 QQ 机器人消息并解析成日程 */
class OcrPullWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): androidx.work.ListenableWorker.Result {
        val settings = AppGraph.settings
        if (!settings.ocrPullEnabled) return androidx.work.ListenableWorker.Result.success()
        if (!settings.ocrServerConfigured) {
            // 之前直接 return，点了「立即拉取」什么都不会发生；至少把原因记下来
            settings.lastPullAt = System.currentTimeMillis()
            settings.lastPullSummary = "失败：未填写服务器地址"
            return androidx.work.ListenableWorker.Result.success()
        }
        val result = QqBotPullEngine(applicationContext).pull(settings)
        val now = System.currentTimeMillis()
        settings.lastPullAt = now
        when {
            result.error != null -> {
                settings.lastPullSummary = "失败：${result.error}"
                // 每 15 分钟拉一次，失败通知节流到 2 小时一次，避免刷屏
                if (now - settings.lastPullErrorNotifyAt > 2 * 60 * 60 * 1000L) {
                    settings.lastPullErrorNotifyAt = now
                    Notifications.showBotPullError(applicationContext, result.error)
                }
            }
            result.inserted > 0 -> {
                settings.lastPullSummary = "成功：新增 ${result.inserted} 条"
                Notifications.showBotPull(applicationContext, result.inserted)
            }
            else -> settings.lastPullSummary = "成功：没有新消息"
        }
        return androidx.work.ListenableWorker.Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "qq-bot-pull-now"

        fun enqueueOnce(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_NAME,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<OcrPullWorker>().build()
            )
        }
    }
}
