package com.studyschedule.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.core.app.NotificationManagerCompat
import com.studyschedule.app.AppGraph
import com.studyschedule.app.notify.Notifications
import com.studyschedule.app.notify.QqNotificationListener

/**
 * 通知监听保活。
 *
 * 小米/红米等机型在覆盖安装或长时间后台后会让监听服务处于「已授权但未绑定」状态，
 * 此时通知照常弹出但回调不触发，必须反复手动重绑。这个任务每隔一段时间检查一次，
 * 发现未绑定就主动请求系统重新绑定。
 */
class ListenerKeepAliveWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): androidx.work.ListenableWorker.Result {
        val settings = AppGraph.settings
        if (!settings.qqNotifyCapture) return androidx.work.ListenableWorker.Result.success()

        val granted = NotificationManagerCompat.getEnabledListenerPackages(applicationContext)
            .contains(applicationContext.packageName)
        if (!granted) return androidx.work.ListenableWorker.Result.success()

        if (!QqNotificationListener.connected) {
            QqNotificationListener.requestRebind(applicationContext)
            // 实测 MIUI 会忽略 requestRebind，只有系统侧开关能恢复。
            // 因此同时提醒用户，节流为每 2 小时最多一次，避免刷屏。
            val now = System.currentTimeMillis()
            if (now - settings.lastListenerBrokenNotifyAt > 2 * 60 * 60 * 1000L) {
                settings.lastListenerBrokenNotifyAt = now
                Notifications.showListenerBroken(applicationContext)
            }
        }
        return androidx.work.ListenableWorker.Result.success()
    }
}
