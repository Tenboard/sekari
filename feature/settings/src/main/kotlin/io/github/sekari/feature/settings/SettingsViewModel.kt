package io.github.sekari.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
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
) : ViewModel() {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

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
}
