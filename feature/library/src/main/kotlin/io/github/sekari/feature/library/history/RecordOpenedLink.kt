package io.github.sekari.feature.library.history

import android.database.SQLException
import android.util.Log
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.repository.ReadingHistoryRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

// Once the external launch has succeeded, another tap or leaving the screen must not cancel the insert.
internal suspend fun ReadingHistoryRepository.recordOpenedLink(entry: ReadingHistoryEntry): Boolean =
    withContext(NonCancellable) {
        try {
            record(entry)
            true
        } catch (error: SQLException) {
            Log.w("Sekari", "Could not save link history", error)
            false
        }
    }
