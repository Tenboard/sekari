package io.github.sekari.feature.library.history

import android.database.SQLException
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.ReadingHistoryItem
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.data.repository.ReadingHistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

internal sealed interface HistoryState {
    data object Loading : HistoryState

    data object Failed : HistoryState

    data class Ready(
        val visits: List<ReadingHistoryItem>,
    ) : HistoryState
}

internal data class HistoryDeletion(
    val targets: List<ReadingHistoryEntry>,
    val deleting: Boolean = false,
    val failed: Boolean = false,
)

@HiltViewModel
internal class HistoryViewModel @Inject constructor(
    private val history: ReadingHistoryRepository,
    private val covers: CoverRepository,
    private val seriesLinks: NaverSeriesLinkRepository,
) : ViewModel() {
    val state: StateFlow<HistoryState> = history
        .observeLatestVisitPerWork()
        .map<List<ReadingHistoryItem>, HistoryState>(HistoryState::Ready)
        .catch { emit(HistoryState.Failed) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds), HistoryState.Loading)

    private val _selected = MutableStateFlow(emptySet<Long>())
    val selected = _selected.asStateFlow()

    private val _deletion = MutableStateFlow<HistoryDeletion?>(null)
    val deletion = _deletion.asStateFlow()

    fun toggleSelection(workId: Long) {
        val ids = _selected.value
        _selected.value = if (workId in ids) ids - workId else ids + workId
    }

    fun endSelection() {
        _selected.value = emptySet()
    }

    fun requestDeletion(targets: List<ReadingHistoryEntry>) {
        if (targets.isNotEmpty()) _deletion.compareAndSet(null, HistoryDeletion(targets))
    }

    fun dismissDeletion() {
        if (_deletion.value?.deleting != true) _deletion.value = null
    }

    fun confirmDeletion() {
        val request = _deletion.value ?: return
        if (request.deleting || !_deletion.compareAndSet(request, request.copy(deleting = true, failed = false))) return
        viewModelScope.launch {
            try {
                history.deleteVisits(request.targets)
                endSelection()
                _deletion.value = null
            } catch (failure: SQLException) {
                Log.w("History", "열람 기록을 삭제하지 못했습니다.", failure)
                _deletion.value = request.copy(failed = true)
            }
        }
    }

    fun savedCoverFile(name: String) = covers.savedFileFor(name)

    suspend fun seriesContentId(url: String): String? = seriesLinks.appContentId(url)

    suspend fun recordReopen(visit: ReadingHistoryEntry): Boolean =
        history.recordOpenedLink(visit.copy(openedAt = System.currentTimeMillis()))
}
