package io.github.sekari.data.repository

import androidx.room.withTransaction
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.ReadingHistoryEntry
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

internal class ReadingHistoryRepositoryImpl @Inject constructor(
    private val database: LibraryDatabase,
) : ReadingHistoryRepository {
    private val dao = database.dao()

    override fun observeLatestVisitPerWork(): Flow<List<ReadingHistoryEntry>> = dao.observeLatestVisitPerWork()

    override suspend fun deleteVisits(visits: List<ReadingHistoryEntry>) = dao.deleteVisits(visits)

    override suspend fun record(entry: ReadingHistoryEntry) =
        database.withTransaction {
            val previous = dao.findHistory(entry.workId)
            if (previous != null && previous.openedAt > entry.openedAt) return@withTransaction
            val work = dao.findWork(entry.workId)
            val cover = if (work == null) previous?.coverFileName else work.coverFileName
            dao.upsertHistory(entry.copy(coverFileName = cover))
        }
}
