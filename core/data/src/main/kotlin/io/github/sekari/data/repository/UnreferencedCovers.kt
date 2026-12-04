package io.github.sekari.data.repository

import android.util.Log
import androidx.room.withTransaction
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.LibraryDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

// File deletion cannot be rolled back. Call after the ownership changes commit.
internal suspend fun LibraryDatabase.deleteUnreferencedCovers(
    covers: CoverStorage,
    names: Collection<String>,
) {
    if (names.isEmpty()) return
    withContext(NonCancellable + Dispatchers.IO) {
        for (name in names) {
            try {
                withTransaction {
                    if (CoverStorage.isValidFileName(name) && !dao().isCoverInUse(name)) covers.deleteSavedCover(name)
                }
            } catch (failure: Exception) {
                Log.w("CoverStorage", "사용하지 않는 표지를 정리하지 못했습니다.", failure)
            }
        }
    }
}
