package io.github.sekari.feature.library.registration

internal sealed interface RegistrationCoverPreview {
    data object None : RegistrationCoverPreview

    data object Loading : RegistrationCoverPreview

    class Ready(
        val url: String,
        val bytes: ByteArray,
    ) : RegistrationCoverPreview

    data object Failed : RegistrationCoverPreview
}
