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

    override suspend fun recordNewVisit(createEntry: (openOrder: Long) -> ReadingHistoryEntry) =
        database.withTransaction {
            val nextOrder = dao.latestOpenOrder() + 1
            saveIfLatest(createEntry(nextOrder))
        }

    override suspend fun record(entry: ReadingHistoryEntry) = database.withTransaction { saveIfLatest(entry) }

    override suspend fun deleteVisitsIfUnchanged(visits: List<ReadingHistoryEntry>): Boolean =
        database.withTransaction {
            if (visits.any { dao.findHistory(it.workId) != it }) return@withTransaction false
            dao.deleteVisits(visits)
            true
        }

    private suspend fun saveIfLatest(entry: ReadingHistoryEntry) {
        val work = dao.findWork(entry.workId) ?: database.workMergeDao().findMergedWork(entry.workId)
        val previous = dao.findHistory(work?.id ?: entry.workId)
        if (!entry.canReplace(previous)) return
        val visit = when {
            work != null -> entry.forWork(work)
            previous != null -> entry.copy(title = previous.title, coverFileName = previous.coverFileName)
            else -> return
        }
        dao.upsertHistory(visit)
    }
}
