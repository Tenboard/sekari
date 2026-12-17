package io.github.sekari.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.ApkDownloadRepository
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.settings.AppUpdateSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import javax.inject.Inject

internal data class ApkDownloadUiState(
    val release: AppUpdateInfo,
    val status: ApkDownloadState?,
)

@HiltViewModel
internal class ApkDownloadViewModel @Inject constructor(
    private val repository: ApkDownloadRepository,
    private val settings: AppUpdateSettingsRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow<ApkDownloadUiState?>(null)
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    fun onStartupUpdate(release: AppUpdateInfo) {
        if (mutableState.value != null || job?.isActive == true) return
        job = viewModelScope.launch {
            settings.settings
                .map { if (it.checkOnLaunch && it.autoDownload) it.wifiOnly else null }
                .distinctUntilChanged()
                .catch { error ->
                    if (error !is IOException) throw error
                    emit(null)
                }.transformLatest { wifiOnly ->
                    when {
                        wifiOnly == null -> {
                            emit(null)
                        }

                        repository.verifiedApk(release) != null -> {
                            emit(ApkDownloadState.ReadyToInstall)
                        }

                        else -> {
                            if (!wifiOnly) emit(ApkDownloadState.Downloading(0))
                            emitAll(repository.download(release, wifiOnly))
                        }
                    }
                }.onEach { status ->
                    ensureActive()
                    mutableState.value = if (status == null) {
                        mutableState.value?.copy(status = null)
                    } else {
                        ApkDownloadUiState(release, status)
                    }
                }.first { it?.inProgress != true }
        }
    }

    fun download(release: AppUpdateInfo) {
        val current = mutableState.value
        if (current?.status is ApkDownloadState.Downloading) return
        if (current?.release == release && current.status == ApkDownloadState.ReadyToInstall) return
        job?.cancel()
        mutableState.value = ApkDownloadUiState(release, ApkDownloadState.Downloading(0))
        job = viewModelScope.launch {
            repository.download(release).collect { status ->
                ensureActive()
                mutableState.value = ApkDownloadUiState(release, status)
            }
        }
    }

    suspend fun verifiedApk(release: AppUpdateInfo): File? {
        val current = mutableState.value ?: return null
        if (current.release != release || current.status != ApkDownloadState.ReadyToInstall) return null
        val apk = repository.verifiedApk(release)
        if (mutableState.value !== current) return null
        if (apk == null) mutableState.value = current.copy(status = ApkDownloadState.Failure.VERIFICATION)
        return apk
    }

    fun cancel() {
        val current = mutableState.value ?: return
        if (current.status?.inProgress != true) return
        job?.cancel()
        mutableState.value = current.copy(status = null)
    }

    fun postpone() {
        // 설정이나 캐시를 읽는 동안 '나중에'를 눌러도 뒤늦게 전송하지 않습니다.
        val status = mutableState.value?.status
        if (status == null) job?.cancel()
        if (status == ApkDownloadState.WaitingForWifi) cancel()
    }

    fun discardOtherVersions(available: AppUpdateInfo?) {
        val current = mutableState.value ?: return
        if (current.release != available && current.status !is ApkDownloadState.Downloading) {
            job?.cancel()
            mutableState.value = null
        }
    }
}
