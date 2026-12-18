package io.github.sekari.data.update

sealed interface AppUpdateFetchResult {
    data class Success(
        val info: AppUpdateInfo,
    ) : AppUpdateFetchResult

    sealed interface Failure : AppUpdateFetchResult

    data class HttpError(
        val statusCode: Int,
    ) : Failure

    data object NetworkError : Failure

    data object Timeout : Failure

    data object InvalidResponse : Failure
}
