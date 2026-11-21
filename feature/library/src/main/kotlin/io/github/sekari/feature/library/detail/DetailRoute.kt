package io.github.sekari.feature.library.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun DetailRoute(
    workId: Long,
    onClose: () -> Unit,
) {
    val model = hiltViewModel<DetailViewModel, DetailViewModel.Factory>(creationCallback = { it.create(workId) })
    val state by model.uiState.collectAsStateWithLifecycle()
    DetailScreen(
        state = state,
        savedCoverFile = model::savedCoverFile,
        onClose = onClose,
    )
}
