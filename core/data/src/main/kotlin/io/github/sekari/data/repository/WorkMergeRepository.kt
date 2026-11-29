package io.github.sekari.data.repository

import io.github.sekari.data.Work
import kotlinx.coroutines.flow.Flow
import java.io.File

interface WorkMergeRepository {
    val works: Flow<List<Work>>

    fun savedCoverFile(fileName: String): File?

    suspend fun completedWorkId(operationId: String): Long?

    /** Returns null if the work no longer exists. Read failures propagate to the caller. */
    suspend fun loadWork(workId: Long): MergeWorkData?

    suspend fun pair(
        firstId: Long,
        secondId: Long,
    ): MergePair

    suspend fun merge(
        operationId: String,
        pair: MergePair,
        choice: MergeChoice,
    ): Long
}

data class MergeWorkData(
    val snapshot: MergeSnapshot,
    val missingCovers: Set<String>,
)
