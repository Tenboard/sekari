package io.github.sekari.feature.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.LibraryRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
internal class LibraryViewModel @Inject constructor(
    private val repository: LibraryRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    var loading by mutableStateOf(true)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var search by mutableStateOf(saved["search"] ?: "")
        private set

    val entries =
        repository.entries
            .onEach { loading = false }
            .catch {
                loading = false
                loadError = "서재를 불러오지 못했습니다. 앱을 다시 열어 주세요."
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun search(value: String) {
        search = value.take(500)
        saved["search"] = search
    }
}
