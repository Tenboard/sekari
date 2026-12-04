package io.github.sekari.data.repository

import io.github.sekari.data.CoverStorage
import io.github.sekari.data.LibraryDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

class StartupCoverCleanup @Inject constructor(
    private val covers: CoverStorage,
    private val database: LibraryDatabase,
) {
    suspend fun run() {
        val candidates = withContext(Dispatchers.IO) { covers.takeStartupCoverNames() }
        if (candidates.isEmpty()) return
        val referenced = database.dao().referencedCoverNames().toHashSet()
        database.deleteUnreferencedCovers(covers, candidates - referenced)
    }
}
