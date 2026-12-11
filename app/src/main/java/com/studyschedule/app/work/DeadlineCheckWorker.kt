package com.studyschedule.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.studyschedule.app.AppGraph
import com.studyschedule.app.data.ScheduleTime
import com.studyschedule.app.notify.Notifications

/** 扫描未来截止的任务，按 3 天 / 1 天 / 3 小时三档推送提醒 */
class DeadlineCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): androidx.work.ListenableWorker.Result {
        val settings = AppGraph.settings
        if (!settings.remindersEnabled) {
            return androidx.work.ListenableWorker.Result.success()
        }
        val now = System.currentTimeMillis()
        val dao = AppGraph.database.scheduleDao()
        // 多取一天：全天日程的 endTime 是当天 00:00，需要靠 effectiveEnd 补到 23:59:59
        dao.getUpcomingDeadlines(now - DAY_MS).forEach { item ->
            val end = ScheduleTime.warnDeadline(item) ?: return@forEach
            if (end <= now) return@forEach
            val remaining = end - now
            val stage = when {
                remaining <= 3L * 3600 * 1000 -> 3
                remaining <= 24L * 3600 * 1000 -> 2
                remaining <= 3L * 24 * 3600 * 1000 -> 1
                else -> 0
            }
            if (stage > item.notifiedStage) {
                val suffix = if (item.endTime == null) "开始" else "截止"
                val label = when (stage) {
                    1 -> "3 天内$suffix"
                    2 -> "24 小时内$suffix"
                    else -> "3 小时内$suffix"
                }
                Notifications.showDeadline(applicationContext, item, label)
                dao.updateNotifiedStage(item.id, stage)
            }
        }
        return androidx.work.ListenableWorker.Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "deadline-check-now"
        private const val DAY_MS = 24L * 3600 * 1000

        fun enqueueOnce(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_NAME,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DeadlineCheckWorker>().build()
            )
        }
    }
}
