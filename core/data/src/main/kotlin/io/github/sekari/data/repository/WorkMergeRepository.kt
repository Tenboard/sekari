package io.github.sekari.data.repository

import io.github.sekari.data.Work
import kotlinx.coroutines.flow.Flow
import java.io.File

interface WorkMergeRepository {
    val works: Flow<List<Work>>

    fun savedCoverFile(fileName: String): File?

    suspend fun completedWorkId(operationId: String): Long?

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
