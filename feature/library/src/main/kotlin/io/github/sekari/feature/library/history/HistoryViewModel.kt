package io.github.sekari.feature.library.history

import android.database.SQLException
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.data.repository.ReadingHistoryRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal sealed interface HistoryDeletion {
    data class Confirming(
        val targets: List<ReadingHistoryEntry>,
        val deleting: Boolean = false,
        val failed: Boolean = false,
    ) : HistoryDeletion

    data object Changed : HistoryDeletion
}

@HiltViewModel
internal class HistoryViewModel @Inject constructor(
    private val history: ReadingHistoryRepository,
    private val covers: CoverRepository,
    private val seriesLinks: NaverSeriesLinkRepository,
) : ViewModel() {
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
        if (targets.isNotEmpty()) _deletion.compareAndSet(null, HistoryDeletion.Confirming(targets))
    }

    fun dismissDeletion() {
        val request = _deletion.value as? HistoryDeletion.Confirming ?: return
        if (!request.deleting) _deletion.compareAndSet(request, null)
    }

    fun confirmDeletion() {
        val request = _deletion.value as? HistoryDeletion.Confirming ?: return
        if (request.deleting || !_deletion.compareAndSet(request, request.copy(deleting = true, failed = false))) return
        viewModelScope.launch {
            try {
                // Once confirmed, finish the transaction even if a share removes this entry.
                val deleted = withContext(NonCancellable) { history.deleteVisitsIfUnchanged(request.targets) }
                endSelection()
                _deletion.value = if (deleted) null else HistoryDeletion.Changed
            } catch (failure: SQLException) {
                Log.w("History", "열람 기록을 삭제하지 못했습니다.", failure)
                _deletion.value = request.copy(failed = true)
            }
        }
    }

    fun consumeChangedDeletion() = _deletion.compareAndSet(HistoryDeletion.Changed, null)

    fun savedCoverFile(name: String) = covers.savedFileFor(name)

    suspend fun seriesContentId(url: String): String? = seriesLinks.appContentId(url)

    suspend fun recordReopen(visit: ReadingHistoryEntry): Boolean =
        history.recordOpenedLink { openedAt, openOrder -> visit.copy(openedAt = openedAt, openOrder = openOrder) }
}
