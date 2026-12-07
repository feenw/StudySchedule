package com.studyschedule.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.studyschedule.app.AppGraph
import com.studyschedule.app.calendar.CalendarWriter

/** 每天清理超过保留天数的过期日程（含系统日历事件） */
class CleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): androidx.work.ListenableWorker.Result {
        val settings = AppGraph.settings
        val days = settings.autoCleanupDays
        if (days < 0) return androidx.work.ListenableWorker.Result.success()

        // 全天日程的 endTime 是结束日 00:00，多留一天余量，避免“保留 7 天”实际只留 6 天
        val cutoff = System.currentTimeMillis() - days * 24L * 3600 * 1000 - 24L * 3600 * 1000
        val dao = AppGraph.database.scheduleDao()
        val calendar = CalendarWriter(applicationContext, settings)
        dao.getExpiredBefore(cutoff).forEach { item ->
            item.calendarEventId?.let { runCatching { calendar.deleteEvent(it) } }
            dao.deleteById(item.id)
        }
        return androidx.work.ListenableWorker.Result.success()
    }
}
