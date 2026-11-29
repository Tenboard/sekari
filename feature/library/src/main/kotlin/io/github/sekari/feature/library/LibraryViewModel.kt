package io.github.sekari.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.usecase.ObserveLibraryCardsUseCase
import kotlinx.coroutines.CancellationException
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
    private val saved: SavedStateHandle,
    private val covers: CoverRepository,
) : ViewModel() {
    private val _shelf = MutableStateFlow<LibraryShelfState>(LibraryShelfState.Loading())
    val shelf: StateFlow<LibraryShelfState> = _shelf.asStateFlow()
    private val _search = MutableStateFlow(saved["search"] ?: "")
    val search: StateFlow<String> = _search.asStateFlow()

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
                    ensureActive()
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
        saved["search"] = _search.value
    }
}
