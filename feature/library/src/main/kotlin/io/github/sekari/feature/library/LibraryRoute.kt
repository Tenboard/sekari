package io.github.sekari.feature.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LibraryRoute(
    onAdd: () -> Unit,
    onOpenWork: (Long) -> Unit,
    onMessage: (String) -> Unit,
    scaffold: @Composable (selecting: Boolean, content: @Composable (PaddingValues) -> Unit) -> Unit,
) {
    val model: LibraryViewModel = hiltViewModel()
    val deletion: WorkDeletionViewModel = hiltViewModel()
    val deletionState by deletion.state.collectAsStateWithLifecycle()
    val selected by model.selected.collectAsStateWithLifecycle()
    val shelf by model.shelf.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    scaffold(selected != null) { padding ->
        LibraryScreen(
            shelf = shelf,
            search = search,
            padding = padding,
            savedCoverFile = model::savedCoverFile,
            onSearch = model::search,
            onRefresh = model::refresh,
            onAdd = onAdd,
            onOpenWork = onOpenWork,
            selected = selected,
            onStartSelection = model::startSelection,
            onToggleSelection = model::toggleSelection,
            onEndSelection = model::endSelection,
            onRequestDelete = deletion::request,
        )
    }
    WorkDeletionDialog(
        state = deletionState,
        model = deletion,
        savedCoverFile = model::savedCoverFile,
        onDeleted = { message ->
            model.endSelection()
            onMessage(message)
        },
    )
}
