package io.github.sekari.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.domain.model.AppUpdateCheckResult
import io.github.sekari.domain.usecase.CheckStartupUpdateUseCase
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject

internal data class StartupUpdate(
    val release: AppUpdateCheckResult.Available,
    val checkedAt: LocalDateTime,
    val showDialog: Boolean = true,
)

@HiltViewModel
internal class StartupUpdateViewModel @Inject constructor(
    private val checkStartupUpdate: CheckStartupUpdateUseCase,
) : ViewModel() {
    private val mutableUpdate = MutableStateFlow<StartupUpdate?>(null)
    val update = mutableUpdate.asStateFlow()

    // Activity가 재생성되거나 서재에 돌아와도 이 작업은 한 번만 시작됩니다.
    private val lookup = viewModelScope.launch(start = CoroutineStart.LAZY) {
        val release = checkStartupUpdate() ?: return@launch
        ensureActive()
        mutableUpdate.value = StartupUpdate(release, LocalDateTime.now())
    }

    fun onLibraryVisibilityChanged(eligible: Boolean) {
        if (eligible) {
            lookup.start()
        } else {
            lookup.cancel()
            if (mutableUpdate.value?.showDialog == true) dismiss()
        }
    }

    fun requestDetails() {
        mutableUpdate.value = mutableUpdate.value?.copy(showDialog = false)
    }

    fun dismiss() {
        mutableUpdate.value = null
    }
}
