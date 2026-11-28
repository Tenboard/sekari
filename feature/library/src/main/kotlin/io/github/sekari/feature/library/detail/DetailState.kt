package io.github.sekari.feature.library.detail

import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.settings.PlatformPrioritySettings

internal sealed interface DetailState {
    data object Loading : DetailState

    data class Ready(
        val detail: LibraryWorkDetail,
        val platformPriority: PlatformPrioritySettings = PlatformPrioritySettings(),
    ) : DetailState

    data object Missing : DetailState

    data object Error : DetailState
}

internal enum class DetailEdit { WORK_INFO, ADD_RANGE, EDIT_RANGE, PLATFORM, EDIT_LINK }

internal sealed interface DetailSaveState {
    data object Idle : DetailSaveState

    data class Saving(
        val edit: DetailEdit,
    ) : DetailSaveState

    data class Saved(
        val edit: DetailEdit,
        val selectedEditionId: Long? = null,
    ) : DetailSaveState

    data class Failed(
        val edit: DetailEdit,
        val message: String,
    ) : DetailSaveState
}
