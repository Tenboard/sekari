package io.github.sekari.domain.model

data class LibraryWorkDetail(
    val summary: LibraryCardSummary,
    val authorDisplay: String?,
    val editions: List<LibraryEditionDetail>,
)

data class LibraryEditionDetail(
    val id: Long,
    val unit: LibraryEditionUnit?,
    val label: String,
    val holdingsByPlatform: Map<String, List<LibraryPlatformHolding>>,
) {
    val ownedCount: Long = holdingsByPlatform.values
        .flatten()
        .flatMap(LibraryPlatformHolding::ranges)
        .countDistinctOwnedNumbers()
}

enum class LibraryEditionUnit(
    val label: String,
) {
    VOLUME("단행본"),
    EPISODE("연재"),
}

data class LibraryPlatformHolding(
    val linkId: Long,
    val originalUrl: String?,
    val finalUrl: String?,
    val ranges: List<LongRange>,
)

fun List<LongRange>.countDistinctOwnedNumbers(): Long {
    var count = 0L
    var lastCounted = 0L
    for (range in sortedBy { it.first }) {
        if (range.last <= lastCounted) continue
        count += range.last - maxOf(lastCounted, range.first - 1)
        lastCounted = range.last
    }
    return count
}
