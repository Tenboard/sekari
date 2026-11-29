package io.github.sekari.feature.library.merge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sekari.data.Work
import io.github.sekari.data.repository.MergeChoice
import io.github.sekari.feature.library.IncomingShareDialog
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.feature.library.limitedLibrarySearch
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import java.io.File

@Composable
fun WorkMergeRoute(
    workId: Long,
    operationId: String,
    shareRejections: ShareRejectionQueue,
    incomingShareId: String?,
    onKeepComparison: () -> Unit,
    onOpenShare: () -> Unit,
    active: Boolean,
    onClose: () -> Unit,
    onOpenWork: (Long) -> Unit,
) {
    val model = hiltViewModel<WorkMergeViewModel, WorkMergeViewModel.Factory>(
        creationCallback = { it.create(workId, operationId) },
    )
    val state by model.uiState.collectAsStateWithLifecycle()
    val page = state.page
    val candidates = if (page is MergePage.Choose) model.candidates.collectAsStateWithLifecycle().value else null
    if (active && incomingShareId != null) {
        MergeIncomingShare(
            shareId = incomingShareId,
            state = state,
            onKeep = { model.ifIdle(page, onKeepComparison) },
            onOpen = { model.ifIdle(page, onOpenShare) },
        )
    }
    val back = { model.back(onClose, onOpenWork) }
    BackHandler(
        enabled = active,
        onBack = back,
    )
    WorkMergeScreen(
        workId = workId,
        state = state,
        snackbarHost = {
            if (active && (page != MergePage.Opening || state.error != null)) {
                val pageKey = (page as? MergePage.Compare)?.pair?.secondId ?: page.javaClass.name
                key(pageKey) { MergeShareRejectionHost(incoming = shareRejections) }
            }
        },
        candidates = candidates,
        onRetryCandidates = model::retryCandidates,
        savedCoverFile = model::savedCoverFile,
        onBack = back,
        onCancel = { model.cancelComparison(onClose) },
        onSelect = model::select,
        onMerge = model::merge,
        onChoice = model::chooseInfo,
        onOpenWork = { id -> model.ifIdle { onOpenWork(id) } },
    )
}

@Composable
private fun MergeShareRejectionHost(incoming: ShareRejectionQueue) {
    val snackbar = remember { SnackbarHostState() }
    val waiting = rememberSaveable(saver = listSaver(save = { it.pendingReasons() }, restore = ::ShareRejectionQueue)) {
        ShareRejectionQueue()
    }
    LaunchedEffect(key1 = incoming) { incoming.deliverTo(waiting::add) }
    LaunchedEffect(key1 = snackbar) {
        while (true) snackbar.showSnackbar(message = waiting.awaitFirst())
    }
    SnackbarHost(hostState = snackbar) { notice ->
        // Keep the reason restorable until its snackbar enters the composition.
        LaunchedEffect(key1 = notice) { waiting.consumeFirst() }
        Snackbar(snackbarData = notice)
    }
}

