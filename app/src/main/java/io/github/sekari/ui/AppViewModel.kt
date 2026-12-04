package io.github.sekari.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.settings.ThemeMode
import io.github.sekari.settings.ThemeSettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import java.util.UUID
import javax.inject.Inject

data class AppMessage(
    val id: UUID,
    val text: String,
)

@HiltViewModel
class AppViewModel @Inject constructor(
    themeSettings: ThemeSettingsRepository,
) : ViewModel() {
    private val _message = MutableStateFlow<AppMessage?>(null)
    val message: StateFlow<AppMessage?> = _message.asStateFlow()

    val theme: StateFlow<ThemeMode> =
        themeSettings.theme
            .catch {
                notify("테마 설정을 읽지 못해 시스템 설정을 사용합니다.")
                emit(ThemeMode.SYSTEM)
            }.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    fun notify(text: String) {
        _message.value = AppMessage(id = UUID.randomUUID(), text = text)
    }

    fun clearMessage(shown: AppMessage) {
        _message.compareAndSet(shown, null)
    }
}
