package io.github.sekari.data.update

sealed interface ApkDownloadState {
    data class Downloading(
        val receivedBytes: Long,
    ) : ApkDownloadState

    data object ReadyToInstall : ApkDownloadState

    enum class Failure : ApkDownloadState {
        NETWORK,
        TIMEOUT,
        INVALID_RESPONSE,
        STORAGE,
        VERIFICATION,
    }
}
