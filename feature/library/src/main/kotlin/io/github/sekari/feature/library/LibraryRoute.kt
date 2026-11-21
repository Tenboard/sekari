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
    val items by model.items.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val loading by model.loading.collectAsStateWithLifecycle()
    val loadError by model.loadError.collectAsStateWithLifecycle()
    LibraryScreen(
        items = items,
        search = search,
        loading = loading,
        error = loadError,
        padding = padding,
        savedCoverFile = model::savedCoverFile,
        onSearch = model::search,
        onAdd = onAdd,
        onOpenWork = onOpenWork,
    )
}
