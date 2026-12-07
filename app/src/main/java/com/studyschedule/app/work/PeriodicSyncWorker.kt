package com.studyschedule.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.studyschedule.app.AppGraph
import com.studyschedule.app.notify.Notifications
import com.studyschedule.app.sync.XuexitongSyncEngine

/** 后台定时同步学习通任务 */
class PeriodicSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): androidx.work.ListenableWorker.Result {
        val settings = AppGraph.settings
        if (!settings.syncEnabled) return androidx.work.ListenableWorker.Result.success()
        if (settings.xuexitongCookie.isBlank()) {
            return androidx.work.ListenableWorker.Result.success()
        }
        val result = XuexitongSyncEngine(applicationContext).sync(settings)
        if (result.error == null) {
            if (result.changed && result.inserted > 0) {
                Notifications.showSync(applicationContext, result.inserted)
            }
            DeadlineCheckWorker.enqueueOnce(applicationContext)
        } else if (result.error.contains("登录")) {
            // 登录态失效：提醒用户重新登录
            Notifications.showLoginExpired(applicationContext)
        }
        // 失败时也返回 success，避免 WorkManager 高频重试触发学习通风控
        return androidx.work.ListenableWorker.Result.success()
    }
}
