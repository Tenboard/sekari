package io.github.sekari.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.LibraryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
internal class LibraryViewModel @Inject constructor(
    private val repository: LibraryRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()
    private val _search = MutableStateFlow(saved["search"] ?: "")
    val search: StateFlow<String> = _search.asStateFlow()

    val entries =
        repository.entries
            .onEach { _loading.value = false }
            .catch {
                _loading.value = false
                _loadError.value = "서재를 불러오지 못했습니다. 앱을 다시 열어 주세요."
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun search(value: String) {
        _search.value = value.take(500)
        saved["search"] = _search.value
    }
}
