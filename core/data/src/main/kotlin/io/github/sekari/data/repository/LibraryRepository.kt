package io.github.sekari.data.repository

import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.WorkWithEditions
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.model.SaveResult
import kotlinx.coroutines.flow.Flow

interface LibraryRepository {
    val works: Flow<List<WorkWithEditions>>
    val entries: Flow<List<LibraryEntry>>

    fun observeWorkDetail(workId: Long): Flow<WorkDetailRecord?>

    suspend fun saveNewWork(request: NewWorkRequest): Long

    suspend fun save(request: SaveRequest): SaveResult
}
