package io.github.sekari.data.update

sealed interface ApkDownloadState {
    data class Downloading(
        val receivedBytes: Long,
    ) : ApkDownloadState

    // 전송이 끝난 파일입니다. 설치 전 별도 검증이 필요합니다.
    data object Downloaded : ApkDownloadState

    enum class Failure : ApkDownloadState {
        NETWORK,
        TIMEOUT,
        INVALID_RESPONSE,
        STORAGE,
    }
}
