package io.github.sekari.feature.library.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.data.repository.ReadingHistoryRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

internal sealed interface HistoryState {
    data object Loading : HistoryState

    data object Failed : HistoryState

    data class Ready(
        val visits: List<ReadingHistoryEntry>,
    ) : HistoryState
}

@HiltViewModel
internal class HistoryViewModel @Inject constructor(
    private val history: ReadingHistoryRepository,
    private val covers: CoverRepository,
    private val seriesLinks: NaverSeriesLinkRepository,
) : ViewModel() {
    val state: StateFlow<HistoryState> = history
        .observeLatestVisitPerWork()
        .map<List<ReadingHistoryEntry>, HistoryState>(HistoryState::Ready)
        .catch { emit(HistoryState.Failed) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds), HistoryState.Loading)

    fun savedCoverFile(name: String) = covers.savedFileFor(name)

    suspend fun seriesContentId(url: String): String? = seriesLinks.appContentId(url)

    suspend fun recordReopen(visit: ReadingHistoryEntry): Boolean =
        history.recordOpenedLink(visit.copy(openedAt = System.currentTimeMillis()))
}
