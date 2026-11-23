package io.github.sekari.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HoldingGroupingSettingsRepository @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val store = context.settingsStore
    private val key = stringPreferencesKey("holding_grouping")

    val groupingName: Flow<String?> = store.data.map { it[key] }

    suspend fun setGroupingName(name: String?) {
        store.edit { preferences ->
            if (name == null) preferences.remove(key) else preferences[key] = name
        }
    }
}
