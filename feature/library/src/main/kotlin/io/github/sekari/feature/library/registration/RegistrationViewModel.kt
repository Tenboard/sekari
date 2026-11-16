package io.github.sekari.feature.library.registration

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    var state by mutableStateOf(restoredDraft ?: RegistrationUiState())
        private set

    var coverFileName by mutableStateOf<String?>(saved["selectedCover"])
        private set
    val coverFile: File?
        get() = coverFileName?.let(covers::fileFor)
    var coverLoading by mutableStateOf(false)
        private set
    var closing by mutableStateOf(false)
        private set
    var closed by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(if (savedDraft != null && restoredDraft == null) "작성 중인 내용을 복원하지 못했어요. 다시 입력해 주세요." else null)
        private set

    init {
        // Entry removal clears this scope; configuration changes retain the ViewModel.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                closing = true
                coverRequest++
                clearCover()
            }
        }
    }

    fun selectCover(uri: Uri) {
        if (coverLoading || closing || state.inputLocked) return
        val request = ++coverRequest
        coverLoading = true
        coverImport =
            viewModelScope.launch {
                try {
                    val imported = covers.importCover(uri)
                    if (request != coverRequest) {
                        discardCover(imported)
                        return@launch
                    }
                    val previous = coverFileName
                    coverFileName = imported
                    saved["selectedCover"] = imported
                    discardCover(previous)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    notify("표지를 읽지 못했습니다. 20MB 이하의 다른 이미지를 선택해 주세요.")
                } finally {
                    if (request == coverRequest) coverLoading = false
                }
            }
    }

    fun onAction(action: RegistrationAction) {
        if (closing) return
        val updated =
            if (action == RegistrationAction.RequestClose && (coverFileName != null || coverLoading)) {
                state.copy(showDiscardConfirmation = true)
            } else {
                reduceRegistration(state, action)
            }
        val values = updated.toSavedValues()
        if (!registrationDraftFitsSavedState(values)) {
            message = "작성 내용이 너무 길어요. 입력을 줄이거나 불필요한 플랫폼·범위를 삭제해 주세요."
            return
        }
        state = updated
        saved["registrationDraft"] = values
        if (state.closeRequested) closeRegistration()
    }

    fun closeRegistration() {
        if (closing) return
        closing = true
        // Discard synchronously so process death during cover cleanup cannot restore this draft.
        saved.remove<ArrayList<String>>("registrationDraft")
        coverRequest++
        viewModelScope.launch {
            clearCover()
            currentCoroutineContext().ensureActive()
            closed = true
        }
    }

    private suspend fun clearCover() {
        withContext(NonCancellable) {
            coverImport?.cancelAndJoin()
            cleanupMutex.withLock {
                coverLoading = false
                val previous = coverFileName
                coverFileName = null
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
        message = value
    }

    fun clearMessage() {
        message = null
    }
}
