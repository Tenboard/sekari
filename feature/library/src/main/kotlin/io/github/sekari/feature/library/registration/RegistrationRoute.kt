package io.github.sekari.feature.library.registration

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel

@Composable
fun RegistrationRoute(
    snackbar: SnackbarHostState,
    onMessage: (String) -> Unit,
    onClose: () -> Unit,
) {
    val model: RegistrationViewModel = hiltViewModel()
    LaunchedEffect(model.message) {
        model.message?.let {
            onMessage(it)
            model.clearMessage()
        }
    }
    LaunchedEffect(model.closed) {
        if (model.closed) onClose()
    }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(model::selectCover)
        }
    RegistrationScreen(
        model.state,
        model.coverFile,
        model.coverLoading || model.closing,
        snackbar,
        onPickCover = {
            try {
                picker.launch(arrayOf("image/*"))
            } catch (_: ActivityNotFoundException) {
                model.notify("이미지를 선택할 앱이 없습니다.")
            }
        },
        onAction = model::onAction,
    )
}
