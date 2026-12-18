package io.github.sekari.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.usecase.ObserveLibraryCardsUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

internal sealed interface LibraryShelfState {
    // Null until the first successful read. An empty list is a known, empty shelf.
    val items: List<LibraryCardSummary>?

    data class Loading(
        override val items: List<LibraryCardSummary>? = null,
    ) : LibraryShelfState

    data class Ready(
        override val items: List<LibraryCardSummary>,
    ) : LibraryShelfState

    data class Failed(
        override val items: List<LibraryCardSummary>?,
    ) : LibraryShelfState
}

@HiltViewModel
internal class LibraryViewModel @Inject constructor(
    private val observeLibraryCards: ObserveLibraryCardsUseCase,
    private val covers: CoverRepository,
) : ViewModel() {
    private val _shelf = MutableStateFlow<LibraryShelfState>(LibraryShelfState.Loading())
    val shelf: StateFlow<LibraryShelfState> = _shelf.asStateFlow()
    private val _search = MutableStateFlow("")
    val search: StateFlow<String> = _search.asStateFlow()

    // null means browsing. An empty set is selection mode entered from the overflow menu.
    private val _selected = MutableStateFlow<Set<Long>?>(null)
    val selected: StateFlow<Set<Long>?> = _selected.asStateFlow()

    fun startSelection() {
        _selected.value = emptySet()
    }

    fun toggleSelection(workId: Long) {
        val ids = _selected.value.orEmpty()
        _selected.value = if (workId in ids) (ids - workId).ifEmpty { null } else ids + workId
    }

    fun endSelection() {
        _selected.value = null
    }

    private var observation = observeShelf()

    fun refresh() {
        val current = _shelf.value
        if (current is LibraryShelfState.Loading) return
        observation.cancel()
        _shelf.value = LibraryShelfState.Loading(current.items)
        observation = observeShelf()
    }

    private fun observeShelf() =
        viewModelScope.launch {
            try {
                observeLibraryCards().collect { items ->
                    currentCoroutineContext().ensureActive()
                    _selected.value?.takeIf { it.isNotEmpty() }?.let { ids ->
                        _selected.value = items.mapNotNullTo(mutableSetOf()) { it.workId.takeIf(ids::contains) }.ifEmpty { null }
                    }
                    _shelf.value = LibraryShelfState.Ready(items)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                _shelf.value = LibraryShelfState.Failed(_shelf.value.items)
            }
        }

    fun savedCoverFile(fileName: String): File? = covers.savedFileFor(fileName)

    fun search(value: String) {
        _search.value = value.limitedLibrarySearch()
    }
}
