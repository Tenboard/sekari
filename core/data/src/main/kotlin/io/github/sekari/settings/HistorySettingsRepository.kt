package io.github.sekari.settings

import kotlinx.coroutines.flow.Flow

interface HistorySettingsRepository {
    val deleteHistoryWithWork: Flow<Boolean>

    suspend fun setDeleteHistoryWithWork(enabled: Boolean)
}
