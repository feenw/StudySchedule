package com.studyschedule.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 导入去重记录：对归一化后的聊天文本做 SHA-256，
 * 同一段内容重复导入时给出提示。
 */
@Entity(tableName = "import_records")
data class ImportRecordEntity(
    @PrimaryKey val textHash: String,
    val itemCount: Int = 0,
    val importedAt: Long = System.currentTimeMillis()
)
