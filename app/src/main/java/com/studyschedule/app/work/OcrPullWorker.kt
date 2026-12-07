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
        if (!settings.ocrServerConfigured) return androidx.work.ListenableWorker.Result.success()
        val result = QqBotPullEngine(applicationContext).pull(settings)
        if (result.error == null && result.inserted > 0) {
            Notifications.showBotPull(applicationContext, result.inserted)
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
