package io.github.sekari.feature.library.registration

import android.net.Uri
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.CoverStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
internal class RegistrationViewModel @Inject constructor(
    private val covers: CoverStorage,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private var coverImport: Job? = null
    private var coverRequest = 0
    private val cleanupMutex = Mutex()
    private val savedDraft = saved.get<ArrayList<String>>("registrationDraft")
    private val restoredDraft = savedDraft?.let(::registrationStateFromSavedValues)

    private val _state = MutableStateFlow(restoredDraft ?: RegistrationUiState())
    val state: StateFlow<RegistrationUiState> = _state.asStateFlow()

    private val coverFileName = MutableStateFlow<String?>(saved["selectedCover"])
    val coverFile: StateFlow<File?> =
        coverFileName
            .map { it?.let(covers::fileFor) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, coverFileName.value?.let(covers::fileFor))
    private val _coverLoading = MutableStateFlow(false)
    val coverLoading: StateFlow<Boolean> = _coverLoading.asStateFlow()
    private val _closing = MutableStateFlow(false)
    val closing: StateFlow<Boolean> = _closing.asStateFlow()
    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed.asStateFlow()
    private val _message =
        MutableStateFlow<String?>(if (savedDraft != null && restoredDraft == null) "작성 중인 내용을 복원하지 못했어요. 다시 입력해 주세요." else null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        // Entry removal clears this scope; configuration changes retain the ViewModel.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                _closing.value = true
                coverRequest++
                clearCover()
            }
        }
    }

    fun selectCover(uri: Uri) {
        if (_coverLoading.value || _closing.value || _state.value.inputLocked) return
        val request = ++coverRequest
        _coverLoading.value = true
        coverImport =
            viewModelScope.launch {
                try {
                    val imported = covers.importCover(uri)
                    if (request != coverRequest) {
                        discardCover(imported)
                        return@launch
                    }
                    val previous = coverFileName.value
                    coverFileName.value = imported
                    saved["selectedCover"] = imported
                    discardCover(previous)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    notify("표지를 읽지 못했습니다. 20MB 이하의 다른 이미지를 선택해 주세요.")
                } finally {
                    if (request == coverRequest) _coverLoading.value = false
                }
            }
    }

    fun onAction(action: RegistrationAction) {
        if (_closing.value) return
        val updated =
            if (action == RegistrationAction.RequestClose && (coverFileName.value != null || _coverLoading.value)) {
                _state.value.copy(showDiscardConfirmation = true)
            } else {
                reduceRegistration(_state.value, action)
            }
        val values = updated.toSavedValues()
        if (!registrationDraftFitsSavedState(values)) {
            _message.value = "작성 내용이 너무 길어요. 입력을 줄이거나 불필요한 플랫폼·범위를 삭제해 주세요."
            return
        }
        _state.value = updated
        saved["registrationDraft"] = values
        if (updated.closeRequested) closeRegistration()
    }

    fun closeRegistration() {
        if (_closing.value) return
        _closing.value = true
        // Discard synchronously so process death during cover cleanup cannot restore this draft.
        saved.remove<ArrayList<String>>("registrationDraft")
        coverRequest++
        viewModelScope.launch {
            clearCover()
            currentCoroutineContext().ensureActive()
            _closed.value = true
        }
    }

    private suspend fun clearCover() {
        withContext(NonCancellable) {
            coverImport?.cancelAndJoin()
            cleanupMutex.withLock {
                _coverLoading.value = false
                val previous = coverFileName.value
                coverFileName.value = null
                saved["selectedCover"] = null
                discardCover(previous)
            }
        }
    }

    private suspend fun discardCover(fileName: String?) {
        if (fileName == null) return
        withContext(NonCancellable) {
            try {
                covers.delete(fileName)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Log.w("Sekari", "Temporary cover cleanup failed", error)
            }
        }
    }

    fun notify(value: String) {
        _message.value = value
    }

    fun clearMessage() {
        _message.value = null
    }
}
