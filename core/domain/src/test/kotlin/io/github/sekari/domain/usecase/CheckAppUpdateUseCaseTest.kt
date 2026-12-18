package io.github.sekari.domain.usecase

import io.github.sekari.data.repository.AppUpdateRepository
import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.domain.model.AppUpdateCheckResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class CheckAppUpdateUseCaseTest {
    private val update = AppUpdateInfo(
        versionCode = 10,
        versionName = "0.10.0",
        minSdk = 26,
        releaseDate = LocalDate.of(2026, 12, 16),
        changes = listOf("서재 정렬 개선"),
        apkSizeBytes = 12_345L,
        apkSha256 = "ab".repeat(32),
    )

    @Test
    fun offersHigherVersionCodeWhenDeviceMeetsMinimumSdk() =
        runBlocking {
            val result = checkUpdate(installedVersionCode = 9, deviceSdk = 26)

            assertEquals(AppUpdateCheckResult.Available(update), result)
        }

    @Test
    fun doesNotOfferSameVersionOrDowngradeEvenIfRemoteRequiresHigherSdk() =
        runBlocking {
            for (installed in listOf(10, 11)) {
                val result = checkUpdate(installed, deviceSdk = 26, latest = update.copy(minSdk = 28))

                assertEquals(AppUpdateCheckResult.UpToDate, result)
            }
        }

    @Test
    fun reportsNewerReleaseThatRequiresHigherSdk() =
        runBlocking {
            val latest = update.copy(minSdk = 27)
            val result = checkUpdate(installedVersionCode = 9, deviceSdk = 26, latest = latest)

            assertEquals(AppUpdateCheckResult.Incompatible(latest), result)
        }

    @Test
    fun preservesLookupFailureInsteadOfReportingUpToDate() =
        runBlocking {
            val error = AppUpdateFetchResult.HttpError(404)
            val check = CheckAppUpdateUseCase(AppUpdateRepository { error }, installedVersionCode = 10, deviceSdk = 26)

            assertEquals(AppUpdateCheckResult.Failure(error), check())
        }

    private suspend fun checkUpdate(
        installedVersionCode: Int,
        deviceSdk: Int,
        latest: AppUpdateInfo = update,
    ): AppUpdateCheckResult {
        val repository = AppUpdateRepository { AppUpdateFetchResult.Success(latest) }
        return CheckAppUpdateUseCase(repository, installedVersionCode, deviceSdk)()
    }
}
