package io.github.sekari.domain.usecase

import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.WorkWithEditions
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.repository.LibraryRepository
import kotlinx.coroutines.flow.Flow

internal abstract class ReadOnlyLibraryRepository : LibraryRepository {
    override val works: Flow<List<WorkWithEditions>> get() = error("Unexpected library query")
    override val entries: Flow<List<LibraryEntry>> get() = error("Unexpected edition query")

    override fun observeWorkDetail(workId: Long): Flow<WorkDetailRecord?> = error("Unexpected detail query")

    override suspend fun saveNewWork(request: NewWorkRequest): Nothing = error("Unexpected write")

    override suspend fun save(request: SaveRequest): Nothing = error("Unexpected write")
}
