package io.github.sekari.feature.library.registration

import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.feature.library.kindLabel
import io.github.sekari.feature.library.workIdLabel

internal data class RegistrationWorkLabels(
    val title: String,
    val subtitle: String,
    val holdings: List<String>,
)

internal fun List<WorkDetailRecord>.registrationLabelsByWorkId(
    holdingLabels: (WorkDetailRecord) -> List<String> = { emptyList() },
): Map<Long, RegistrationWorkLabels> {
    val labelsById = associate { record ->
        val work = record.work
        val author = work.authorDisplay
            .orEmpty()
            .trim()
            .ifBlank { "작가 미상" }
        work.id to RegistrationWorkLabels(
            title = work.title,
            subtitle = "$author · ${kindLabel(work.kind)}",
            holdings = holdingLabels(record),
        )
    }
    // Cover thumbnails are decorative for TalkBack. Each row needs distinguishable text.
    val counts = labelsById.values.groupingBy { it }.eachCount()
    return labelsById.mapValues { (id, labels) ->
        if (counts.getValue(labels) > 1) labels.copy(subtitle = "${labels.subtitle} · ${workIdLabel(id)}") else labels
    }
}
