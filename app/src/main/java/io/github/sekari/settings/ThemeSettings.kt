package io.github.sekari.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsStore by preferencesDataStore("settings")

enum class ThemeMode(
    val label: String,
) {
    SYSTEM("시스템 설정"),
    LIGHT("라이트"),
    DARK("다크"),
}

@Singleton
class ThemeSettings
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val themeKey = stringPreferencesKey("theme")
        val theme =
            context.settingsStore.data.map { preferences ->
                ThemeMode.entries.firstOrNull { it.name == preferences[themeKey] } ?: ThemeMode.SYSTEM
            }

        suspend fun setTheme(theme: ThemeMode) {
            context.settingsStore.edit { it[themeKey] = theme.name }
        }
    }
