package io.github.sekari.data.repository

import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.model.SaveResult
import kotlinx.coroutines.flow.Flow

interface LibraryRepository {
    val entries: Flow<List<LibraryEntry>>

    suspend fun save(request: SaveRequest): SaveResult
}
