package io.github.sekari.settings

import kotlinx.coroutines.flow.Flow
import java.time.Instant

data class AppUpdateSettings(
    val checkOnLaunch: Boolean = true,
    val lastSuccessfulCheck: Instant? = null,
    val autoDownload: Boolean = false,
    val wifiOnly: Boolean = true,
)

enum class AppUpdateSetting {
    CHECK_ON_LAUNCH,
    AUTO_DOWNLOAD,
    WIFI_ONLY,
}

interface AppUpdateSettingsRepository {
    val settings: Flow<AppUpdateSettings>

    suspend fun setEnabled(
        setting: AppUpdateSetting,
        enabled: Boolean,
    )

    suspend fun recordSuccessfulCheck(time: Instant)
}
