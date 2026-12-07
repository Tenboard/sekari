package io.github.sekari.data.repository

interface WorkDeletionRepository {
    /** Deletes the selected works atomically and returns the number still present at deletion time. */
    suspend fun deleteWorks(
        workIds: Set<Long>,
        deleteHistory: Boolean,
    ): Int
}
