package io.github.sekari.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import javax.inject.Inject

internal class PlatformPrioritySettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : PlatformPrioritySettingsRepository {
    private val enabledKey = booleanPreferencesKey("platform_priority_enabled")
    private val orderKey = stringPreferencesKey("platform_priority_order")

    override val settings = context.settingsStore.data.map { preferences ->
        val savedOrder = preferences[orderKey].orEmpty().split(',').mapNotNull { name ->
            PlatformPrioritySettings.DEFAULT_ORDER.find { it.name == name }
        }
        PlatformPrioritySettings(
            enabled = preferences[enabledKey] ?: false,
            platforms = (savedOrder + PlatformPrioritySettings.DEFAULT_ORDER).distinct(),
        )
    }

    override suspend fun save(settings: PlatformPrioritySettings) {
        context.settingsStore.edit { preferences ->
            preferences[enabledKey] = settings.enabled
            preferences[orderKey] = settings.platforms.joinToString(",") { it.name }
        }
    }
}
