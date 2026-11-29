package io.github.sekari.feature.library.registration

import java.io.File

internal sealed interface RegistrationCoverPreview {
    data object None : RegistrationCoverPreview

    data object Loading : RegistrationCoverPreview

    class Ready(
        val url: String?,
        val file: File,
    ) : RegistrationCoverPreview

    data object Failed : RegistrationCoverPreview

    fun saveError(
        importing: Boolean,
        selectedFileName: String?,
    ): String? =
        when {
            importing || this == Loading -> "표지를 불러오는 중이에요."
            this is Ready && file.name != selectedFileName -> "표지를 확인하는 중이에요."
            else -> null
        }
}
