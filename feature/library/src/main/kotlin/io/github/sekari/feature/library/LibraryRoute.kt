package io.github.sekari.feature.library

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun LibraryRoute(
    snackbar: SnackbarHostState,
    openUrl: (String) -> Unit,
    onMessage: (String) -> Unit,
    content: @Composable (onAdd: () -> Unit, libraryContent: @Composable (PaddingValues) -> Unit) -> Unit,
) {
    val model: LibraryViewModel = viewModel()
    val entries by model.entries.collectAsStateWithLifecycle()
    LaunchedEffect(model.message) {
        model.message?.let {
            onMessage(it)
            model.clearMessage()
        }
    }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(model::selectCover)
        }
    if (model.registrationVisible) {
        CoverRegistration(
            model.coverFile,
            model.coverLoading,
            snackbar,
            onPickCover = {
                try {
                    picker.launch(arrayOf("image/*"))
                } catch (_: ActivityNotFoundException) {
                    model.notify("이미지를 선택할 앱이 없습니다.")
                }
            },
            onClose = { model.showRegistration(false) },
        )
    } else {
        var selectedEdition by rememberSaveable { mutableStateOf<Long?>(null) }
        // shortcut: 임시 shell slot은 Navigation 3 단계에서 destination 연결로 대체합니다.
        content({ model.showRegistration(true) }) { padding ->
            LibraryScreen(
                entries,
                model.search,
                model.loading,
                model.loadError,
                padding,
                model::search,
                { selectedEdition = it },
                { model.showRegistration(true) },
            )
        }
        BackHandler(selectedEdition != null) {
            selectedEdition = null
        }
        entries.firstOrNull { it.edition.id == selectedEdition }?.let { entry ->
            LibraryEntrySheet(entry, { selectedEdition = null }, openUrl)
        }
    }
}
