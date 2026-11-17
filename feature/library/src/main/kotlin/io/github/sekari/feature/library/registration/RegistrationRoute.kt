package io.github.sekari.feature.library.registration

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun RegistrationRoute(
    snackbar: SnackbarHostState,
    onMessage: (String) -> Unit,
    onClose: () -> Unit,
) {
    val model: RegistrationViewModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val coverFile by model.coverFile.collectAsStateWithLifecycle()
    val coverLoading by model.coverLoading.collectAsStateWithLifecycle()
    val closing by model.closing.collectAsStateWithLifecycle()
    val closed by model.closed.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    LaunchedEffect(key1 = message) {
        message?.let {
            onMessage(it)
            model.clearMessage()
        }
    }
    LaunchedEffect(key1 = closed) {
        if (closed) onClose()
    }
    val picker =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(model::selectCover)
        }
    RegistrationScreen(
        state = state,
        coverFile = coverFile,
        coverLoading = coverLoading || closing,
        snackbar = snackbar,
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
