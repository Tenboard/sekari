package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource

data class MetadataCandidate(
    val value: String,
    val source: ValueSource,
) {
    init {
        require(value.isNotBlank()) { "A missing metadata field must be null." }
    }
}

data class WorkMetadata(
    val title: MetadataCandidate? = null,
    val authorDisplay: MetadataCandidate? = null,
    val coverImageUrl: MetadataCandidate? = null,
    val contentId: MetadataCandidate? = null,
)

// Constructed only after resolving and validating a public work detail page.
data class WorkMetadataResult(
    val originalUrl: String,
    val finalUrl: String,
    val resolvedPlatform: Platform,
    val metadata: WorkMetadata,
)
