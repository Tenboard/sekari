package io.github.sekari.feature.library.registration

import io.github.sekari.data.Work
import io.github.sekari.data.model.Platform
import io.github.sekari.data.validation.MAX_SHARE_LENGTH

internal fun workInfoDraftAtSavedLimit(
    work: Work,
    sourceUrl: String,
): RegistrationUiState {
    val paddedItems = (3L..7L).map { id ->
        RegistrationItem(
            id,
            Platform.NAVER_SERIES,
            "https://series.naver.com/comic/detail.series?productNo=99$id&padding=" + "a".repeat(15_000),
        )
    }
    val initial = RegistrationUiState(
        items = listOf(RegistrationItem(1, Platform.NAVER_SERIES, sourceUrl, ranges = listOf(RegistrationRange(2)))) + paddedItems,
        nextId = 8,
    )
    val applied = reduceRegistration(initial, RegistrationAction.ApplyWorkInfo(1, sourceUrl, work))
    val lastItem = applied.items.last()
    val prefix = lastItem.rawLink.substringBeforeLast('=') + "="

    fun padded(length: Int): RegistrationUiState {
        val paddedItem = lastItem.copy(rawLink = prefix + "a".repeat(length))
        return applied.copy(items = applied.items.dropLast(1) + paddedItem)
    }

    var minimum = 0
    var maximum = MAX_SHARE_LENGTH - prefix.length
    while (minimum < maximum) {
        val middle = (minimum + maximum + 1) / 2
        if (registrationDraftFitsSavedState(padded(middle).toSavedValues())) minimum = middle else maximum = middle - 1
    }
    return padded(minimum)
}
