package io.github.sekari.data.repository

import io.github.sekari.data.metadata.MetadataLookupResult

fun interface WorkMetadataRepository {
    suspend fun lookup(originalUrl: String): MetadataLookupResult
}
