package com.studyschedule.app.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ScheduleItemEntity::class, ImportRecordEntity::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun scheduleDao(): ScheduleDao
    abstract fun importDao(): ImportDao

    companion object {
        /** v1 → v2：新增分类与"时间未定"标记 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE schedule_items ADD COLUMN category TEXT NOT NULL DEFAULT 'other'"
                )
                database.execSQL(
                    "ALTER TABLE schedule_items ADD COLUMN timeSpecified INTEGER NOT NULL DEFAULT 1"
                )
            }
        }

        /** v2 → v3：原消息发件人与发送时间 */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE schedule_items ADD COLUMN sender TEXT")
                database.execSQL("ALTER TABLE schedule_items ADD COLUMN messageTime INTEGER")
            }
        }

        /** v3 → v4：截止提醒已发送阶段 */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE schedule_items ADD COLUMN notifiedStage INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /** v4 → v5：日期不明确标记 */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE schedule_items ADD COLUMN undated INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /** v5 → v6：未读标记 */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE schedule_items ADD COLUMN unread INTEGER NOT NULL DEFAULT 0"
                )
            }
        }
    }
}
