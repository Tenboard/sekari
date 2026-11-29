package io.github.sekari.feature.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LibraryRoute(
    padding: PaddingValues,
    onAdd: () -> Unit,
    onOpenWork: (Long) -> Unit,
) {
    val model: LibraryViewModel = hiltViewModel()
    val shelf by model.shelf.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    LibraryScreen(
        shelf = shelf,
        search = search,
        padding = padding,
        savedCoverFile = model::savedCoverFile,
        onSearch = model::search,
        onRefresh = model::refresh,
        onAdd = onAdd,
        onOpenWork = onOpenWork,
    )
}
