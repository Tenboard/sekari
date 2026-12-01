package io.github.sekari.feature.library.registration

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.metadata.KakaoPageTarget
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.share.parseShareInput
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewFailureReason
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewResult
import io.github.sekari.feature.library.registration.metadata.RegistrationWebViewRequest
import io.github.sekari.feature.library.registration.metadata.metadataFailureMessage
import io.github.sekari.feature.library.workTitleLengthError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

// An empty list still means this entry must close when Android restores it.
private const val CLOSING_COVER_FILES = "closingCoverFiles"
private const val PENDING_WORK_COVER = "pendingWorkCover"
private const val WORK_COVER_UNAVAILABLE = "저장된 표지를 불러오지 못해 기본 표지로 표시했어요."

internal data class RegistrationWorkChoice(
    val works: List<WorkDetailRecord>,
    val canAddToExistingWork: Boolean,
    val coverFiles: Map<Long, File>,
)

internal data class RegistrationWorkInfoCandidates(
    val requestId: Long,
    val itemId: Long,
    val originalUrl: String,
    val works: List<WorkDetailRecord>,
    val coverFiles: Map<Long, File> = emptyMap(),
)

internal data class RegistrationLinkInfoAction(
    val requestId: Long,
    val source: RegistrationWorkInfoOverride,
)

