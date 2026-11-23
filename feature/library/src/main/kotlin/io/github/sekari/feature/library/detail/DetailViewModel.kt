package io.github.sekari.feature.library.detail

import android.net.Uri
import android.util.Log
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
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.domain.usecase.ObserveWorkDetailUseCase
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

@HiltViewModel(assistedFactory = DetailViewModel.Factory::class)
internal class DetailViewModel @AssistedInject constructor(
    @Assisted private val workId: Long,
    observeWorkDetail: ObserveWorkDetailUseCase,
    private val library: LibraryRepository,
    private val covers: CoverRepository,
    private val naverSeriesLinks: NaverSeriesLinkRepository,
    private val groupingSettings: HoldingGroupingSettingsRepository,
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

    val grouping: StateFlow<HoldingGrouping> = groupingSettings.groupingName
        .map(::holdingGroupingFromSetting)
        .catch { error ->
            if (error !is IOException) throw error
            emit(HoldingGrouping.RANGE)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HoldingGrouping.RANGE)

    suspend fun setGrouping(grouping: HoldingGrouping): Boolean =
        try {
            val caller = currentCoroutineContext()
            caller.ensureActive()
            // Finish the accepted preference write even when the user immediately leaves this detail.
            withContext(NonCancellable) { groupingSettings.setGroupingName(grouping.name) }
            caller.ensureActive()
            true
        } catch (_: IOException) {
            false
        }

    fun savedCoverFile(fileName: String): File? = covers.savedFileFor(fileName)

    suspend fun updateWorkInfo(
        title: String,
        authorDisplay: String?,
        kind: String,
        replacementCover: Uri?,
    ): Result<Unit> =
        saveDetailChange("작품 정보를 저장하지 못했어요. 다시 시도해 주세요.") {
            if (replacementCover == null) {
                library.updateWorkInfo(workId, title, authorDisplay, kind)
            } else {
                replaceCover(replacementCover) { fileName ->
                    library.updateWorkInfo(workId, title, authorDisplay, kind, fileName)
                }
            }
        }

    private suspend fun replaceCover(
        uri: Uri,
        updateWork: suspend (String) -> String?,
    ) {
        val previewName = covers.importCover(uri)
        var savedFileToDelete: String? = null
        try {
            val preview = requireNotNull(covers.fileFor(previewName)) { "선택한 표지를 읽을 수 없어요. 다시 선택해 주세요." }
            val replacement = covers.persistCover(preview)
            savedFileToDelete = replacement
            currentCoroutineContext().ensureActive()
            // Once Room commits, only the previous, unreferenced file may be deleted.
            withContext(NonCancellable) { savedFileToDelete = updateWork(replacement) }
        } finally {
            withContext(NonCancellable) {
                savedFileToDelete?.let { name -> cleanUpCover { covers.deleteSavedCover(name) } }
                cleanUpCover { covers.delete(previewName) }
            }
        }
        currentCoroutineContext().ensureActive()
    }

    private suspend fun cleanUpCover(delete: suspend () -> Unit) {
        try {
            delete()
        } catch (error: Exception) {
            Log.w("Sekari", "Work cover cleanup failed", error)
        }
    }

    suspend fun addHoldingRange(
        editionId: Long,
        linkId: Long,
        range: LongRange,
    ): String? =
        saveDetailChange("보유 범위를 저장하지 못했어요. 다시 시도해 주세요.") {
            library.addHoldingRange(workId, editionId, linkId, range)
        }.exceptionOrNull()?.let { it.message ?: "보유 범위를 확인해 주세요." }

    suspend fun addPlatform(
        unit: LibraryHoldingUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ): Result<Unit> =
        saveDetailChange("플랫폼을 추가하지 못했어요. 다시 시도해 주세요.") {
            val storageUnit = when (unit) {
                LibraryHoldingUnit.VOLUME -> EditionUnit.VOLUME
                LibraryHoldingUnit.EPISODE -> EditionUnit.EPISODE
                null -> null
            }
            library.addPlatform(workId, storageUnit, platform, rawInput, range)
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

internal fun holdingGroupingFromSetting(name: String?): HoldingGrouping =
    HoldingGrouping.entries.firstOrNull { it.name == name } ?: HoldingGrouping.RANGE
