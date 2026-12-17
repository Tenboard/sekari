package io.github.sekari.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.ApkDownloadRepository
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class ApkDownloadUiState(
    val release: AppUpdateInfo,
    val status: ApkDownloadState?,
)

@HiltViewModel
internal class ApkDownloadViewModel @Inject constructor(
    private val repository: ApkDownloadRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow<ApkDownloadUiState?>(null)
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    fun download(release: AppUpdateInfo) {
        val current = mutableState.value
        if (current?.status is ApkDownloadState.Downloading) return
        if (current?.release == release && current.status == ApkDownloadState.Downloaded) return
        mutableState.value = ApkDownloadUiState(release, ApkDownloadState.Downloading(0))
        job = viewModelScope.launch {
            repository.download(release).collect { status ->
                ensureActive()
                mutableState.value = ApkDownloadUiState(release, status)
            }
        }
    }

    fun cancel() {
        val current = mutableState.value ?: return
        if (current.status !is ApkDownloadState.Downloading) return
        job?.cancel()
        mutableState.value = current.copy(status = null)
    }

    fun discardOtherVersions(available: AppUpdateInfo?) {
        val current = mutableState.value ?: return
        if (current.release != available && current.status !is ApkDownloadState.Downloading) {
            mutableState.value = null
        }
    }
}
