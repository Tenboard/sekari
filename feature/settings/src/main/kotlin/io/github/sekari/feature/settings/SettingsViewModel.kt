package io.github.sekari.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.model.Platform
import io.github.sekari.settings.AppUpdateSetting
import io.github.sekari.settings.AppUpdateSettings
import io.github.sekari.settings.AppUpdateSettingsRepository
import io.github.sekari.settings.HistorySettingsRepository
import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.settings.PlatformPrioritySettingsRepository
import io.github.sekari.settings.ThemeMode
import io.github.sekari.settings.ThemeSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
internal class SettingsViewModel @Inject constructor(
    private val themeSettings: ThemeSettingsRepository,
    private val prioritySettings: PlatformPrioritySettingsRepository,
    private val historySettings: HistorySettingsRepository,
    private val updateSettings: AppUpdateSettingsRepository,
) : ViewModel() {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _platformPriority = MutableStateFlow(PlatformPriorityUiState())
    val platformPriority: StateFlow<PlatformPriorityUiState> = _platformPriority.asStateFlow()

    private data class PendingWrite(
        val id: Long,
        val settings: PlatformPrioritySettings,
    )

    private val pendingWrites = Channel<PendingWrite>(Channel.CONFLATED)
    private var latestWriteId = 0L
    private var savedSettings = PlatformPrioritySettings()

    val theme: StateFlow<ThemeMode> =
        themeSettings.theme
            .catch { emit(ThemeMode.SYSTEM) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    init {
        loadPlatformPriority()
        viewModelScope.launch {
            for (write in pendingWrites) {
                try {
                    prioritySettings.save(write.settings)
                    savedSettings = write.settings
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    if (write.id == latestWriteId) {
                        _platformPriority.value = PlatformPriorityUiState(settings = savedSettings, isLoading = false)
                        _message.value = "플랫폼 설정을 저장하지 못했습니다. 다시 시도해 주세요."
                    }
                }
            }
        }
    }

    val deleteHistoryWithWork: StateFlow<Boolean?> = historySettings.deleteHistoryWithWork
        .catch { _message.value = "기록 설정을 불러오지 못했어요. 설정을 다시 열어 주세요." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), null)

    val updatePreferences: StateFlow<AppUpdateSettings?> = updateSettings.settings
        .catch { error ->
            if (error !is IOException) throw error
            _message.value = "업데이트 설정을 불러오지 못했어요. 설정을 다시 열어 주세요."
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), null)

    fun setUpdatePreference(
        setting: AppUpdateSetting,
        enabled: Boolean,
    ) {
        viewModelScope.launch {
            try {
                updateSettings.setEnabled(setting, enabled)
            } catch (_: IOException) {
                _message.value = "업데이트 설정을 저장하지 못했어요. 다시 시도해 주세요."
            }
        }
    }

    fun setDeleteHistoryWithWork(enabled: Boolean) {
        viewModelScope.launch {
            try {
                historySettings.setDeleteHistoryWithWork(enabled)
            } catch (error: IOException) {
                _message.value = "기록 설정을 저장하지 못했어요. 다시 시도해 주세요."
            }
        }
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch {
            try {
                themeSettings.setTheme(mode)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _message.value = "테마 설정을 저장하지 못했습니다. 다시 시도해 주세요."
            }
        }
    }

    fun consumeMessage(): String? = _message.getAndUpdate { null }

    fun setPlatformPriorityEnabled(enabled: Boolean) {
        updatePlatformPriority(_platformPriority.value.settings.copy(enabled = enabled))
    }

    fun setPlatformPriorityOrder(platforms: List<Platform>) {
        updatePlatformPriority(_platformPriority.value.settings.copy(platforms = platforms.toList()))
    }

    private fun updatePlatformPriority(settings: PlatformPrioritySettings) {
        val state = _platformPriority.value
        if (state.isLoading || state.loadError != null || state.settings == settings) return
        _platformPriority.value = state.copy(settings = settings)
        pendingWrites.trySend(PendingWrite(++latestWriteId, settings))
    }

    fun retryPlatformPriority() {
        if (_platformPriority.value.loadError != null) loadPlatformPriority()
    }

    private fun loadPlatformPriority() {
        _platformPriority.value = PlatformPriorityUiState()
        viewModelScope.launch {
            try {
                savedSettings = prioritySettings.settings.first()
                _platformPriority.value = PlatformPriorityUiState(settings = savedSettings, isLoading = false)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _platformPriority.value = PlatformPriorityUiState(
                    isLoading = false,
                    loadError = "플랫폼 설정을 불러오지 못했습니다.",
                )
            }
        }
    }

    override fun onCleared() {
        pendingWrites.close()
    }
}
