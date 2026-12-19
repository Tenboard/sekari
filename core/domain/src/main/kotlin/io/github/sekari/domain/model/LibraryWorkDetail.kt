package io.github.sekari.domain.model

data class LibraryWorkDetail(
    val summary: LibraryCardSummary,
    val authorDisplay: String?,
    val unitHoldings: List<LibraryUnitHoldings>,
)

data class LibraryUnitHoldings(
    val id: Long,
    val unit: LibraryHoldingUnit?,
    val holdingsByPlatform: Map<String, List<LibraryPlatformHolding>>,
) {
    val ownedCount: Long = holdingsByPlatform.values
        .flatten()
        .flatMap(LibraryPlatformHolding::numberRanges)
        .countDistinctOwnedNumbers()

    fun nextHolding(): NextHolding? {
        if (unit == null) return null
        var highest = 0L
        var source: String? = null
        for ((platform, holdings) in holdingsByPlatform) {
            for (holding in holdings) {
                val last = holding.numberRanges.maxOfOrNull { it.last } ?: continue
                if (last > highest) {
                    highest = last
                    source = platform
                }
            }
        }
        return if (highest == Long.MAX_VALUE) null else NextHolding(highest + 1, source)
    }

    fun rangesAfterAdding(
        platform: String,
        number: Long,
    ): List<LongRange> {
        val current = holdingsByPlatform.getValue(platform).flatMap(LibraryPlatformHolding::numberRanges)
        return (current + listOf(number..number)).summarizeOwnedRanges().ranges
    }
}

data class NextHolding(
    val number: Long,
    val previousPlatform: String?,
)

enum class LibraryHoldingUnit(
    val label: String,
) {
    VOLUME("단행본"),
    EPISODE("연재"),
}

data class LibraryPlatformHolding(
    val linkId: Long,
    val originalUrl: String?,
    val finalUrl: String?,
    val ranges: List<LibraryHoldingRange>,
) {
    val numberRanges: List<LongRange> get() = ranges.map(LibraryHoldingRange::numbers)
}

data class LibraryHoldingRange(
    val rangeId: Long,
    val numbers: LongRange,
)

data class EditableHoldingRange(
    val numbers: LongRange,
    val originals: List<LibraryHoldingRange>,
)

fun LibraryPlatformHolding.editableRanges(recentRangeId: Long?): List<EditableHoldingRange> {
    val sorted = ranges.sortedBy { it.numbers.first }
    val groups = mutableListOf<EditableHoldingRange>()
    var start = 0
    while (start < sorted.size) {
        val first = sorted[start]
        var lastNumber = first.numbers.last
        var next = start + 1
        if (first.rangeId != recentRangeId) {
            while (next < sorted.size) {
                val candidate = sorted[next]
                if (candidate.rangeId == recentRangeId || candidate.numbers.first - 1 > lastNumber) break
                lastNumber = maxOf(lastNumber, candidate.numbers.last)
                next++
            }
        }
        groups.add(EditableHoldingRange(first.numbers.first..lastNumber, sorted.subList(start, next)))
        start = next
    }
    return groups
}

fun List<LongRange>.countDistinctOwnedNumbers(): Long = summarizeOwnedRanges().count
