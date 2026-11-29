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
): String = "${platformLabel(platform)} · 원본 #$linkId"

internal fun workIdLabel(workId: Long): String = "작품 #$workId"
