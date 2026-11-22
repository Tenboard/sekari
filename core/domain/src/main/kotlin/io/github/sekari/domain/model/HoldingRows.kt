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
)

fun LibraryUnitHoldings.holdingRows(grouping: HoldingGrouping): Sequence<HoldingRow> {
    val numbered = when (grouping) {
        HoldingGrouping.PLATFORM -> platformRows(numbered = true)

        HoldingGrouping.RANGE -> rangeRows()

        HoldingGrouping.INDIVIDUAL -> rangeRows().flatMap { row ->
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
                        ranges = matching.flatMap { it.ranges }.sortedBy { it.first },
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

private fun LibraryUnitHoldings.rangeRows(): Sequence<HoldingRow> =
    sequence {
        val boundaries = sortedMapOf<Long, HoldingBoundary>(reverseOrder())
        for ((platform, holdings) in holdingsByPlatform) {
            for (holding in holdings) {
                val source = HoldingSource(platform, holding)
                for (range in holding.ranges.mergedRanges()) {
                    // Descending boundaries avoid incrementing a range ending at Long.MAX_VALUE.
                    boundaries.getOrPut(range.last, ::HoldingBoundary).entering.add(source)
                    boundaries.getOrPut(range.first - 1, ::HoldingBoundary).leaving.add(source)
                }
            }
        }

        val active = sortedMapOf<Long, HoldingSource>()
        for ((upper, below) in boundaries.entries.asSequence().zipWithNext()) {
            for (source in upper.value.leaving) active.remove(source.holding.linkId)
            for (source in upper.value.entering) active[source.holding.linkId] = source
            if (active.isNotEmpty()) {
                yield(HoldingRow(listOf((below.key + 1)..upper.key), active.values.toList()))
            }
        }
    }

private fun List<LongRange>.mergedRanges(): List<LongRange> {
    val merged = mutableListOf<LongRange>()
    for (range in sortedBy { it.first }) {
        val previous = merged.lastOrNull()
        if (previous == null || previous.last < range.first - 1) {
            merged.add(range)
        } else if (previous.last < range.last) {
            merged[merged.lastIndex] = previous.first..range.last
        }
    }
    return merged
}
