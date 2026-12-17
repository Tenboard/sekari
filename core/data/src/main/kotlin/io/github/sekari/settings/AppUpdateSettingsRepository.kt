package io.github.sekari.settings

import kotlinx.coroutines.flow.Flow
import java.time.Instant

data class AppUpdateSettings(
    val checkOnLaunch: Boolean = true,
    val lastSuccessfulCheck: Instant? = null,
)

interface AppUpdateSettingsRepository {
    val settings: Flow<AppUpdateSettings>

    suspend fun setCheckOnLaunch(enabled: Boolean)

    suspend fun recordSuccessfulCheck(time: Instant)
}
