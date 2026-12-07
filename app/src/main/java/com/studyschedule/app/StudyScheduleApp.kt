package com.studyschedule.app

import android.app.Application
import com.studyschedule.app.notify.Notifications
import com.studyschedule.app.work.SyncScheduler

class StudyScheduleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        Notifications.ensureChannels(this)
        SyncScheduler.schedule(this)
    }
}
