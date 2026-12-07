package com.studyschedule.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduleDao {

    @Insert
    suspend fun insert(item: ScheduleItemEntity): Long

    @Update
    suspend fun update(item: ScheduleItemEntity)

    @Query("SELECT * FROM schedule_items ORDER BY startTime ASC")
    fun observeAll(): Flow<List<ScheduleItemEntity>>

    @Query("DELETE FROM schedule_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE schedule_items SET unread = 0 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE schedule_items SET unread = 0")
    suspend fun markAllRead()

    @Query(
        "SELECT COUNT(*) FROM schedule_items " +
            "WHERE title = :title AND startTime = :startTime AND source = :source"
    )
    suspend fun countSame(title: String, startTime: Long, source: String): Int

    /** 同一起始时间的全部日程，供“相似标题”判重使用 */
    @Query("SELECT * FROM schedule_items WHERE startTime = :startTime")
    suspend fun getByStartTime(startTime: Long): List<ScheduleItemEntity>

    @Query("SELECT * FROM schedule_items WHERE source = :source")
    suspend fun getBySource(source: String): List<ScheduleItemEntity>

    /**
     * 未来截止的日程，用于提醒扫描。
     * 传 `since = now - 1 天`：全天日程的 endTime 存的是当天 00:00，
     * 若按 `endTime > now` 过滤，当天的全天任务会被判定为“已过去”而永远拿不到提醒。
     * 精确的“是否已过期”由 [com.studyschedule.app.data.ScheduleTime.effectiveEnd] 再判一次。
     */
    @Query(
        "SELECT * FROM schedule_items " +
            "WHERE endTime IS NOT NULL AND endTime > :since ORDER BY endTime ASC"
    )
    suspend fun getUpcomingDeadlines(since: Long): List<ScheduleItemEntity>

    @Query("UPDATE schedule_items SET notifiedStage = :stage WHERE id = :id")
    suspend fun updateNotifiedStage(id: Long, stage: Int)

    /** 截止时间早于 cutoff 的过期日程，用于自动清理 */
    @Query("SELECT * FROM schedule_items WHERE endTime IS NOT NULL AND endTime < :cutoff")
    suspend fun getExpiredBefore(cutoff: Long): List<ScheduleItemEntity>

    @Query("SELECT COUNT(*) FROM schedule_items")
    suspend fun count(): Int
}

@Dao
interface ImportDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(record: ImportRecordEntity)

    @Query("SELECT * FROM import_records WHERE textHash = :hash LIMIT 1")
    suspend fun find(hash: String): ImportRecordEntity?
}
