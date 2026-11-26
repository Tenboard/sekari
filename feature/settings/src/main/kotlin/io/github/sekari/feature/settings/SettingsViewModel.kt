package io.github.sekari.feature.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.model.Platform
import io.github.sekari.settings.ThemeMode
import io.github.sekari.settings.ThemeSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
internal class SettingsViewModel @Inject constructor(
    private val themeSettings: ThemeSettingsRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _platformPriority = MutableStateFlow(restorePlatformPriority())
    val platformPriority: StateFlow<PlatformPriorityUiState> = _platformPriority.asStateFlow()

    val theme: StateFlow<ThemeMode> =
        themeSettings.theme
            .catch { emit(ThemeMode.SYSTEM) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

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

    fun clearMessage() {
        _message.value = null
    }

    fun setPlatformPriorityEnabled(enabled: Boolean) {
        updatePlatformPriority(_platformPriority.value.copy(enabled = enabled))
    }

    fun setPlatformPriorityOrder(platforms: List<Platform>) {
        updatePlatformPriority(_platformPriority.value.copy(platforms = platforms))
    }

    private fun updatePlatformPriority(state: PlatformPriorityUiState) {
        savedStateHandle["platform_priority_enabled"] = state.enabled
        savedStateHandle["platform_priority_order"] = ArrayList(state.platforms.map(Platform::name))
        _platformPriority.value = state
    }

    private fun restorePlatformPriority(): PlatformPriorityUiState {
        val default = PlatformPriorityUiState()
        val savedOrder = savedStateHandle.get<ArrayList<String>>("platform_priority_order").orEmpty()
        val restoredOrder = savedOrder.mapNotNull { name -> default.platforms.find { it.name == name } }
        return PlatformPriorityUiState(
            enabled = savedStateHandle["platform_priority_enabled"] ?: false,
            platforms = (restoredOrder + default.platforms).distinct(),
        )
    }
}
