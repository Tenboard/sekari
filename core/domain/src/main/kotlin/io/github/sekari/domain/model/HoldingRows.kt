package io.github.sekari.domain.model

enum class HoldingGrouping { PLATFORM, RANGE, INDIVIDUAL }

data class HoldingSource(
    val platform: String,
    val holding: LibraryPlatformHolding,
)

/** Display ranges for this row and the original holdings they came from. Empty ranges denote unnumbered holdings. */
data class HoldingRow(
    val ranges: List<LongRange>,
    val sources: List<HoldingSource>,
    val isRecent: Boolean = false,
)

fun LibraryUnitHoldings.holdingRows(
    grouping: HoldingGrouping,
    recentRangeId: Long? = null,
): Sequence<HoldingRow> {
    val numbered = when (grouping) {
        HoldingGrouping.PLATFORM -> platformRows(numbered = true)

        HoldingGrouping.RANGE -> rangeRows(recentRangeId)

        HoldingGrouping.INDIVIDUAL -> rangeRows(null).flatMap { row ->
            row.ranges.single().reversed().asSequence().map { number ->
                row.copy(ranges = listOf(number..number))
            }
        }
    }
    return numbered + platformRows(numbered = false)
}

private fun LibraryUnitHoldings.platformRows(numbered: Boolean): Sequence<HoldingRow> =
    sequence {
        for ((platform, holdings) in holdingsByPlatform) {
            val matching = holdings.filter { it.ranges.isNotEmpty() == numbered }
            if (matching.isNotEmpty()) {
                yield(
                    HoldingRow(
                        ranges = matching
                            .flatMap { holding -> holding.editableRanges(recentRangeId = null) }
                            .map(EditableHoldingRange::numbers)
                            .sortedBy { it.first },
                        sources = matching.map { HoldingSource(platform, it) },
                    ),
                )
            }
        }
    }

private class HoldingBoundary {
    val entering = mutableListOf<HoldingSource>()
    val leaving = mutableListOf<HoldingSource>()
}

private fun LibraryUnitHoldings.rangeRows(recentRangeId: Long?): Sequence<HoldingRow> =
    sequence {
        val boundaries = sortedMapOf<Long, HoldingBoundary>(reverseOrder())
        var recentNumbers: LongRange? = null
        for ((platform, holdings) in holdingsByPlatform) {
            for (holding in holdings) {
                val source = HoldingSource(platform, holding)
                if (recentRangeId != null && recentNumbers == null) {
                    recentNumbers = holding.ranges.find { it.rangeId == recentRangeId }?.numbers
                }
                for (group in holding.editableRanges(null)) {
                    val range = group.numbers
                    // Descending boundaries avoid incrementing a range ending at Long.MAX_VALUE.
                    boundaries.getOrPut(range.last, ::HoldingBoundary).entering.add(source)
                    boundaries.getOrPut(range.first - 1, ::HoldingBoundary).leaving.add(source)
                }
            }
        }
        recentNumbers?.let { recent ->
            boundaries.getOrPut(recent.last, ::HoldingBoundary)
            boundaries.getOrPut(recent.first - 1, ::HoldingBoundary)
        }

        val active = sortedMapOf<Long, HoldingSource>()
        for ((upper, below) in boundaries.entries.asSequence().zipWithNext()) {
            for (source in upper.value.leaving) active.remove(source.holding.linkId)
            for (source in upper.value.entering) active[source.holding.linkId] = source
            if (active.isNotEmpty()) {
                val numbers = (below.key + 1)..upper.key
                yield(HoldingRow(listOf(numbers), active.values.toList(), isRecent = recentNumbers?.contains(upper.key) == true))
            }
        }
    }
