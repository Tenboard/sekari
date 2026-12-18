package io.github.sekari.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject

internal class AppUpdateSettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : AppUpdateSettingsRepository {
    private val checkOnLaunch = booleanPreferencesKey("check_updates_on_launch")
    private val autoDownload = booleanPreferencesKey("auto_download_updates")
    private val wifiOnly = booleanPreferencesKey("auto_download_updates_wifi_only")
    private val lastCheck = longPreferencesKey("last_successful_launch_check_millis")

    override val settings = context.settingsStore.data.map { preferences ->
        AppUpdateSettings(
            checkOnLaunch = preferences[checkOnLaunch] ?: true,
            lastSuccessfulCheck = preferences[lastCheck]?.let(Instant::ofEpochMilli),
            autoDownload = preferences[autoDownload] ?: false,
            wifiOnly = preferences[wifiOnly] ?: true,
        )
    }

    override suspend fun setEnabled(
        setting: AppUpdateSetting,
        enabled: Boolean,
    ) {
        val key = when (setting) {
            AppUpdateSetting.CHECK_ON_LAUNCH -> checkOnLaunch
            AppUpdateSetting.AUTO_DOWNLOAD -> autoDownload
            AppUpdateSetting.WIFI_ONLY -> wifiOnly
        }
        context.settingsStore.edit { it[key] = enabled }
    }

    override suspend fun recordSuccessfulCheck(time: Instant) {
        context.settingsStore.edit { it[lastCheck] = time.toEpochMilli() }
    }
}
