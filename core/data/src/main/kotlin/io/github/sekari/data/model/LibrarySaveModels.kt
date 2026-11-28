package io.github.sekari.data.model

import io.github.sekari.data.EditionUnit
import io.github.sekari.data.metadata.WorkMetadataResult

const val MAX_WORK_TITLE_LENGTH = 500

data class NewWorkRequest(
    val title: String,
    val kind: String,
    val authorDisplay: String? = null,
    val items: List<NewWorkItem> = emptyList(),
    val coverFileName: String? = null,
    val resolvedShortLinkPlatforms: Map<String, Platform> = emptyMap(),
) {
    val canAddToExistingWork: Boolean get() = items.isNotEmpty() && items.all { it.unit != null }
}

data class NewWorkItem(
    val platform: Platform,
    val unit: EditionUnit? = null,
    val rawInput: String = "",
    val metadata: WorkMetadataResult? = null,
    val ranges: List<LongRange> = emptyList(),
    val urlSource: ValueSource? = null,
)

data class WorkInfoEdit(
    val title: WorkFieldEdit<String>? = null,
    val authorDisplay: WorkFieldEdit<String?>? = null,
    val kind: WorkFieldEdit<String>? = null,
    val originalCoverFileName: String? = null,
)

data class FirstHoldingRangeSaved(
    val editionId: Long,
    val rangeId: Long,
)

data class WorkFieldEdit<T>(
    val original: T,
    val updated: T,
)

fun <T> changedWorkField(
    original: T,
    updated: T,
): WorkFieldEdit<T>? = if (original == updated) null else WorkFieldEdit(original, updated)

data class SaveRequest(
    val existingEditionId: Long? = null,
    val title: String,
    val kind: String,
    val url: String,
    val platform: String,
    val rawInput: String,
    val titleCandidate: String? = null,
    val platformSource: String? = null,
    val externalId: String? = null,
    val contributors: String? = null,
    val urlSource: String = ValueSource.USER.name,
)

sealed interface SaveResult {
    data class Saved(
        val editionId: Long,
    ) : SaveResult

    data class Duplicate(
        val editionId: Long,
    ) : SaveResult
}
