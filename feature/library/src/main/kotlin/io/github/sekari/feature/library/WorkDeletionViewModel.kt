package io.github.sekari.feature.library

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.WorkDeletionRepository
import io.github.sekari.domain.model.LibraryCardSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

internal sealed interface WorkDeletionState {
    data object Idle : WorkDeletionState

    data class Confirming(
        val targets: List<LibraryCardSummary>,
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
) : ViewModel() {
    private val _state = MutableStateFlow<WorkDeletionState>(WorkDeletionState.Idle)
    val state: StateFlow<WorkDeletionState> = _state.asStateFlow()

    fun request(targets: List<LibraryCardSummary>) {
        if (targets.isNotEmpty()) _state.compareAndSet(WorkDeletionState.Idle, WorkDeletionState.Confirming(targets))
    }

    fun dismiss() {
        val current = _state.value as? WorkDeletionState.Confirming ?: return
        if (!current.deleting) _state.compareAndSet(current, WorkDeletionState.Idle)
    }

    fun confirm() {
        val current = _state.value as? WorkDeletionState.Confirming ?: return
        if (current.deleting || !_state.compareAndSet(current, current.copy(deleting = true, failed = false))) return
        viewModelScope.launch {
            _state.value = try {
                WorkDeletionState.Deleted(repository.deleteWorks(current.targets.mapTo(mutableSetOf(), LibraryCardSummary::workId)))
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
