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
    private val lastCheck = longPreferencesKey("last_successful_launch_check_millis")

    override val settings = context.settingsStore.data.map { preferences ->
        AppUpdateSettings(
            checkOnLaunch = preferences[checkOnLaunch] ?: true,
            lastSuccessfulCheck = preferences[lastCheck]?.let(Instant::ofEpochMilli),
        )
    }

    override suspend fun setCheckOnLaunch(enabled: Boolean) {
        context.settingsStore.edit { it[checkOnLaunch] = enabled }
    }

    override suspend fun recordSuccessfulCheck(time: Instant) {
        context.settingsStore.edit { it[lastCheck] = time.toEpochMilli() }
    }
}
