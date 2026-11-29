package io.github.sekari.domain.model

class OwnedRangeSummary internal constructor(
    val ranges: List<LongRange>,
) {
    val count: Long = ranges.sumOf { it.last - it.first + 1 }
}

/** Summarizes 1-based, inclusive holding ranges without filling gaps between them. */
fun List<LongRange>.summarizeOwnedRanges(): OwnedRangeSummary {
    val merged = mutableListOf<LongRange>()
    for (range in sortedBy(LongRange::first)) {
        val previous = merged.lastOrNull()
        if (previous == null || range.first - 1 > previous.last) {
            merged.add(range)
        } else if (range.last > previous.last) {
            merged[merged.lastIndex] = previous.first..range.last
        }
    }
    return OwnedRangeSummary(merged)
}
