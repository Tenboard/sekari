package io.github.sekari.data.repository

import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.ReadingHistoryItem
import kotlinx.coroutines.flow.Flow

interface ReadingHistoryRepository {
    fun observeLatestVisitPerWork(): Flow<List<ReadingHistoryItem>>

    suspend fun record(entry: ReadingHistoryEntry)

    suspend fun deleteVisits(visits: List<ReadingHistoryEntry>)
}
