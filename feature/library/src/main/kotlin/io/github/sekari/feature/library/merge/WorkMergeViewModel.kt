package io.github.sekari.feature.library.merge

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.MergeChoice
import io.github.sekari.data.repository.MergePair
import io.github.sekari.data.repository.MergeWorkData
import io.github.sekari.data.repository.WorkMergeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration

internal sealed interface MergePage {
    data object Opening : MergePage

    data class Choose(
        val source: MergeWorkData,
        val notice: String? = null,
    ) : MergePage

    data class Compare(
        val pair: MergePair,
        val choice: MergeChoice,
    ) : MergePage

    data class Merged(
        val keptWorkId: Long,
        val result: MergeWorkData? = null,
    ) : MergePage
}

internal data class MergeUiState(
    val page: MergePage = MergePage.Opening,
    val busy: Boolean = false,
    val error: MergeFailure? = null,
) {
    val canCancelComparison: Boolean get() = page is MergePage.Compare && !busy
}

internal data class MergeFailure(
    val message: String,
    val retry: () -> Unit,
)

@HiltViewModel(assistedFactory = WorkMergeViewModel.Factory::class)
internal class WorkMergeViewModel @AssistedInject constructor(
    private val repository: WorkMergeRepository,
    private val savedState: SavedStateHandle,
    @Assisted private val workId: Long,
    @Assisted private val operationId: String,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(
            workId: Long,
            operationId: String,
        ): WorkMergeViewModel
    }

    private val _uiState = MutableStateFlow(MergeUiState())
    val uiState = _uiState.asStateFlow()

    private val candidateAttempt = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val candidates = candidateAttempt
        .flatMapLatest {
            repository.works.map { Result.success(it) }.catch { error -> emit(Result.failure(error)) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpiration = Duration.ZERO), null)

    init {
        open()
    }

    private fun open(): Unit =
        transition(retry = ::open) {
            val committed = repository.completedWorkId(operationId)
            if (committed != null) return@transition resultPage(committed)
            val saved = savedState.get<Bundle>("comparison")
            if (saved == null) choosePage() else comparePage(saved.getLong("target"), saved)
        }

    private suspend fun choosePage(notice: String? = null): MergePage.Choose {
        val source = requireNotNull(repository.loadWork(workId)) { "현재 작품을 찾을 수 없어요." }
        return MergePage.Choose(source, notice)
    }

    fun retryCandidates() = candidateAttempt.update { it + 1 }

    fun savedCoverFile(name: String) = repository.savedCoverFile(name)

    fun select(targetId: Long) {
        if (_uiState.value.page is MergePage.Choose) transition(retry = { select(targetId) }) { comparePage(targetId) }
    }

    private suspend fun comparePage(
        targetId: Long,
        saved: Bundle? = null,
    ): MergePage {
        val pair = repository.pair(workId, targetId)
        if (pair.snapshot.works.size != 2) {
            savedState.remove<Bundle>("comparison")
            return choosePage("상대 작품을 찾을 수 없어요. 다시 선택해 주세요.")
        }
        val keptId = saved?.getLong("kept")?.takeIf { it == workId || it == targetId } ?: targetId
        // A restored field selection is valid only while its displayed value still matches.
        val authorId = saved?.matchingSelection("author", pair.authorOptions.values)
        val coverId = saved?.matchingSelection("cover", pair.coverOptions.values)
        return rememberChoice(pair, MergeChoice(keptId, authorId, coverId))
    }

    fun chooseInfo(choice: MergeChoice) {
        val state = _uiState.value
        val page = state.page as? MergePage.Compare ?: return
        if (!state.busy && state.error == null) _uiState.value = state.copy(page = rememberChoice(page.pair, choice))
    }

    private fun rememberChoice(
        pair: MergePair,
        choice: MergeChoice,
    ): MergePage.Compare {
        savedState["comparison"] = Bundle().apply {
            putLong("target", pair.secondId)
            putLong("kept", choice.keptWorkId)
            choice.authorWorkId?.let { putSelection("author", it, pair.authorOptions.values) }
            choice.coverWorkId?.let { putSelection("cover", it, pair.coverOptions.values) }
        }
        return MergePage.Compare(pair, choice)
    }

    fun merge() {
        val state = _uiState.value
        val page = state.page as? MergePage.Compare ?: return
        if (state.error != null) return
        transition(retry = ::open) { resultPage(repository.merge(operationId, page.pair, page.choice)) }
    }

    private suspend fun resultPage(keptId: Long): MergePage.Merged {
        savedState.remove<Bundle>("comparison")
        val completed = MergePage.Merged(keptId)
        _uiState.value = _uiState.value.copy(page = completed)
        val result = requireNotNull(repository.loadWork(keptId)) { "남긴 작품을 찾을 수 없어요." }
        return completed.copy(result = result)
    }

    fun ifIdle(
        expectedPage: MergePage? = null,
        action: () -> Unit,
    ) {
        val state = _uiState.value
        if (!state.busy && (expectedPage == null || state.page == expectedPage)) action()
    }

    fun cancelComparison(onClose: () -> Unit) {
        if (_uiState.value.canCancelComparison) onClose()
    }

    fun back(
        onClose: () -> Unit,
        onOpenWork: (Long) -> Unit,
    ) = ifIdle {
        when (val page = _uiState.value.page) {
            is MergePage.Compare -> {
                savedState.remove<Bundle>("comparison")
                transition(retry = ::open) { choosePage() }
            }

            is MergePage.Merged -> {
                onOpenWork(page.keptWorkId)
            }

            else -> {
                onClose()
            }
        }
    }

    private fun transition(
        retry: () -> Unit,
        load: suspend () -> MergePage,
    ) {
        val state = _uiState.value
        if (state.busy) return
        _uiState.value = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                _uiState.value = MergeUiState(page = load())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = (failure as? IllegalArgumentException)?.message ?: "작품을 불러오거나 처리하지 못했어요. 현재 내용을 다시 확인해 주세요."
                _uiState.value = _uiState.value.copy(busy = false, error = MergeFailure(message, retry))
            }
        }
    }
}

private fun Bundle.putSelection(
    key: String,
    id: Long,
    options: Map<Long, String>,
) {
    val value = options[id] ?: return
    putLong(key, id)
    putString("${key}Value", value)
}

private fun Bundle.matchingSelection(
    key: String,
    options: Map<Long, String>,
): Long? {
    val savedValue = getString("${key}Value") ?: return null
    return getLong(key).takeIf { options[it] == savedValue }
}
