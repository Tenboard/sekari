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

    override fun observeHistory(): Flow<List<ReadingHistoryEntry>> = dao.observeHistory()

    override suspend fun record(entry: ReadingHistoryEntry) =
        database.withTransaction {
            val currentCover = dao.findWork(entry.workId)?.coverFileName
            dao.insertHistory(entry.copy(coverFileName = currentCover))
        }
}
