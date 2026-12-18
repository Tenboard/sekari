package io.github.sekari.domain.usecase

import io.github.sekari.domain.model.AppUpdateCheckResult
import io.github.sekari.settings.AppUpdateSettingsRepository
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import kotlin.time.Duration.Companion.hours

private val checkInterval = 24.hours

class CheckStartupUpdateUseCase @Inject constructor(
    private val settings: AppUpdateSettingsRepository,
    private val checkAppUpdate: CheckAppUpdateUseCase,
) {
    suspend operator fun invoke(clock: Clock = Clock.systemUTC()): AppUpdateCheckResult.Available? {
        val preferences = try {
            settings.settings.first()
        } catch (_: IOException) {
            // 설정을 읽지 못하면 자동 확인을 허용한 것으로 간주하지 않습니다.
            return null
        }
        if (!preferences.checkOnLaunch) return null
        val lastCheck = preferences.lastSuccessfulCheck
        val now = clock.instant()
        if (lastCheck != null && now >= lastCheck && now < lastCheck.plusSeconds(checkInterval.inWholeSeconds)) return null

        val result = checkAppUpdate()
        if (result is AppUpdateCheckResult.Failure) return null
        try {
            settings.recordSuccessfulCheck(clock.instant())
        } catch (_: IOException) {
            // 확인 시각 저장에 실패해도 이미 받은 새 버전은 안내합니다.
        }
        return result as? AppUpdateCheckResult.Available
    }
}