@HiltViewModel
internal class RegistrationViewModel @Inject constructor(
    private val covers: CoverRepository,
    private val saved: SavedStateHandle,
    private val lookupMetadata: LookupRegistrationMetadataUseCase,
    private val library: LibraryRepository,
) : ViewModel() {
    private var coverImport: Job? = null
    private var coverDownload: Job? = null
    private var pendingLinkCoverItem: RegistrationItem? = null
    private val linkCoverFiles = mutableMapOf<String, File>()
    private val temporaryCoverNames = saved.get<ArrayList<String>>(CLOSING_COVER_FILES).orEmpty().toMutableSet().apply {
        saved.get<String>("selectedCover")?.let(::add)
        saved.get<String>(PENDING_WORK_COVER)?.let(::add)
    }
    private var workInfoJob: Job? = null
    private var workInfoRequestId = 0L
    private var coverRequest = 0
    private var metadataJob: Job? = null
    private var metadataRequestId = 0L
    private var metadataResult: CompletableDeferred<KakaoWebViewResult>? = null
    private val metadataCache = mutableMapOf<String, WorkMetadataResult>()
    private val cleanupMutex = Mutex()
    private val savedDraft = saved.get<ArrayList<String>>("registrationDraft")
    private val restoredDraft = savedDraft?.let(::registrationStateFromSavedValues)

    private val _state = MutableStateFlow(restoredDraft ?: RegistrationUiState())
    val state: StateFlow<RegistrationUiState> = _state.asStateFlow()

    private val _metadataWebViewRequest = MutableStateFlow<RegistrationWebViewRequest?>(null)
    val metadataWebViewRequest: StateFlow<RegistrationWebViewRequest?> = _metadataWebViewRequest.asStateFlow()

    private val coverFileName = MutableStateFlow<String?>(saved["selectedCover"])
    val coverFile: StateFlow<File?> =
        coverFileName
            .map { it?.let(covers::fileFor) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, coverFileName.value?.let(covers::fileFor))
    private val _coverPreview = MutableStateFlow<RegistrationCoverPreview>(pendingWorkCoverPreview() ?: RegistrationCoverPreview.None)
    val coverPreview = _coverPreview.asStateFlow()
    private val _coverLoading = MutableStateFlow(false)
    val coverLoading: StateFlow<Boolean> = _coverLoading.asStateFlow()
    val coverReadyForSave: StateFlow<Boolean> =
        combine(coverLoading, coverPreview, coverFileName) { importing, preview, selected ->
            preview.saveError(importing, selected) == null
        }.stateIn(viewModelScope, SharingStarted.Eagerly, currentCoverSaveError() == null)
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()
    private val _workChoice = MutableStateFlow<RegistrationWorkChoice?>(null)
    val workChoice: StateFlow<RegistrationWorkChoice?> = _workChoice.asStateFlow()
    private val _workInfoCandidates = MutableStateFlow<RegistrationWorkInfoCandidates?>(null)
    val workInfoCandidates: StateFlow<RegistrationWorkInfoCandidates?> = _workInfoCandidates.asStateFlow()
    private val _linkInfoAction = MutableStateFlow<RegistrationLinkInfoAction?>(null)
    val linkInfoAction: StateFlow<RegistrationLinkInfoAction?> = _linkInfoAction.asStateFlow()
    private val _closing = MutableStateFlow(saved.contains(CLOSING_COVER_FILES))
    val closing: StateFlow<Boolean> = _closing.asStateFlow()
    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed.asStateFlow()
    private val _message =
        MutableStateFlow<String?>(if (savedDraft != null && restoredDraft == null) "작성 중인 내용을 복원하지 못했어요. 다시 입력해 주세요." else null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        if (_closing.value) finishRegistration()
        // Entry removal clears this scope; configuration changes retain the ViewModel.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                _closing.value = true
                cancelMetadata()
                coverRequest++
                clearCover()
            }
        }
    }

    fun startSharedDraft(rawText: String) {
        if (_closing.value || saved.get<Boolean>("sharedDraftStarted") == true) return
        val share = parseShareInput(rawText)
        val draft = RegistrationUiState()
        val item = draft.items.single()
        val initial = draft.copy(
            title = share.candidates.title
                ?.value
                ?.takeIf { workTitleLengthError(it) == null }
                .orEmpty(),
            author = share.candidates.authorDisplay
                ?.value
                .orEmpty(),
            items = listOf(item.copy(rawLink = rawText, platform = share.urlPlatform, urlSource = ValueSource.SHARED_TEXT)),
            metadata = if (share.originalUrl == null) {
                RegistrationMetadataState.Failed(item.id, "공유 내용에서 작품 링크 하나를 확인해 주세요.")
            } else {
                RegistrationMetadataState.NotRequested
            },
        )
        if (!publishState(initial)) return
        saved["sharedDraftStarted"] = true
        if (share.canFetchMetadata) {
            fetchMetadata(item.id)
        } else if (share.originalUrl != null) {
            findWorkInfo(item.id)
        }
    }

    fun selectCover(uri: Uri) {
        if (_saving.value || _coverLoading.value || _closing.value || _state.value.inputLocked || _workChoice.value != null) return
        invalidateWorkInfo()
        cancelLinkCover()
        val request = ++coverRequest
        _coverLoading.value = true
        coverImport =
            viewModelScope.launch {
                try {
                    val imported = covers.importCover(uri).also(::trackTemporaryCover)
                    if (request != coverRequest) {
                        discardCover(imported)
                        return@launch
                    }
                    _coverPreview.value = RegistrationCoverPreview.None
                    selectCoverFile(imported)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    notify("표지를 읽지 못했습니다. 20MB 이하의 다른 이미지를 선택해 주세요.")
                } finally {
                    if (request == coverRequest) _coverLoading.value = false
                }
            }
    }

    fun createNewWorkRequest(form: RegistrationUiState = _state.value): NewWorkRequest {
        check(!_closing.value) { "등록 화면을 닫고 있어요." }
        return form.toNewWorkRequest(metadataCache)
    }

    suspend fun persistCurrentCover(): String? {
        check(!_closing.value && !_state.value.inputLocked) { "지금은 표지를 저장할 수 없어요." }
        currentCoverSaveError()?.let { error(it) }
        return coverFileName.value?.let { covers.persistCover(checkNotNull(covers.fileFor(it)) { "선택한 표지를 찾을 수 없어요." }) }
    }

    private fun currentCoverSaveError(): String? = _coverPreview.value.saveError(_coverLoading.value, coverFileName.value)

    fun registerNewWork() {
        if (_workChoice.value == null) register(checkMatchingWorks = true)
    }

    fun dismissWorkChoice() {
        _workChoice.value = null
    }

    fun saveAsNewWork() {
        if (_workChoice.value != null) register()
    }

    fun addToExistingWork(workId: Long) {
        val choice = _workChoice.value ?: return
        if (choice.canAddToExistingWork && choice.works.any { it.work.id == workId }) register(workId = workId)
    }

    private fun register(
        checkMatchingWorks: Boolean = false,
        workId: Long? = null,
    ) {
        val form = _state.value
        if (_saving.value || _closing.value || form.inputLocked || form.showDiscardConfirmation || currentCoverSaveError() != null) return
        invalidateWorkInfo()
        _saving.value = true
        dismissWorkChoice()
        viewModelScope.launch {
            var uncommittedCover: String? = null
            try {
                val request = createNewWorkRequest(form)
                if (checkMatchingWorks) {
                    val matches = library.findMatchingWorks(request.title, request.kind)
                    if (matches.isNotEmpty()) {
                        val coverFiles = savedCoverFiles(matches)
                        _workChoice.value = RegistrationWorkChoice(matches, request.canAddToExistingWork, coverFiles)
                        return@launch
                    }
                }
                if (workId == null) uncommittedCover = persistCurrentCover()
                currentCoroutineContext().ensureActive()
                // Once Room starts, keep its commit and the cover ownership change together.
                withContext(NonCancellable) {
                    if (workId == null) {
                        library.saveNewWork(request.copy(coverFileName = uncommittedCover))
                        uncommittedCover = null
                        notify("새 작품을 등록했어요.")
                    } else {
                        library.addToWork(workId, request)
                        notify("기존 작품에 추가했어요.")
                    }
                    finishRegistration().join()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                notify(invalid.message ?: "등록할 정보를 확인해 주세요.")
            } catch (error: Exception) {
                Log.w("Sekari", "Registration save failed", error)
                notify("작품을 저장하지 못했어요. 다시 시도해 주세요.")
            } finally {
                withContext(NonCancellable) {
                    try {
                        uncommittedCover?.let { covers.deleteSavedCover(it) }
                    } catch (error: Exception) {
                        Log.w("Sekari", "Unregistered cover cleanup failed", error)
                    } finally {
                        _saving.value = false
                    }
                }
            }
        }
    }

    fun onAction(action: RegistrationAction) = handleAction(action, input = null)

    fun onFieldEdit(edit: RegistrationFieldEdit): String? {
        val state = _state.value
        val current = state.textValue(edit.key)
        if (state.inputLocked) return current
        val action = edit.actionIfCurrent(current) ?: return current
        onAction(action)
        return _state.value.textValue(edit.key)
    }

    fun onFormAction(
        action: RegistrationAction,
        input: RegistrationFormInput?,
    ): RegistrationTextValues? {
        handleAction(action, input)
        return if (input != null || action == RegistrationAction.Reset) _state.value.textValues() else null
    }

    private fun handleAction(
        action: RegistrationAction,
        input: RegistrationFormInput?,
    ) {
        val before = _state.value
        if (_saving.value || _closing.value || _workChoice.value != null) return
        val edits = input?.editsFor(before).orEmpty()
        if (edits.isNotEmpty() && !before.inputLocked) {
            val allEditsAccepted = publishFormEdits(before, edits)
            if (!allEditsAccepted && (action == RegistrationAction.Register || action is RegistrationAction.FetchMetadata)) return
        }
        when (action) {
            is RegistrationAction.ApplyWorkInfo, is RegistrationAction.UseLinkInfo -> {
                return
            }

            RegistrationAction.Register -> {
                registerNewWork()
                return
            }

            is RegistrationAction.FetchMetadata -> {
                fetchMetadata(action.itemId)
                return
            }

            RegistrationAction.Reset -> {
                resetState()
                return
            }

            RegistrationAction.CancelMetadata -> {
                cancelMetadata()
                return
            }

            RegistrationAction.RequestClose, RegistrationAction.ConfirmClose -> {
                cancelMetadata()
            }

            else -> {}
        }
        val current = _state.value
        val updated =
            if (action == RegistrationAction.RequestClose && (coverFileName.value != null || _coverLoading.value)) {
                current.copy(showDiscardConfirmation = true)
            } else {
                reduceRegistration(current, action)
            }
        val clearWorkInfo = updated != current && invalidatesWorkInfo(action, current)
        if (publishState(updated, clearWorkInfo = clearWorkInfo) && updated.closeRequested) closeRegistration()
    }

    private fun publishFormEdits(
        before: RegistrationUiState,
        edits: List<RegistrationAction>,
    ): Boolean {
        val updated = edits.fold(before, ::reduceRegistration)
        if (publishState(updated, clearWorkInfo = edits.any { invalidatesWorkInfo(it, before) })) return true
        if (edits.size == 1) return false

        // Replacing a source URL can shrink the saved draft even when the new URL is longer.
        val editsBySavedSize = edits
            .map { edit ->
                val savedValues = reduceRegistration(before, edit).toSavedValues()
                edit to estimatedRegistrationDraftBytes(savedValues)
            }.sortedBy { (_, bytes) -> bytes }
        var accepted = before
        var clearWorkInfo = false
        for ((edit, _) in editsBySavedSize) {
            val candidate = reduceRegistration(accepted, edit)
            if (!registrationDraftFitsSavedState(candidate.toSavedValues())) continue
            accepted = candidate
            clearWorkInfo = clearWorkInfo || invalidatesWorkInfo(edit, before)
        }
        if (accepted != before) publishState(accepted, clearWorkInfo = clearWorkInfo)
        return false
    }

    private fun invalidatesWorkInfo(
        action: RegistrationAction,
        before: RegistrationUiState,
    ): Boolean {
        val sourceItemId = _linkInfoAction.value?.source?.itemId ?: _workInfoCandidates.value?.itemId
        return when (action) {
            is RegistrationAction.TitleChanged, is RegistrationAction.AuthorChanged, is RegistrationAction.KindChanged -> {
                true
            }

            is RegistrationAction.LinkChanged -> {
                action.itemId == sourceItemId &&
                    parseRegistrationLink(action.value).url !=
                    before.items.firstOrNull { it.id == action.itemId }?.let { parseRegistrationLink(it.rawLink).url }
            }

            is RegistrationAction.PlatformChanged -> {
                action.itemId == sourceItemId
            }

            is RegistrationAction.RemoveItem -> {
                action.itemId == sourceItemId
            }

            else -> {
                false
            }
        }
    }

    private fun publishState(
        updated: RegistrationUiState,
        clearWorkInfo: Boolean = false,
    ): Boolean {
        val values = updated.toSavedValues()
        if (!registrationDraftFitsSavedState(values)) {
            _message.value = "작성 내용이 너무 길어요. 입력을 줄이거나 불필요한 플랫폼·범위를 삭제해 주세요."
            return false
        }
        if (clearWorkInfo) invalidateWorkInfo()
        _state.value = updated
        saved["registrationDraft"] = values
        val pending = pendingLinkCoverItem
        if (pending != null && updated.items.none { it.id == pending.id && it.metadataResult == pending.metadataResult }) {
            cancelLinkCover()
        }
        return true
    }

    private fun fetchMetadata(itemId: Long) {
        if (_state.value.inputLocked || _coverLoading.value) return
        invalidateWorkInfo()
        val requestId = ++metadataRequestId
        val started = reduceRegistration(_state.value, RegistrationAction.MetadataStarted(itemId, requestId))
        val loading = started.metadata as? RegistrationMetadataState.Loading ?: return
        if (!publishState(started)) return
        if (pendingLinkCoverItem?.metadataResult?.originalUrl != loading.url) cancelLinkCover()
        metadataCache[loading.url]?.let {
            applyMetadata(requestId, it)
            return
        }
        val deadline = lookupMetadata.deadlineElapsedRealtimeMillis()
        metadataJob =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val completed =
                        lookupMetadata(loading.url, deadline) { result ->
                            if (!isCurrentMetadataRequest(requestId)) return@lookupMetadata
                            if (SystemClock.elapsedRealtime() >= deadline) {
                                failMetadata(requestId, metadataTimeoutMessage())
                                return@lookupMetadata
                            }
                            when (result) {
                                is MetadataLookupResult.Success -> applyMetadata(requestId, result.result)
                                is MetadataLookupResult.RequiresWebView -> loadKakaoMetadata(loading, result.target, deadline)
                                is MetadataLookupResult.Failure -> failMetadata(requestId, result.metadataFailureMessage())
                            }
                        }
                    if (completed == null) failMetadata(requestId, metadataTimeoutMessage())
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    failMetadata(requestId, "작품 정보를 불러오지 못했어요.")
                } finally {
                    if (requestId == metadataRequestId) {
                        _metadataWebViewRequest.value = null
                        metadataResult?.cancel()
                        metadataResult = null
                        metadataJob = null
                        if (!_closing.value && isCurrentMetadataRequest(requestId)) {
                            publishState(reduceRegistration(_state.value, RegistrationAction.CancelMetadata))
                        }
                    }
                }
            }
        metadataJob?.start()
    }

    private suspend fun loadKakaoMetadata(
        loading: RegistrationMetadataState.Loading,
        target: KakaoPageTarget,
        deadline: Long,
    ) {
        if (target.originalUrl != loading.url || !target.acceptsPage(target.pageUrl)) {
            failMetadata(loading.requestId, "작품 주소를 확인하지 못했어요.")
            return
        }
        val result = CompletableDeferred<KakaoWebViewResult>()
        metadataResult = result
        _metadataWebViewRequest.value = RegistrationWebViewRequest(loading.requestId, target, deadline)
        when (val rendered = result.await()) {
            is KakaoWebViewResult.Success -> applyMetadata(loading.requestId, rendered.metadata)
            is KakaoWebViewResult.Failure -> failMetadata(loading.requestId, rendered.metadataFailureMessage())
        }
    }

    fun onMetadataWebViewResult(
        requestId: Long,
        result: KakaoWebViewResult,
    ) {
        val request = _metadataWebViewRequest.value ?: return
        if (request.requestId != requestId || !isCurrentMetadataRequest(requestId)) return
        val checked =
            when {
                SystemClock.elapsedRealtime() >= request.deadlineElapsedRealtimeMillis -> {
                    KakaoWebViewResult.Failure(KakaoWebViewFailureReason.TIMEOUT)
                }

                result is KakaoWebViewResult.Success &&
                    (
                        result.metadata.originalUrl != request.target.originalUrl ||
                            result.metadata.resolvedPlatform != Platform.KAKAO_PAGE ||
                            !request.target.acceptsPage(result.metadata.finalUrl)
                    ) -> {
                    KakaoWebViewResult.Failure(KakaoWebViewFailureReason.INVALID_SNAPSHOT)
                }

                else -> {
                    result
                }
            }
        metadataResult?.complete(checked)
    }

    fun cancelMetadata() {
        invalidateWorkInfo()
        cancelLinkCover()
        metadataRequestId++
        _metadataWebViewRequest.value = null
        metadataResult?.cancel()
        metadataResult = null
        metadataJob?.cancel()
        metadataJob = null
        if (!_closing.value) publishState(reduceRegistration(_state.value, RegistrationAction.CancelMetadata).copy(workInfoLoading = false))
    }

    private fun isCurrentMetadataRequest(requestId: Long): Boolean {
        if (_closing.value || requestId != metadataRequestId) return false
        val loading = _state.value.metadata as? RegistrationMetadataState.Loading ?: return false
        if (loading.requestId != requestId) return false
        val item = _state.value.items.find { it.id == loading.itemId } ?: return false
        return parseRegistrationLink(item.rawLink).url == loading.url && item.platform == loading.platform
    }

    private fun applyMetadata(
        requestId: Long,
        result: WorkMetadataResult,
    ) {
        if (!isCurrentMetadataRequest(requestId)) return
        val updated = reduceRegistration(_state.value, RegistrationAction.MetadataSucceeded(requestId, result))
        if (updated.metadata is RegistrationMetadataState.Loading || !publishState(updated.copy(workInfoLoading = true))) {
            failMetadata(requestId, "불러온 정보를 입력란에 반영하지 못했어요.", updated.resolvedShortLinkPlatforms)
            return
        }
        metadataCache[result.originalUrl] = result
        val success = updated.metadata as? RegistrationMetadataState.Succeeded ?: return
        findWorkInfo(success.itemId, result)
    }

    private fun invalidateWorkInfo() {
        workInfoRequestId++
        workInfoJob?.cancel()
        workInfoJob = null
        _workInfoCandidates.value = null
        _linkInfoAction.value = null
    }

    private fun isCurrentWorkInfo(
        requestId: Long,
        itemId: Long,
        url: String,
    ): Boolean =
        requestId == workInfoRequestId && !_closing.value && !_saving.value && !_state.value.showDiscardConfirmation &&
            _state.value.items.any { it.id == itemId && parseRegistrationLink(it.rawLink).url == url }

    private fun findWorkInfo(
        itemId: Long,
        metadata: WorkMetadataResult? = null,
    ) {
        invalidateWorkInfo()
        val item = _state.value.items.firstOrNull { it.id == itemId } ?: return
        val url = parseRegistrationLink(item.rawLink).url ?: return
        val requestId = workInfoRequestId
        val title = _state.value.title
        if (!publishState(_state.value.copy(workInfoLoading = true))) return
        launchWorkInfo(requestId) {
            val matches = try {
                library.findWorkCandidates(title, item.platform, url, metadata?.finalUrl)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (!isCurrentWorkInfo(requestId, itemId, url)) return@launchWorkInfo
                Log.w("Sekari", "Existing work lookup failed", error)
                notify("기존 작품을 확인하지 못했어요. 링크 정보는 유지했어요.")
                emptyList()
            }
            if (!isCurrentWorkInfo(requestId, itemId, url)) return@launchWorkInfo
            val candidates = RegistrationWorkInfoCandidates(requestId, itemId, url, matches)
            if (matches.size == 1) {
                applyWorkInfo(candidates, matches.single().work)
            } else {
                if (matches.isNotEmpty()) {
                    val coverFiles = savedCoverFiles(matches)
                    if (!isCurrentWorkInfo(requestId, itemId, url)) return@launchWorkInfo
                    _workInfoCandidates.value = candidates.copy(coverFiles = coverFiles)
                }
                metadata
                    ?.metadata
                    ?.coverImageUrl
                    ?.value
                    ?.let { requestCover(item, it) }
            }
        }
    }

    private fun launchWorkInfo(
        requestId: Long,
        block: suspend () -> Unit,
    ) {
        // Register the job before a cached result can complete it synchronously.
        workInfoJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                if (requestId == workInfoRequestId) {
                    workInfoJob = null
                    if (!_closing.value && _state.value.workInfoLoading) publishState(_state.value.copy(workInfoLoading = false))
                }
            }
        }
        workInfoJob?.start()
    }

    private suspend fun savedCoverFiles(works: List<WorkDetailRecord>): Map<Long, File> =
        try {
            withContext(Dispatchers.IO) {
                buildMap {
                    for ((work) in works) {
                        val file = work.coverFileName?.let(covers::savedFileFor)
                        if (file != null && file.isFile) put(work.id, file)
                    }
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Log.w("Sekari", "Saved cover lookup failed", error)
            emptyMap()
        }

    fun dismissWorkInfoCandidates(candidates: RegistrationWorkInfoCandidates) {
        if (_workInfoCandidates.value == candidates) _workInfoCandidates.value = null
    }

    fun dismissLinkInfoAction(action: RegistrationLinkInfoAction) {
        if (_linkInfoAction.value == action) _linkInfoAction.value = null
    }

    fun selectWorkInfoCandidate(
        candidates: RegistrationWorkInfoCandidates,
        workId: Long,
    ) {
        if (_workInfoCandidates.value != candidates || _state.value.inputLocked || _workChoice.value != null ||
            !isCurrentWorkInfo(candidates.requestId, candidates.itemId, candidates.originalUrl)
        ) {
            return
        }
        val work = candidates.works.firstOrNull { it.work.id == workId }?.work ?: return
        if (!publishState(_state.value.copy(workInfoLoading = true))) return
        _workInfoCandidates.value = null
        launchWorkInfo(candidates.requestId) {
            try {
                val current = library.observeWorkDetail(work.id).first()?.work
                if (!isCurrentWorkInfo(candidates.requestId, candidates.itemId, candidates.originalUrl)) return@launchWorkInfo
                if (current == null || current != work) {
                    notify("선택한 작품이 바뀌었어요. 정보를 다시 불러와 주세요.")
                } else {
                    applyWorkInfo(candidates, current)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (isCurrentWorkInfo(candidates.requestId, candidates.itemId, candidates.originalUrl)) {
                    notify("선택한 작품을 불러오지 못했어요. 다시 시도해 주세요.")
                }
            }
        }
    }

    private suspend fun applyWorkInfo(
        candidates: RegistrationWorkInfoCandidates,
        work: Work,
    ) {
        var uncommittedCover: String? = null
        val savedCoverName = work.coverFileName
        try {
            if (savedCoverName != null) {
                uncommittedCover = try {
                    covers.copySavedCover(savedCoverName)?.also(::trackTemporaryCover)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Log.w("Sekari", "Saved cover copy failed", error)
                    null
                }
            }
            if (!isCurrentWorkInfo(candidates.requestId, candidates.itemId, candidates.originalUrl)) return
            val before = _state.value.copy(workInfoLoading = false)
            val updated = reduceRegistration(before, RegistrationAction.ApplyWorkInfo(candidates.itemId, candidates.originalUrl, work))
            val source = updated.workInfoOverride ?: return
            if (!publishState(updated.copy(workInfoLoading = true))) return
            resetCoverSelection()
            val file = uncommittedCover?.let(covers::fileFor)
            if (file != null) {
                // This copy belongs to the draft even if the screen stops before the first decode.
                saved[PENDING_WORK_COVER] = file.name
                _coverPreview.value = RegistrationCoverPreview.Ready(null, file)
                uncommittedCover = null
            } else if (savedCoverName != null) {
                notify(WORK_COVER_UNAVAILABLE)
            }
            _linkInfoAction.value = RegistrationLinkInfoAction(candidates.requestId, source)
        } finally {
            uncommittedCover?.let { discardCover(it) }
        }
    }

    fun useLinkInfo(action: RegistrationLinkInfoAction) {
        if (_linkInfoAction.value != action || _state.value.inputLocked || _workChoice.value != null ||
            !isCurrentWorkInfo(action.requestId, action.source.itemId, action.source.originalUrl)
        ) {
            return
        }
        val updated = reduceRegistration(_state.value, RegistrationAction.UseLinkInfo(action.source))
        if (updated.workInfoOverride != null || !publishState(updated.copy(workInfoLoading = true))) return
        invalidateWorkInfo()
        resetCoverSelection()
        val item = updated.items.first { it.id == action.source.itemId }
        item.metadataResult
            ?.metadata
            ?.coverImageUrl
            ?.value
            ?.let { requestCover(item, it) }
        publishState(_state.value.copy(workInfoLoading = false))
    }

    private fun resetCoverSelection() {
        cancelLinkCover()
        selectCoverFile(null)
        _coverPreview.value = RegistrationCoverPreview.None
    }

    private fun pendingWorkCoverPreview(): RegistrationCoverPreview.Ready? =
        saved.get<String>(PENDING_WORK_COVER)?.let(covers::fileFor)?.let { RegistrationCoverPreview.Ready(null, it) }

    private fun requestCover(
        item: RegistrationItem,
        url: String,
    ) {
        if (pendingLinkCoverItem
                ?.metadataResult
                ?.metadata
                ?.coverImageUrl
                ?.value == url
        ) {
            pendingLinkCoverItem = item
            return
        }
        cancelLinkCover()
        pendingLinkCoverItem = item
        _coverPreview.value = RegistrationCoverPreview.Loading
        coverDownload = viewModelScope.launch {
            val cached = linkCoverFiles[url]
            if (cached != null && withContext(Dispatchers.IO) { cached.isFile }) {
                _coverPreview.value = RegistrationCoverPreview.Ready(url, cached)
                return@launch
            }
            val file = try {
                covers.loadPreview(url)?.also { trackTemporaryCover(it.name) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (!isActive) {
                discardCover(file?.name)
            } else if (file == null) {
                failLinkCover()
            } else {
                linkCoverFiles[url] = file
                _coverPreview.value = RegistrationCoverPreview.Ready(url, file)
            }
        }
    }

    private fun cancelLinkCover() {
        if (pendingLinkCoverItem == null) return
        pendingLinkCoverItem = null
        coverDownload?.cancel()
        coverDownload = null
        _coverPreview.value = pendingWorkCoverPreview() ?: RegistrationCoverPreview.None
    }

    private fun failLinkCover() {
        pendingLinkCoverItem = null
        _coverPreview.value = pendingWorkCoverPreview() ?: RegistrationCoverPreview.Failed
        if (coverFileName.value != null) notify("링크 표지를 불러오지 못해 기존 표지를 유지했어요.")
    }

    fun onCoverPreviewDecoded(
        preview: RegistrationCoverPreview.Ready,
        success: Boolean,
    ) {
        if (_saving.value || _closing.value || _coverPreview.value !== preview) return
        if (success) {
            pendingLinkCoverItem = null
            selectCoverFile(preview.file.name)
        } else if (preview.url == null) {
            selectCoverFile(null)
            _coverPreview.value = RegistrationCoverPreview.Failed
            notify(WORK_COVER_UNAVAILABLE)
        } else {
            linkCoverFiles.remove(preview.url)
            if (coverFileName.value != preview.file.name) viewModelScope.launch { discardCover(preview.file.name) }
            failLinkCover()
        }
    }

    private fun selectCoverFile(name: String?) {
        val previous = coverFileName.value
        val pending = saved.remove<String>(PENDING_WORK_COVER)
        coverFileName.value = name
        if (name == null) saved.remove<String>("selectedCover") else saved["selectedCover"] = name
        for (fileName in listOfNotNull(previous, pending).distinct()) {
            if (fileName != name && linkCoverFiles.values.none { it.name == fileName }) {
                viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { discardCover(fileName) }
            }
        }
    }

    private fun failMetadata(
        requestId: Long,
        message: String,
        resolvedShortLinkPlatforms: Map<String, Platform> = _state.value.resolvedShortLinkPlatforms,
    ) {
        if (isCurrentMetadataRequest(requestId)) {
            val itemId = (_state.value.metadata as RegistrationMetadataState.Loading).itemId
            val failed = reduceRegistration(_state.value, RegistrationAction.MetadataFailed(requestId, message))
            if (publishState(failed.copy(resolvedShortLinkPlatforms = resolvedShortLinkPlatforms, workInfoLoading = true))) {
                findWorkInfo(itemId)
            }
        }
    }

    private fun metadataTimeoutMessage(): String = KakaoWebViewResult.Failure(KakaoWebViewFailureReason.TIMEOUT).metadataFailureMessage()

    fun closeRegistration() {
        if (_saving.value || _closing.value) return
        finishRegistration()
    }

    private fun finishRegistration(): Job {
        _closing.value = true
        saved[CLOSING_COVER_FILES] = ArrayList(temporaryCoverNames)
        saved.remove<ArrayList<String>>("registrationDraft")
        cancelMetadata()
        coverRequest++
        return viewModelScope.launch {
            clearCover()
            currentCoroutineContext().ensureActive()
            saved[CLOSING_COVER_FILES] = ArrayList(temporaryCoverNames)
            _closed.value = true
        }
    }

    private suspend fun clearCover() {
        withContext(NonCancellable) {
            coverImport?.cancelAndJoin()
            cleanupMutex.withLock {
                _coverLoading.value = false
                for (name in clearCoverFiles()) discardCover(name)
            }
        }
    }

    private fun clearCoverFiles(): List<String> {
        linkCoverFiles.clear()
        coverFileName.value = null
        _coverPreview.value = RegistrationCoverPreview.None
        saved.remove<String>("selectedCover")
        saved.remove<String>(PENDING_WORK_COVER)
        return temporaryCoverNames.toList()
    }

    private fun trackTemporaryCover(name: String) {
        if (temporaryCoverNames.add(name) && saved.contains(CLOSING_COVER_FILES)) {
            // An import or download can return a file after cancellation has started.
            saved[CLOSING_COVER_FILES] = ArrayList(temporaryCoverNames)
        }
    }

    private suspend fun discardCover(fileName: String?) {
        if (fileName == null) return
        withContext(NonCancellable) {
            try {
                covers.delete(fileName)
                temporaryCoverNames.remove(fileName)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Log.w("Sekari", "Temporary cover cleanup failed", error)
            }
        }
    }

    private fun resetState() {
        coverRequest++
        _coverLoading.value = false
        cancelMetadata()
        _state.value = _state.value.resetDraft()
        saved.remove<ArrayList<String>>("registrationDraft")
        coverImport?.cancel()
        val names = clearCoverFiles()
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { for (name in names) discardCover(name) }
    }

    fun notify(value: String) {
        _message.value = value
    }

    fun clearMessage() {
        _message.value = null
    }
}
