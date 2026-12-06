package io.github.sekari.feature.library.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sekari.data.ReadingHistoryEntry
import io.github.sekari.feature.library.SelectionTopBar
import io.github.sekari.feature.library.detail.openPlatformLink
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun HistoryRoute(
    onMessage: (String) -> Unit,
    activityOwner: ViewModelStoreOwner,
    scaffold: @Composable (Boolean, @Composable (PaddingValues) -> Unit) -> Unit,
) {
    // Keep the last Room result across tab visits. Selection and confirmation belong to this entry.
    val listModel: HistoryListViewModel = hiltViewModel(viewModelStoreOwner = activityOwner)
    val state by listModel.state.collectAsStateWithLifecycle()
    val model: HistoryViewModel = hiltViewModel()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var opening by remember { mutableStateOf<Job?>(null) }
    HistoryContent(
        state = state,
        model = model,
        scaffold = scaffold,
        onMessage = onMessage,
        cancelOpening = { opening?.cancel() },
    ) { visit ->
        opening?.cancel()
        opening = scope.launch {
            if (!openPlatformLink(context, visit.platform, visit.url, model::seriesContentId)) {
                onMessage("링크를 열 수 없습니다.")
            } else if (!model.recordReopen(visit)) {
                onMessage("링크는 열었지만 기록을 저장하지 못했어요.")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryContent(
    state: HistoryState,
    model: HistoryViewModel,
    scaffold: @Composable (Boolean, @Composable (PaddingValues) -> Unit) -> Unit,
    onMessage: (String) -> Unit,
    cancelOpening: () -> Unit,
    onOpen: (ReadingHistoryEntry) -> Unit,
) {
    val selected by model.selected.collectAsStateWithLifecycle()
    val deletion by model.deletion.collectAsStateWithLifecycle()
    val selecting = selected.isNotEmpty()
    BackHandler(
        enabled = selecting && deletion == null,
        onBack = model::endSelection,
    )
    scaffold(selecting) { padding ->
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding),
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (selecting) {
                    SelectionTopBar(
                        count = selected.size,
                        onClose = model::endSelection,
                        onDelete = {
                            model.requestDeletion(
                                (state as? HistoryState.Ready)
                                    ?.visits
                                    .orEmpty()
                                    .map { it.entry }
                                    .filter { it.workId in selected },
                            )
                        },
                    )
                } else {
                    TopAppBar(title = { Text(text = "기록") })
                }
            },
        ) { innerPadding ->
            HistoryScreen(
                state = state,
                padding = innerPadding,
                savedCoverFile = model::savedCoverFile,
                selected = selected,
                onToggle = {
                    cancelOpening()
                    model.toggleSelection(it)
                },
                onDelete = {
                    cancelOpening()
                    model.requestDeletion(listOf(it))
                },
                onOpen = onOpen,
            )
        }
    }
    when (val request = deletion) {
        is HistoryDeletion.Confirming -> HistoryDeletionDialog(
            request = request,
            savedCoverFile = model::savedCoverFile,
            onDismiss = model::dismissDeletion,
            onConfirm = model::confirmDeletion,
        )

        HistoryDeletion.Changed -> LaunchedEffect(key1 = request) {
            if (model.consumeChangedDeletion()) onMessage("기록이 변경되어 삭제하지 않았어요.")
        }

        null -> Unit
    }
}
