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
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.NaverSeriesLinkRepository
import io.github.sekari.data.repository.ReadingHistoryRepository
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.domain.model.PlatformLinkOption
import io.github.sekari.domain.usecase.ObserveWorkDetailUseCase
import io.github.sekari.feature.library.history.recordOpenedLink
import io.github.sekari.settings.HoldingGroupingSettingsRepository
import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.settings.PlatformPrioritySettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

@HiltViewModel(assistedFactory = DetailViewModel.Factory::class)
internal class DetailViewModel @AssistedInject constructor(
    @Assisted private val workId: Long,
    observeWorkDetail: ObserveWorkDetailUseCase,
    private val library: LibraryRepository,
    private val history: ReadingHistoryRepository,
    private val covers: CoverRepository,
    private val naverSeriesLinks: NaverSeriesLinkRepository,
    private val groupingSettings: HoldingGroupingSettingsRepository,
    prioritySettings: PlatformPrioritySettingsRepository,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(workId: Long): DetailViewModel
    }

    private val platformPrioritySettings = prioritySettings.settings
        .catch { error ->
            if (error !is IOException) throw error
            emit(PlatformPrioritySettings())
        }

    val uiState: StateFlow<DetailState> = observeWorkDetail(workId)
        .combine(platformPrioritySettings) { detail, priority ->
            if (detail == null) {
                DetailState.Missing
            } else {
                DetailState.Ready(detail = detail, platformPriority = priority)
            }
        }.catch { error ->
            if (error !is Exception || error is CancellationException) throw error
            emit(DetailState.Error)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = DetailState.Loading,
        )

    val grouping: StateFlow<HoldingGrouping> = groupingSettings.groupingName
        .map(::holdingGroupingFromSetting)
        .catch { error ->
            if (error !is IOException) throw error
            emit(HoldingGrouping.RANGE)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HoldingGrouping.RANGE)

    private val _saveState = MutableStateFlow<DetailSaveState>(DetailSaveState.Idle)
    val saveState: StateFlow<DetailSaveState> = _saveState.asStateFlow()

    private val _recentRangeId = MutableStateFlow<Long?>(null)
    val recentRangeId: StateFlow<Long?> = _recentRangeId.asStateFlow()

    private val _groupingError = MutableStateFlow<String?>(null)
    val groupingError: StateFlow<String?> = _groupingError.asStateFlow()

    fun setGrouping(grouping: HoldingGrouping) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            currentCoroutineContext().ensureActive()
            // Enqueue the selection in DataStore before returning, even if detail closes immediately.
            withContext(NonCancellable) {
                _groupingError.value = try {
                    groupingSettings.setGroupingName(grouping.name)
                    null
                } catch (_: IOException) {
                    "묶음 정렬을 저장하지 못했어요."
                }
            }
        }
    }

    fun clearGroupingError() {
        _groupingError.value = null
    }

    fun savedCoverFile(fileName: String): File? = covers.savedFileFor(fileName)

    suspend fun recordLinkOpened(
        title: String,
        link: PlatformLinkOption,
        selectionLabel: String?,
    ): Boolean =
        history.recordOpenedLink { openedAt, openOrder ->
            ReadingHistoryEntry(
                workId = workId,
                title = title,
                platform = link.platform,
                url = link.url,
                selectionLabel = selectionLabel,
                openedAt = openedAt,
                openOrder = openOrder,
            )
        }

    fun updateWorkInfo(
        edit: WorkInfoEdit,
        replacementCover: Uri?,
    ) {
        saveDetailChange(DetailEdit.WORK_INFO, "작품 정보를 저장하지 못했어요. 다시 시도해 주세요.") {
            if (replacementCover == null) {
                library.updateWorkInfo(workId, edit)
            } else {
                replaceCover(replacementCover) { fileName ->
                    library.updateWorkInfo(workId, edit, fileName)
                }
            }
            DetailSaveState.Saved(DetailEdit.WORK_INFO)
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

    fun addHoldingRange(
        editionId: Long,
        linkId: Long,
        range: LongRange,
    ) {
        saveDetailChange(DetailEdit.ADD_RANGE, "보유 범위를 저장하지 못했어요. 다시 시도해 주세요.") {
            _recentRangeId.value = library.addHoldingRange(workId, editionId, linkId, range)
            DetailSaveState.Saved(DetailEdit.ADD_RANGE)
        }
    }

    fun addNextHolding(request: NextHoldingRequest) {
        saveDetailChange(DetailEdit.ADD_NEXT, "추가하지 못했어요. 다시 시도해 주세요.") {
            val id = library.addNextHolding(workId, request.editionId, request.linkId, request.number)
            _recentRangeId.value = id
            DetailSaveState.Saved(DetailEdit.ADD_NEXT, added = AddedHolding(request, id))
        }
    }

    fun undoNextHolding(added: AddedHolding) {
        if (_recentRangeId.value != added.rangeId) return
        saveDetailChange(DetailEdit.UNDO_NEXT, "추가를 취소하지 못했어요.") {
            val request = added.request
            library.undoNextHolding(workId, request.editionId, request.linkId, added.rangeId, request.number)
            _recentRangeId.value = null
            DetailSaveState.Saved(DetailEdit.UNDO_NEXT)
        }
    }

    fun addFirstHoldingRange(
        editionId: Long,
        linkId: Long,
        range: LongRange,
        unit: LibraryHoldingUnit?,
    ) {
        saveDetailChange(DetailEdit.EDIT_RANGE, "첫 보유 범위를 저장하지 못했어요. 다시 시도해 주세요.") {
            val saved = library.addFirstHoldingRange(workId, editionId, linkId, range, unit.toEditionUnit())
            _recentRangeId.value = saved.rangeId
            DetailSaveState.Saved(DetailEdit.EDIT_RANGE, selectedEditionId = saved.editionId)
        }
    }

    fun updateHoldingRange(
        editionId: Long,
        linkId: Long,
        originals: List<LibraryHoldingRange>,
        range: LongRange,
    ) {
        saveDetailChange(DetailEdit.EDIT_RANGE, "보유 범위를 수정하지 못했어요. 다시 시도해 주세요.") {
            library.updateHoldingRange(
                workId = workId,
                editionId = editionId,
                linkId = linkId,
                originalRanges = originals.associate { it.rangeId to it.numbers },
                range = range,
                recentRangeId = _recentRangeId.value,
            )
            DetailSaveState.Saved(DetailEdit.EDIT_RANGE)
        }
    }

    fun addPlatform(
        unit: LibraryHoldingUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ) {
        saveDetailChange(DetailEdit.PLATFORM, "플랫폼을 추가하지 못했어요. 다시 시도해 주세요.") {
            library.addPlatform(workId, unit.toEditionUnit(), platform, rawInput, range)?.let { _recentRangeId.value = it }
            DetailSaveState.Saved(DetailEdit.PLATFORM)
        }
    }

    fun updatePlatformLink(
        editionId: Long,
        linkId: Long,
        expectedUrl: String?,
        rawInput: String,
    ) {
        saveDetailChange(DetailEdit.EDIT_LINK, "플랫폼 링크를 수정하지 못했어요. 다시 시도해 주세요.") {
            library.updatePlatformLink(workId, editionId, linkId, expectedUrl, rawInput)
            DetailSaveState.Saved(DetailEdit.EDIT_LINK)
        }
    }

    fun clearSaveResult(expected: DetailSaveState) {
        if (expected is DetailSaveState.Saved || expected is DetailSaveState.Failed) {
            _saveState.compareAndSet(expected, DetailSaveState.Idle)
        }
    }

    private fun saveDetailChange(
        edit: DetailEdit,
        failureMessage: String,
        save: suspend () -> DetailSaveState.Saved,
    ) {
        val state = _saveState.value
        if (state is DetailSaveState.Saving || state is DetailSaveState.Saved) return
        if (!_saveState.compareAndSet(state, DetailSaveState.Saving(edit))) return
        viewModelScope.launch {
            _saveState.value = try {
                val result = save()
                currentCoroutineContext().ensureActive()
                result
            } catch (cancelled: CancellationException) {
                _saveState.value = DetailSaveState.Idle
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                DetailSaveState.Failed(edit, invalid.message ?: failureMessage)
            } catch (error: Exception) {
                Log.w("Sekari", "Detail save failed", error)
                DetailSaveState.Failed(edit, failureMessage)
            }
        }
    }

    suspend fun naverSeriesContentId(url: String): String? = naverSeriesLinks.appContentId(url)
}

private fun LibraryHoldingUnit?.toEditionUnit(): EditionUnit? =
    when (this) {
        LibraryHoldingUnit.VOLUME -> EditionUnit.VOLUME
        LibraryHoldingUnit.EPISODE -> EditionUnit.EPISODE
        null -> null
    }

internal fun holdingGroupingFromSetting(name: String?): HoldingGrouping =
    HoldingGrouping.entries.firstOrNull { it.name == name } ?: HoldingGrouping.RANGE
