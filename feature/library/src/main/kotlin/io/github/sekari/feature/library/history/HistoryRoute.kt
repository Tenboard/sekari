package io.github.sekari.feature.library.history

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sekari.feature.library.detail.openPlatformLink
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun HistoryRoute(
    padding: PaddingValues,
    onMessage: (String) -> Unit,
    activityOwner: ViewModelStoreOwner,
) {
    // Switching home tabs removes the history entry. Keep its last Room result for the return visit.
    val model: HistoryViewModel = hiltViewModel(viewModelStoreOwner = activityOwner)
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var opening by remember { mutableStateOf<Job?>(null) }
    HistoryScreen(
        state = state,
        padding = padding,
        savedCoverFile = model::savedCoverFile,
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
