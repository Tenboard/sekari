package io.github.sekari.data.repository

import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.ReadingHistoryItem
import kotlinx.coroutines.flow.Flow

interface ReadingHistoryRepository {
    fun observeLatestVisitPerWork(): Flow<List<ReadingHistoryItem>>

    suspend fun record(entry: ReadingHistoryEntry)

    /** Deletes the whole selection only if every visit still matches the one shown for confirmation. */
    suspend fun deleteVisitsIfUnchanged(visits: List<ReadingHistoryEntry>): Boolean
}
