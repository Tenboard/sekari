package io.github.sekari.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import javax.inject.Inject

internal class HistorySettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : HistorySettingsRepository {
    private val key = booleanPreferencesKey("delete_history_with_work")

    override val deleteHistoryWithWork = context.settingsStore.data.map { it[key] ?: false }

    override suspend fun setDeleteHistoryWithWork(enabled: Boolean) {
        context.settingsStore.edit { it[key] = enabled }
    }
}
