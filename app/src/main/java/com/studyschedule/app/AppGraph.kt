package com.studyschedule.app

import android.content.Context
import androidx.room.Room
import com.studyschedule.app.data.AppDatabase
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 极简手写依赖容器，避免在 M1 引入 Hilt 等重量级 DI。
 */
object AppGraph {
    lateinit var database: AppDatabase
        private set

    lateinit var settings: SettingsStore
        private set

    /** 当前主题模式，供 Compose 实时响应（system | light | dark） */
    val themeMode = MutableStateFlow("system")

    fun init(context: Context) {
        if (::database.isInitialized) return
        database = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "study_schedule.db"
        ).addMigrations(
            AppDatabase.MIGRATION_1_2,
            AppDatabase.MIGRATION_2_3,
            AppDatabase.MIGRATION_3_4,
            AppDatabase.MIGRATION_4_5,
            AppDatabase.MIGRATION_5_6
        )
            .build()
        settings = SettingsStore(context.applicationContext)
        themeMode.value = settings.themeMode
    }
}
