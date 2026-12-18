package io.github.sekari.domain.usecase

import io.github.sekari.data.repository.AppUpdateRepository
import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.domain.model.AppUpdateCheckResult
import io.github.sekari.settings.AppUpdateSetting
import io.github.sekari.settings.AppUpdateSettings
import io.github.sekari.settings.AppUpdateSettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

class CheckStartupUpdateUseCaseTest {
    private val release = AppUpdateInfo(
        versionCode = 2,
        versionName = "0.2.0",
        minSdk = 26,
        releaseDate = LocalDate.of(2026, 12, 17),
        changes = listOf("서재 정렬 개선"),
        apkSizeBytes = 12_000_000,
        apkSha256 = "ab".repeat(32),
    )
    private val now = Instant.parse("2026-12-16T20:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val preferences = MutableStateFlow(AppUpdateSettings())
    private var readFails = false
    private var writeFails = false
    private val settings = object : AppUpdateSettingsRepository {
        override val settings = flow {
            if (readFails) throw IOException()
            emit(preferences.value)
        }

        override suspend fun setEnabled(
            setting: AppUpdateSetting,
            enabled: Boolean,
        ) {
            assertEquals(AppUpdateSetting.CHECK_ON_LAUNCH, setting)
            preferences.value = preferences.value.copy(checkOnLaunch = enabled)
        }

        override suspend fun recordSuccessfulCheck(time: Instant) {
            if (writeFails) throw IOException()
            preferences.value = preferences.value.copy(lastSuccessfulCheck = time)
        }
    }
    private var calls = 0
    private var response: AppUpdateFetchResult = AppUpdateFetchResult.Success(release)
    private val repository = AppUpdateRepository {
        calls++
        response
    }
    private val manual = CheckAppUpdateUseCase(repository, installedVersionCode = 1, deviceSdk = 26)
    private val check = CheckStartupUpdateUseCase(settings, manual)

    @Test
    fun disabledOrUnreadablePreferencesSkipNetworkAndAllowManualChecks() =
        runBlocking {
            readFails = true
            assertNull(check(clock))
            readFails = false
            settings.setEnabled(AppUpdateSetting.CHECK_ON_LAUNCH, false)
            assertNull(check(clock))
            assertEquals(0, calls)
            assertEquals(AppUpdateCheckResult.Available(release), manual())
            assertNull(preferences.value.lastSuccessfulCheck)
        }

    @Test
    fun availableReleaseIsReportedAgainExactlyAfterTheInterval() =
        runBlocking {
            assertEquals(AppUpdateCheckResult.Available(release), check(clock))
            assertEquals(now, preferences.value.lastSuccessfulCheck)
            val next = now.plusMillis(24.hours.inWholeMilliseconds)
            assertNull(check(Clock.fixed(next.minusMillis(1.milliseconds.inWholeMilliseconds), ZoneOffset.UTC)))
            assertEquals(1, calls)
            assertEquals(AppUpdateCheckResult.Available(release), manual())
            assertEquals(AppUpdateCheckResult.Available(release), check(Clock.fixed(next, ZoneOffset.UTC)))
            assertEquals(3, calls)
        }

    @Test
    fun clockRollbackCannotBlockUpdates() =
        runBlocking {
            settings.recordSuccessfulCheck(now.plusSeconds(1.hours.inWholeSeconds))
            assertEquals(AppUpdateCheckResult.Available(release), check(clock))
            assertEquals(now, preferences.value.lastSuccessfulCheck)
        }

    @Test
    fun failureDoesNotRetryOrDelayTheNextLaunch() =
        runBlocking {
            response = AppUpdateFetchResult.Timeout
            assertNull(check(clock))
            assertEquals(1, calls)
            assertNull(preferences.value.lastSuccessfulCheck)
            response = AppUpdateFetchResult.Success(release)
            assertEquals(AppUpdateCheckResult.Available(release), check(clock))
            assertEquals(2, calls)
        }

    @Test
    fun currentAndIncompatibleVersionsAreSilentSuccessfulChecks() =
        runBlocking {
            for (info in listOf(release.copy(versionCode = 1), release.copy(minSdk = 27))) {
                preferences.value = AppUpdateSettings()
                response = AppUpdateFetchResult.Success(info)
                assertNull(check(clock))
                assertEquals(now, preferences.value.lastSuccessfulCheck)
                assertNull(check(clock))
            }
            assertEquals(2, calls)
        }

    @Test
    fun timestampWriteFailureKeepsTheAvailableRelease() =
        runBlocking {
            writeFails = true
            assertEquals(AppUpdateCheckResult.Available(release), check(clock))
            assertNull(preferences.value.lastSuccessfulCheck)
        }
}