@Composable
internal fun MergeIncomingShare(
    shareId: String,
    state: MergeUiState,
    onKeep: () -> Unit,
    onOpen: () -> Unit,
) {
    if (state.busy) return
    when (state.page) {
        // A failed read leaves us here until we can identify the saved comparison or committed result.
        MergePage.Opening -> {}

        is MergePage.Compare -> {
            IncomingShareDialog(
                onDiscard = onOpen,
                onKeep = onKeep,
                title = "합치기를 취소하고 공유한 작품을 열까요?",
                keepLabel = "취소",
                discardLabel = "확인",
            )
        }

        is MergePage.Choose, is MergePage.Merged -> {
            LaunchedEffect(
                key1 = shareId,
                key2 = state.page,
            ) { onOpen() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkMergeScreen(
    workId: Long,
    state: MergeUiState,
    snackbarHost: @Composable () -> Unit,
    candidates: Result<List<Work>>?,
    onRetryCandidates: () -> Unit,
    savedCoverFile: (String) -> File?,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onSelect: (Long) -> Unit,
    onChoice: (MergeChoice) -> Unit,
    onMerge: () -> Unit,
    onOpenWork: (Long) -> Unit,
) {
    val page = state.page
    val enabled = !state.busy
    var search by rememberSaveable { mutableStateOf("") }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = snackbarHost,
        topBar = {
            TopAppBar(
                title = { Text(text = page.title()) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        enabled = enabled,
                    ) {
                        AppIcon(
                            symbol = AppSymbol.BACK,
                            description = "뒤로 가기",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            key(page::class) {
                val listState = rememberLazyListState()
                LaunchedEffect(key1 = state.error) {
                    if (state.error != null) listState.scrollToItem(index = 0)
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("workMergeList"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    state.error?.let { error ->
                        item {
                            Column {
                                MergeNotice(text = error.message)
                                TextButton(
                                    onClick = error.retry,
                                    enabled = enabled,
                                ) { Text(text = "현재 내용 다시 확인") }
                            }
                        }
                    }
                    when (page) {
                        MergePage.Opening -> {}

                        is MergePage.Choose -> {
                            item { MergeHeading(text = "현재 작품") }
                            item {
                                MergeSnapshotView(
                                    snapshot = page.source.snapshot,
                                    missingCovers = page.source.missingCovers,
                                    savedCoverFile = savedCoverFile,
                                )
                            }
                            item {
                                OutlinedTextField(
                                    value = search,
                                    onValueChange = { search = it.limitedLibrarySearch() },
                                    label = { Text(text = "내 서재에서 제목 검색") },
                                    singleLine = true,
                                    enabled = enabled,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("workMergeSearch"),
                                )
                            }
                            page.notice?.let { notice -> item { MergeNotice(text = notice) } }
                            when {
                                candidates == null -> {
                                    item { LinearProgressIndicator() }
                                }

                                candidates.isFailure -> {
                                    item {
                                        MergeNotice(text = "서재 목록을 불러오지 못했어요.")
                                        TextButton(
                                            onClick = onRetryCandidates,
                                            enabled = enabled,
                                        ) { Text(text = "목록 다시 불러오기") }
                                    }
                                }

                                else -> {
                                    val query = search.trim()
                                    val matches = candidates.getOrThrow().filter {
                                        it.id != workId &&
                                            it.title.contains(query, ignoreCase = true)
                                    }
                                    if (matches.isEmpty()) item { Text(text = "선택할 작품이 없어요.") }
                                    items(
                                        items = matches,
                                        key = Work::id,
                                    ) { work ->
                                        MergeCandidate(
                                            work = work,
                                            file = work.coverFileName?.let(savedCoverFile),
                                            enabled = enabled,
                                            onClick = { onSelect(work.id) },
                                        )
                                    }
                                }
                            }
                        }

                        is MergePage.Compare -> {
                            item {
                                CompareWorks(
                                    pair = page.pair,
                                    enabled = enabled && state.error == null,
                                    savedCoverFile = savedCoverFile,
                                    choice = page.choice,
                                    onChoice = onChoice,
                                    onMerge = onMerge,
                                )
                            }
                            item {
                                TextButton(
                                    onClick = onCancel,
                                    enabled = state.canCancelComparison,
                                ) { Text(text = "취소") }
                            }
                        }

                        is MergePage.Merged -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    MergeHeading(text = "한 작품으로 합쳤어요")
                                    page.result?.let { result ->
                                        MergeSnapshotView(
                                            snapshot = result.snapshot,
                                            missingCovers = result.missingCovers,
                                            savedCoverFile = savedCoverFile,
                                        )
                                    }
                                    Button(
                                        onClick = { onOpenWork(page.keptWorkId) },
                                        enabled = enabled,
                                    ) { Text(text = "작품 정보 보기") }
                                }
                            }
                        }
                    }
                }
            }
            if (state.busy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

private fun MergePage.title(): String = if (this is MergePage.Merged) "합치기 결과" else "다른 작품과 합치기"

@Composable
internal fun MergeNotice(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
