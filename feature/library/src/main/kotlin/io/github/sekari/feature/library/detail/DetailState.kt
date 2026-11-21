package io.github.sekari.feature.library.detail

import io.github.sekari.domain.model.LibraryWorkDetail

internal sealed interface DetailState {
    data object Loading : DetailState

    data class Ready(
        val detail: LibraryWorkDetail,
    ) : DetailState

    data object Missing : DetailState

    data object Error : DetailState
}
