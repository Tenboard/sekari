package io.github.sekari.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.settings.ThemeMode
import io.github.sekari.settings.ThemeSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    themeSettings: ThemeSettings,
) : ViewModel() {
    var message by mutableStateOf<String?>(null)
        private set

    val theme =
        themeSettings.theme
            .catch {
                message = "테마 설정을 읽지 못해 시스템 설정을 사용합니다."
                emit(ThemeMode.SYSTEM)
            }.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    fun notify(value: String) {
        message = value
    }

    fun clearMessage() {
        message = null
    }
}
