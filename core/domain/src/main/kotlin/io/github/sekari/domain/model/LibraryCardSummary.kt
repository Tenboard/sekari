package io.github.sekari.domain.model

data class LibraryCardSummary(
    val workId: Long,
    val title: String,
    val kind: String,
    val coverFileName: String? = null,
    val editionId: Long? = null,
    val editionUnit: LibraryEditionUnit? = null,
    val editionLabel: String? = null,
) {
    val unitLabel: String? get() = editionUnit?.label
}

enum class LibraryEditionUnit(
    val label: String,
) {
    VOLUME("단행본"),
    EPISODE("연재"),
}
