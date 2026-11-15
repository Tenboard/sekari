package io.github.sekari.data.model

data class SaveRequest(
    val existingEditionId: Long? = null,
    val title: String,
    val kind: String,
    val editionLabel: String,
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
