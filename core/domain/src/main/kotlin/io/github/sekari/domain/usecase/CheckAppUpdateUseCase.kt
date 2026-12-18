package io.github.sekari.domain.usecase

import io.github.sekari.data.repository.AppUpdateRepository
import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.domain.model.AppUpdateCheckResult

class CheckAppUpdateUseCase(
    private val repository: AppUpdateRepository,
    private val installedVersionCode: Int,
    private val deviceSdk: Int,
) {
    suspend operator fun invoke(): AppUpdateCheckResult =
        when (val result = repository.fetchLatest()) {
            is AppUpdateFetchResult.Failure -> AppUpdateCheckResult.Failure(result)
            is AppUpdateFetchResult.Success -> compare(result.info)
        }

    private fun compare(latest: AppUpdateInfo): AppUpdateCheckResult =
        when {
            latest.versionCode <= installedVersionCode -> AppUpdateCheckResult.UpToDate
            latest.minSdk > deviceSdk -> AppUpdateCheckResult.Incompatible(latest)
            else -> AppUpdateCheckResult.Available(latest)
        }
}
