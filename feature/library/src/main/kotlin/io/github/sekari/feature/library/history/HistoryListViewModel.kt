package io.github.sekari.feature.library.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.ReadingHistoryItem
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
        val visits: List<ReadingHistoryItem>,
    ) : HistoryState
}

@HiltViewModel
internal class HistoryListViewModel @Inject constructor(
    history: ReadingHistoryRepository,
) : ViewModel() {
    val state: StateFlow<HistoryState> = history
        .observeLatestVisitPerWork()
        .map<List<ReadingHistoryItem>, HistoryState>(HistoryState::Ready)
        .catch { emit(HistoryState.Failed) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds), HistoryState.Loading)
}
