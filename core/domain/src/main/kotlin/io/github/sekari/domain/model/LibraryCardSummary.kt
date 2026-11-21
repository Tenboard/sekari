package io.github.sekari.domain.model

data class LibraryCardSummary(
    val workId: Long,
    val title: String,
    val kind: String,
    val coverFileName: String? = null,
    val editionId: Long? = null,
    val editionUnit: LibraryEditionUnit? = null,
    val editionLabel: String? = null,
)

enum class LibraryEditionUnit { VOLUME, EPISODE }
