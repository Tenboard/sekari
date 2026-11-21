package io.github.sekari.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LibraryRoute(
    padding: PaddingValues,
    openUrl: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val model: LibraryViewModel = hiltViewModel()
    val items by model.items.collectAsStateWithLifecycle()
    val entries by model.entries.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val loading by model.loading.collectAsStateWithLifecycle()
    val loadError by model.loadError.collectAsStateWithLifecycle()
    var selectedEdition by rememberSaveable { mutableStateOf<Long?>(null) }
    LibraryScreen(
        items = items,
        search = search,
        loading = loading,
        error = loadError,
        padding = padding,
        onSearch = model::search,
        onEntry = { selectedEdition = it },
        onAdd = onAdd,
    )
    BackHandler(enabled = selectedEdition != null) {
        selectedEdition = null
    }
    entries.firstOrNull { it.edition.id == selectedEdition }?.let { entry ->
        LibraryEntrySheet(
            entry = entry,
            onDismiss = { selectedEdition = null },
            openUrl = openUrl,
        )
    }
}
