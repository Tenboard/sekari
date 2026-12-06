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
) {
    internal fun forWork(work: Work) = copy(workId = work.id, title = work.title, coverFileName = work.coverFileName)

    internal fun canReplace(previous: ReadingHistoryEntry?): Boolean =
        when {
            previous == null -> true

            openedAt != previous.openedAt -> openedAt > previous.openedAt

            // At the same millisecond, keep the surviving work's visit over an absorbed work's visit.
            else -> workId == previous.workId
        }
}

data class ReadingHistoryItem(
    @Embedded val entry: ReadingHistoryEntry,
    val removedFromLibrary: Boolean,
)
