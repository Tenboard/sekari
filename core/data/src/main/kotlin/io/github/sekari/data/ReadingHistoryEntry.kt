package io.github.sekari.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Most recent successful link launch for a work. It can outlive the work and its platform links. */
@Entity(tableName = "reading_history", indices = [Index("openedAt")])
data class ReadingHistoryEntry(
    @PrimaryKey val workId: Long,
    val title: String,
    val coverFileName: String? = null,
    val platform: String,
    val url: String,
    val selectionLabel: String?,
    val openedAt: Long,
)

data class ReadingHistoryItem(
    @Embedded val entry: ReadingHistoryEntry,
    val removedFromLibrary: Boolean,
)
