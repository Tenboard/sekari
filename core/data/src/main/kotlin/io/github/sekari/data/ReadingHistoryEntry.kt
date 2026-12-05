package io.github.sekari.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Snapshot of one successful link launch. It can outlive the work and its platform links. */
@Entity(tableName = "reading_history", indices = [Index("workId"), Index("openedAt")])
data class ReadingHistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workId: Long,
    val title: String,
    val coverFileName: String? = null,
    val platform: String,
    val url: String,
    val selectionLabel: String?,
    val openedAt: Long,
)
