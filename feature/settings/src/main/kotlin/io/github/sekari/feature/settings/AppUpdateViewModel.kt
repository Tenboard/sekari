package io.github.sekari.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.domain.model.AppUpdateCheckResult
import io.github.sekari.domain.usecase.CheckAppUpdateUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject

internal sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState

    data object Checking : AppUpdateUiState

    data class Checked(
        val result: AppUpdateCheckResult,
        val checkedAt: LocalDateTime,
    ) : AppUpdateUiState
}

@HiltViewModel
internal class AppUpdateViewModel @Inject constructor(
    private val checkAppUpdate: CheckAppUpdateUseCase,
) : ViewModel() {
    private val mutableState = MutableStateFlow<AppUpdateUiState>(AppUpdateUiState.Idle)
    val state = mutableState.asStateFlow()

    fun showStartupUpdate(update: StartupUpdate) {
        mutableState.compareAndSet(AppUpdateUiState.Idle, AppUpdateUiState.Checked(update.release, update.checkedAt))
    }

    fun checkForUpdate() {
        viewModelScope.launch {
            if (mutableState.value == AppUpdateUiState.Checking) return@launch
            mutableState.value = AppUpdateUiState.Checking
            val result = checkAppUpdate()
            mutableState.value = AppUpdateUiState.Checked(result, LocalDateTime.now())
        }
    }
}
