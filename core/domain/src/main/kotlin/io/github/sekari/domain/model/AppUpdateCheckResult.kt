package io.github.sekari.domain.model

import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.AppUpdateInfo

sealed interface AppUpdateCheckResult {
    data object UpToDate : AppUpdateCheckResult

    data class Available(
        val info: AppUpdateInfo,
    ) : AppUpdateCheckResult

    data class Incompatible(
        val info: AppUpdateInfo,
    ) : AppUpdateCheckResult

    data class Failure(
        val reason: AppUpdateFetchResult.Failure,
    ) : AppUpdateCheckResult
}
