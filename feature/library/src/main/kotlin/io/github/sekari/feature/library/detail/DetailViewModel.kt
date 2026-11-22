package io.github.sekari.feature.library.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.model.Platform
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.domain.model.LibraryEditionUnit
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
    @Assisted private val workId: Long,
    observeWorkDetail: ObserveWorkDetailUseCase,
    private val library: LibraryRepository,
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

    suspend fun addHoldingRange(
        editionId: Long,
        linkId: Long,
        range: LongRange,
    ): String? =
        saveDetailChange("보유 범위를 저장하지 못했어요. 다시 시도해 주세요.") {
            library.addHoldingRange(workId, editionId, linkId, range)
        }.exceptionOrNull()?.let { it.message ?: "보유 범위를 확인해 주세요." }

    suspend fun addPlatform(
        editionId: Long?,
        unit: LibraryEditionUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ): Result<Unit> =
        saveDetailChange("플랫폼을 추가하지 못했어요. 다시 시도해 주세요.") {
            val storageUnit = when (unit) {
                LibraryEditionUnit.VOLUME -> EditionUnit.VOLUME
                LibraryEditionUnit.EPISODE -> EditionUnit.EPISODE
                null -> null
            }
            library.addPlatform(workId, editionId, platform, rawInput, range, storageUnit)
        }

    private suspend fun <T> saveDetailChange(
        failureMessage: String,
        save: suspend () -> T,
    ): Result<T> =
        try {
            Result.success(save())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (invalid: IllegalArgumentException) {
            Result.failure(invalid)
        } catch (error: Exception) {
            Result.failure(IllegalStateException(failureMessage, error))
        }

    suspend fun naverSeriesContentId(url: String): String? = naverSeriesLinks.appContentId(url)
}
