package io.github.sekari.data.repository

import androidx.room.withTransaction
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.LibraryDatabase
import javax.inject.Inject

internal class WorkDeletionRepositoryImpl @Inject constructor(
    private val database: LibraryDatabase,
    private val covers: CoverStorage,
) : WorkDeletionRepository {
    override suspend fun deleteWorks(
        workIds: Set<Long>,
        deleteHistory: Boolean,
    ): Int {
        val dao = database.dao()
        val discardedCovers = mutableSetOf<String>()
        val deleted = database.withTransaction {
            // Older Android SQLite versions limit a statement to 999 bind parameters.
            workIds.chunked(999).sumOf { ids ->
                if (deleteHistory) {
                    val visits = dao.historyForExistingWorks(ids)
                    visits.mapNotNullTo(discardedCovers) { it.coverFileName }
                    dao.deleteVisits(visits)
                }
                discardedCovers += dao.coverNamesForWorks(ids)
                dao.deleteRangesForWorks(ids)
                dao.deleteLinksForWorks(ids)
                dao.deleteEditionsForWorks(ids)
                dao.deleteMergeCommitsForWorks(ids)
                dao.deleteWorks(ids)
            }
        }
        database.deleteUnreferencedCovers(covers, discardedCovers)
        return deleted
    }
}
