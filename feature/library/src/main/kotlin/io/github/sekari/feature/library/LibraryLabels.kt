package io.github.sekari.feature.library

import io.github.sekari.data.model.Platform

internal fun kindLabel(kind: String) =
    when (kind) {
        "COMIC" -> "만화"
        "LIGHT_NOVEL" -> "라이트노벨"
        else -> "작품"
    }

internal fun platformLabel(value: String) = Platform.entries.firstOrNull { it.name == value }?.label ?: "링크"

internal fun List<LongRange>.rangeLabel(unitLabel: String): String =
    joinToString { range ->
        if (range.first == range.last) "${range.first}$unitLabel" else "${range.first}~${range.last}$unitLabel"
    }.ifEmpty { "범위 미입력" }

internal fun platformLinkLabel(
    platform: String,
    linkId: Long,
    showSourceNumber: Boolean,
): String = if (showSourceNumber) "${platformLabel(platform)} · 원본 #$linkId" else platformLabel(platform)

internal data class DisplayedLinkAddress(
    val originalUrl: String?,
    val finalUrl: String?,
)

private data class SourceLinkDescription(
    val platform: String,
    val address: DisplayedLinkAddress?,
    val unit: String?,
    val ranges: List<LongRange>,
)

internal fun <T> List<T>.numberedSourceRows(
    linkId: (T) -> Long,
    platform: (T) -> String,
    address: (T) -> DisplayedLinkAddress?,
    ranges: (T) -> List<LongRange>,
    unit: (T) -> String? = { null },
): Set<T> {
    val matches = groupBy { row ->
        SourceLinkDescription(
            platform = platform(row),
            address = address(row),
            unit = unit(row),
            ranges = ranges(row).sortedWith(compareBy(LongRange::first, LongRange::last)),
        )
    }
    return buildSet {
        for (rows in matches.values) {
            val firstId = linkId(rows.first())
            if (rows.any { linkId(it) != firstId }) addAll(rows)
        }
    }
}

internal fun workIdLabel(workId: Long): String = "작품 #$workId"
