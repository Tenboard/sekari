package io.github.sekari.feature.library.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.domain.usecase.ObserveWorkDetailUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.File

@HiltViewModel(assistedFactory = DetailViewModel.Factory::class)
internal class DetailViewModel @AssistedInject constructor(
    @Assisted workId: Long,
    observeWorkDetail: ObserveWorkDetailUseCase,
    private val covers: CoverRepository,
    private val naverSeriesLinks: NaverSeriesLinkRepository,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(workId: Long): DetailViewModel
    }

    val uiState: StateFlow<DetailState> = observeWorkDetail(workId)
        .map<LibraryWorkDetail?, DetailState> { detail -> detail?.let(DetailState::Ready) ?: DetailState.Missing }
        .catch { error ->
            if (error !is Exception || error is CancellationException) throw error
            emit(DetailState.Error)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState.Loading)

    fun savedCoverFile(fileName: String): File? = covers.savedFileFor(fileName)

    suspend fun naverSeriesContentId(url: String): String? = naverSeriesLinks.appContentId(url)
}
