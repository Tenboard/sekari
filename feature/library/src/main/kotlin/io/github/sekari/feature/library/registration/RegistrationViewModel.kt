package io.github.sekari.feature.library.registration

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.metadata.CoverPreviewLoader
import io.github.sekari.data.metadata.KakaoPageTarget
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.metadata.WorkMetadataLookup
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewFailureReason
import io.github.sekari.feature.library.registration.metadata.KakaoWebViewResult
import io.github.sekari.feature.library.registration.metadata.RegistrationWebViewRequest
import io.github.sekari.feature.library.registration.metadata.metadataFailureMessage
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

@HiltViewModel
internal class RegistrationViewModel internal constructor(
    private val covers: CoverStorage,
    private val saved: SavedStateHandle,
    private val lookupMetadata: suspend (String) -> MetadataLookupResult,
    private val metadataTimeoutMillis: Long = 15_000,
    private val loadCoverPreview: suspend (String) -> File?,
    private val saveNewWork: suspend (NewWorkRequest) -> Long,
) : ViewModel() {
    @Inject
    constructor(
        covers: CoverStorage,
        saved: SavedStateHandle,
        lookup: WorkMetadataLookup,
        previewLoader: CoverPreviewLoader,
        library: LibraryRepository,
    ) : this(covers, saved, lookup::lookup, loadCoverPreview = previewLoader::load, saveNewWork = library::saveNewWork)

    private var coverImport: Job? = null
    private val coverJobs = mutableMapOf<String, Job>()
    private var coverPreviewUrl: String? = null
    private var unconfirmedAutoCover: WorkMetadataResult? = null
    private val lastDecodedCover = MutableStateFlow<RegistrationCoverPreview.Ready?>(null)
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
    private val _coverPreview = MutableStateFlow<RegistrationCoverPreview>(RegistrationCoverPreview.None)
    val coverPreview = _coverPreview.asStateFlow()
    private val _candidateCovers = MutableStateFlow<Map<String, RegistrationCoverPreview>>(emptyMap())
    val candidateCovers = _candidateCovers.asStateFlow()
    private val _coverLoading = MutableStateFlow(false)
    val coverLoading: StateFlow<Boolean> = _coverLoading.asStateFlow()
    val coverReadyForSave: StateFlow<Boolean> =
        combine(coverLoading, coverPreview, lastDecodedCover) { importing, preview, decoded ->
            !importing && preview != RegistrationCoverPreview.Loading && (preview !is RegistrationCoverPreview.Ready || preview === decoded)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()
    private val _closing = MutableStateFlow(false)
    val closing: StateFlow<Boolean> = _closing.asStateFlow()
    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed.asStateFlow()
    private val _message =
        MutableStateFlow<String?>(if (savedDraft != null && restoredDraft == null) "작성 중인 내용을 복원하지 못했어요. 다시 입력해 주세요." else null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        require(metadataTimeoutMillis > 0)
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

    fun selectCover(uri: Uri) {
        if (_saving.value || _coverLoading.value || _closing.value || _state.value.inputLocked) return
        val request = ++coverRequest
        _coverLoading.value = true
        coverImport =
            viewModelScope.launch {
                try {
                    val imported = covers.importCover(uri)
                    if (request != coverRequest) {
                        discardCover(imported)
                        return@launch
                    }
                    val previous = coverFileName.value
                    coverFileName.value = imported
                    clearCoverPreview(keepDecoded = true)
                    saved["selectedCover"] = imported
                    discardCover(previous)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    notify("표지를 읽지 못했습니다. 20MB 이하의 다른 이미지를 선택해 주세요.")
                } finally {
                    if (request == coverRequest) _coverLoading.value = false
                }
            }
    }

    fun createNewWorkRequest(): NewWorkRequest {
        check(!_closing.value) { "등록 화면을 닫고 있어요." }
        return _state.value.toNewWorkRequest(metadataCache)
    }

    suspend fun persistCurrentCover(): String? {
        check(!_closing.value && !_state.value.inputLocked) { "지금은 표지를 저장할 수 없어요." }
        val preview = _coverPreview.value
        check(!_coverLoading.value && preview != RegistrationCoverPreview.Loading) { "표지를 불러오는 중이에요." }
        val file = if (preview is RegistrationCoverPreview.Ready) {
            check(preview === lastDecodedCover.value) { "표지를 확인하는 중이에요." }
            preview.file
        } else {
            coverFileName.value?.let { checkNotNull(covers.fileFor(it)) { "선택한 표지를 찾을 수 없어요." } }
        }
        return file?.let { covers.persistCover(it) }
    }

    fun registerNewWork() {
        val form = _state.value
        if (_saving.value || _closing.value || form.inputLocked || form.showDiscardConfirmation) return
        _saving.value = true
        viewModelScope.launch {
            var uncommittedCover: String? = null
            try {
                val request = createNewWorkRequest()
                uncommittedCover = persistCurrentCover()
                currentCoroutineContext().ensureActive()
                // Once Room starts, keep its commit and the cover ownership change together.
                withContext(NonCancellable) {
                    saveNewWork(request.copy(coverFileName = uncommittedCover))
                    uncommittedCover = null
                    notify("새 작품을 등록했어요.")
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

    fun onAction(action: RegistrationAction) {
        if (_saving.value || _closing.value) return
        when (action) {
            is RegistrationAction.FetchMetadata -> {
                fetchMetadata(action.itemId)
                return
            }

            is RegistrationAction.ApplyCoverCandidate -> {
                val state = _state.value
                if (state.inputLocked || state.showDiscardConfirmation || _coverLoading.value) return
                val url = state
                    .conflictingMetadata(action.itemId, action.originalUrl)
                    ?.metadata
                    ?.coverImageUrl
                    ?.value ?: return
                if (_candidateCovers.value[url] is RegistrationCoverPreview.Ready) updateCoverPreview(url)
                return
            }

            is RegistrationAction.CandidateCoverDecodeFailed -> {
                if (_candidateCovers.value[action.preview.url] === action.preview) invalidateCover(action.preview)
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
        val updated =
            if (action == RegistrationAction.RequestClose && (coverFileName.value != null || _coverLoading.value)) {
                _state.value.copy(showDiscardConfirmation = true)
            } else {
                reduceRegistration(_state.value, action)
            }
        if (publishState(updated) && updated.closeRequested) closeRegistration()
    }

    private fun publishState(updated: RegistrationUiState): Boolean {
        val values = updated.toSavedValues()
        val fitsSavedState = registrationDraftFitsSavedState(values)
        if (!fitsSavedState) {
            val current = _state.value
            val inputChanged = updated.copy(metadata = current.metadata).toSavedValues() != current.toSavedValues()
            if (inputChanged) {
                _message.value = "작성 내용이 너무 길어요. 입력을 줄이거나 불필요한 플랫폼·범위를 삭제해 주세요."
                return false
            }
        }
        val previousTitle = _state.value.title
        _state.value = updated
        if (fitsSavedState) saved["registrationDraft"] = values
        val results = updated.items.mapNotNull { it.metadataResult }
        val urls = results.mapNotNull { it.metadata.coverImageUrl?.value }.toSet()
        if (coverPreviewUrl != null && (coverPreviewUrl !in urls || unconfirmedAutoCover?.hasTitleConflict(updated.title) == true)) {
            clearCoverPreview(keepDecoded = true)
        }
        for (url in _candidateCovers.value.keys - urls) {
            if (url != lastDecodedCover.value?.url) releaseCover(url)
        }
        if (previousTitle != updated.title) {
            for (result in results.filter { it.hasTitleConflict(updated.title) }) {
                val url = result.metadata.coverImageUrl?.value ?: continue
                if (url !in _candidateCovers.value) requestCover(url)
            }
        }
        return true
    }

    private fun fetchMetadata(itemId: Long) {
        if (_state.value.inputLocked || _coverLoading.value) return
        val requestId = ++metadataRequestId
        val started = reduceRegistration(_state.value, RegistrationAction.MetadataStarted(itemId, requestId))
        val loading = started.metadata as? RegistrationMetadataState.Loading ?: return
        if (!publishState(started)) return
        metadataCache[loading.url]?.let {
            applyMetadata(requestId, it)
            return
        }
        val deadline = SystemClock.elapsedRealtime() + metadataTimeoutMillis
        metadataJob =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val completed =
                        withTimeoutOrNull((deadline - SystemClock.elapsedRealtime()).milliseconds) {
                            val result = lookupMetadata(loading.url)
                            if (!isCurrentMetadataRequest(requestId)) return@withTimeoutOrNull
                            if (SystemClock.elapsedRealtime() >= deadline) {
                                failMetadata(requestId, metadataTimeoutMessage())
                                return@withTimeoutOrNull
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
        for ((url, job) in coverJobs.toMap()) {
            job.cancel()
            coverJobs.remove(url)
            if (_candidateCovers.value[url] == RegistrationCoverPreview.Loading) {
                _candidateCovers.value -= url
            }
        }
        val preview = _coverPreview.value
        if (preview is RegistrationCoverPreview.Loading || (preview is RegistrationCoverPreview.Ready && coverFileName.value != null)) {
            clearCoverPreview(keepDecoded = true)
        }
        metadataRequestId++
        _metadataWebViewRequest.value = null
        metadataResult?.cancel()
        metadataResult = null
        metadataJob?.cancel()
        metadataJob = null
        if (!_closing.value) publishState(reduceRegistration(_state.value, RegistrationAction.CancelMetadata))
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
        if (updated.metadata is RegistrationMetadataState.Loading || !publishState(updated)) {
            failMetadata(requestId, "불러온 정보를 입력란에 반영하지 못했어요.")
            return
        }
        metadataCache[result.originalUrl] = result
        if (updated.metadata is RegistrationMetadataState.Succeeded) {
            val url = result.metadata.coverImageUrl?.value ?: return
            if (result.hasTitleConflict(updated.title)) requestCover(url) else updateCoverPreview(url, automaticResult = result)
        }
    }

    private fun updateCoverPreview(
        url: String,
        automaticResult: WorkMetadataResult? = null,
    ) {
        if (url != coverPreviewUrl) {
            _coverPreview.value = RegistrationCoverPreview.Loading
            coverPreviewUrl = url
        }
        unconfirmedAutoCover = automaticResult.takeUnless { _coverPreview.value === lastDecodedCover.value }
        requestCover(url)
    }

    private fun requestCover(url: String) {
        if (url in coverJobs) return
        val cached = _candidateCovers.value[url] as? RegistrationCoverPreview.Ready
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            if (cached != null && withContext(Dispatchers.IO) { cached.file.isFile }) {
                publishCover(url, cached)
                return@launch
            }
            publishCover(url, RegistrationCoverPreview.Loading)
            val file = try {
                loadCoverPreview(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (!isActive) {
                discardCover(file?.name)
            } else {
                publishCover(url, if (file == null) RegistrationCoverPreview.Failed else RegistrationCoverPreview.Ready(url, file))
            }
        }
        coverJobs[url] = job
        job.invokeOnCompletion { coverJobs.remove(url, job) }
        job.start()
    }

    private fun publishCover(
        url: String,
        preview: RegistrationCoverPreview,
    ) {
        _candidateCovers.value += url to preview
        if (url != coverPreviewUrl) return
        if (preview is RegistrationCoverPreview.Ready) {
            val visible = _coverPreview.value as? RegistrationCoverPreview.Ready
            if (visible?.file != preview.file) _coverPreview.value = RegistrationCoverPreview.Ready(url, preview.file)
        } else {
            _coverPreview.value = preview
            if (preview == RegistrationCoverPreview.Failed && coverFileName.value != null) {
                notify("링크 표지를 불러오지 못해 직접 선택한 표지를 유지했어요.")
            }
        }
    }

    private fun clearCoverPreview(keepDecoded: Boolean) {
        coverPreviewUrl = null
        unconfirmedAutoCover = null
        _coverPreview.value = RegistrationCoverPreview.None
        if (!keepDecoded) lastDecodedCover.value = null
    }

    private fun releaseCover(url: String): Job? {
        coverJobs.remove(url)?.cancel()
        val file = (_candidateCovers.value[url] as? RegistrationCoverPreview.Ready)?.file
        _candidateCovers.value -= url
        return file?.let { viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { discardCover(it.name) } }
    }

    private fun invalidateCover(preview: RegistrationCoverPreview.Ready) {
        releaseCover(preview.url)
        if (lastDecodedCover.value?.file == preview.file) lastDecodedCover.value = null
        publishCover(preview.url, RegistrationCoverPreview.Failed)
    }

    fun onCoverPreviewDecoded(
        preview: RegistrationCoverPreview.Ready,
        success: Boolean,
    ) {
        if (_saving.value || _closing.value || _coverPreview.value !== preview) return
        if (!success) {
            invalidateCover(preview)
            return
        }
        unconfirmedAutoCover = null
        lastDecodedCover.value = preview
        val previous = coverFileName.value ?: return
        coverFileName.value = null
        saved.remove<String>("selectedCover")
        viewModelScope.launch { discardCover(previous) }
    }

    private fun failMetadata(
        requestId: Long,
        message: String,
    ) {
        if (isCurrentMetadataRequest(requestId)) {
            publishState(reduceRegistration(_state.value, RegistrationAction.MetadataFailed(requestId, message)))
        }
    }

    private fun metadataTimeoutMessage(): String = KakaoWebViewResult.Failure(KakaoWebViewFailureReason.TIMEOUT).metadataFailureMessage()

    fun closeRegistration() {
        if (_saving.value || _closing.value) return
        finishRegistration()
    }

    private fun finishRegistration(): Job {
        cancelMetadata()
        _closing.value = true
        // Discard synchronously so process death during cover cleanup cannot restore this draft.
        saved.remove<ArrayList<String>>("registrationDraft")
        coverRequest++
        return viewModelScope.launch {
            clearCover()
            currentCoroutineContext().ensureActive()
            _closed.value = true
        }
    }

    private suspend fun clearCover() {
        withContext(NonCancellable) {
            clearCoverPreview(keepDecoded = false)
            for (url in _candidateCovers.value.keys) releaseCover(url)?.join()
            coverImport?.cancelAndJoin()
            cleanupMutex.withLock {
                _coverLoading.value = false
                val previous = coverFileName.value
                coverFileName.value = null
                saved["selectedCover"] = null
                discardCover(previous)
            }
        }
    }

    private suspend fun discardCover(fileName: String?) {
        if (fileName == null) return
        withContext(NonCancellable) {
            try {
                covers.delete(fileName)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Log.w("Sekari", "Temporary cover cleanup failed", error)
            }
        }
    }

    private fun resetState() {
        val previousCover = coverFileName.value
        coverRequest++
        coverFileName.value = null
        clearCoverPreview(keepDecoded = false)
        for (url in _candidateCovers.value.keys) releaseCover(url)
        _coverLoading.value = false
        cancelMetadata()
        _state.value = RegistrationUiState()
        saved.remove<ArrayList<String>>("registrationDraft")
        saved.remove<String>("selectedCover")
        coverImport?.cancel()
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { discardCover(previousCover) }
    }

    fun notify(value: String) {
        _message.value = value
    }

    fun clearMessage() {
        _message.value = null
    }
}
