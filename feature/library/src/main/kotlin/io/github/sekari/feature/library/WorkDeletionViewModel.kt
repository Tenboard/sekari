package io.github.sekari.feature.library

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.WorkDeletionRepository
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.settings.HistorySettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

internal sealed interface WorkDeletionState {
    data object Idle : WorkDeletionState

    data class Confirming(
        val targets: List<LibraryCardSummary>,
        val deleteHistory: Boolean? = null,
        val deleting: Boolean = false,
        val failed: Boolean = false,
    ) : WorkDeletionState

    data class Deleted(
        val count: Int,
    ) : WorkDeletionState
}

@HiltViewModel
internal class WorkDeletionViewModel @Inject constructor(
    private val repository: WorkDeletionRepository,
    private val historySettings: HistorySettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<WorkDeletionState>(WorkDeletionState.Idle)
    val state: StateFlow<WorkDeletionState> = _state.asStateFlow()

    private var loadPolicy: Job? = null

    fun request(targets: List<LibraryCardSummary>) {
        val request = WorkDeletionState.Confirming(targets)
        if (targets.isEmpty() || !_state.compareAndSet(WorkDeletionState.Idle, request)) return
        loadPolicy = viewModelScope.launch {
            val loaded = try {
                request.copy(deleteHistory = historySettings.deleteHistoryWithWork.first())
            } catch (error: IOException) {
                Log.w("WorkDeletion", "기록 설정을 불러오지 못했습니다.", error)
                request.copy(failed = true)
            }
            _state.compareAndSet(request, loaded)
        }
    }

    fun dismiss() {
        val current = _state.value as? WorkDeletionState.Confirming ?: return
        if (!current.deleting && _state.compareAndSet(current, WorkDeletionState.Idle)) loadPolicy?.cancel()
    }

    fun confirm() {
        val current = _state.value as? WorkDeletionState.Confirming ?: return
        val deleteHistory = current.deleteHistory ?: return
        if (current.deleting || !_state.compareAndSet(current, current.copy(deleting = true, failed = false))) return
        viewModelScope.launch {
            _state.value = try {
                val ids = current.targets.mapTo(mutableSetOf(), LibraryCardSummary::workId)
                WorkDeletionState.Deleted(repository.deleteWorks(ids, deleteHistory))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("WorkDeletion", "작품을 삭제하지 못했습니다.", failure)
                current.copy(failed = true)
            }
        }
    }

    fun consume(result: WorkDeletionState.Deleted) = _state.compareAndSet(result, WorkDeletionState.Idle)
}
