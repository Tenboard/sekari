package io.github.sekari.data.update

sealed interface ApkDownloadState {
    val inProgress: Boolean get() = this is Downloading || this == WaitingForWifi

    data object WaitingForWifi : ApkDownloadState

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
