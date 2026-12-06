package io.github.sekari.data.repository

import io.github.sekari.data.ReadingHistoryEntry
import kotlinx.coroutines.flow.Flow

interface ReadingHistoryRepository {
    fun observeLatestVisitPerWork(): Flow<List<ReadingHistoryEntry>>

    suspend fun record(entry: ReadingHistoryEntry)

    suspend fun deleteVisits(visits: List<ReadingHistoryEntry>)
}
