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
}
