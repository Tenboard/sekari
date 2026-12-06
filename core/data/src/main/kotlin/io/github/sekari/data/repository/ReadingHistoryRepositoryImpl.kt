package io.github.sekari.data.repository

import androidx.room.withTransaction
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.ReadingHistoryItem
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

internal class ReadingHistoryRepositoryImpl @Inject constructor(
    private val database: LibraryDatabase,
) : ReadingHistoryRepository {
    private val dao = database.dao()

    override fun observeLatestVisitPerWork(): Flow<List<ReadingHistoryItem>> = dao.observeLatestVisitPerWork()

    override suspend fun deleteVisitsIfUnchanged(visits: List<ReadingHistoryEntry>): Boolean =
        database.withTransaction {
            if (visits.any { dao.findHistory(it.workId) != it }) return@withTransaction false
            dao.deleteVisits(visits)
            true
        }

    override suspend fun record(entry: ReadingHistoryEntry) =
        database.withTransaction {
            val previous = dao.findHistory(entry.workId)
            if (previous != null && previous.openedAt > entry.openedAt) return@withTransaction
            val work = dao.findWork(entry.workId)
            // A launch that completes after both the work and its history were deleted must stay deleted.
            if (work == null && previous == null) return@withTransaction
            val cover = if (work == null) previous?.coverFileName else work.coverFileName
            dao.upsertHistory(entry.copy(coverFileName = cover))
        }
}
