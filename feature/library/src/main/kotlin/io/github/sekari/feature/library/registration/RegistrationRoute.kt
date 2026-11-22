package io.github.sekari.feature.library.registration

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sekari.feature.library.registration.metadata.RegistrationMetadataWebViewFactory
import io.github.sekari.feature.library.registration.metadata.RegistrationMetadataWebViewHost
import io.github.sekari.feature.library.registration.metadata.createRegistrationMetadataWebView

@Composable
fun RegistrationRoute(
    snackbar: SnackbarHostState,
    onMessage: (String) -> Unit,
    onClose: () -> Unit,
) {
    val model: RegistrationViewModel = hiltViewModel()
    RegistrationContent(
        model = model,
        snackbar = snackbar,
        onMessage = onMessage,
        onClose = onClose,
    )
}

@Composable
internal fun RegistrationContent(
    model: RegistrationViewModel,
    snackbar: SnackbarHostState,
    onMessage: (String) -> Unit,
    onClose: () -> Unit,
    createMetadataWebView: RegistrationMetadataWebViewFactory = ::createRegistrationMetadataWebView,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val coverFile by model.coverFile.collectAsStateWithLifecycle()
    val coverPreview by model.coverPreview.collectAsStateWithLifecycle()
    val coverLoading by model.coverLoading.collectAsStateWithLifecycle()
    val coverReadyForSave by model.coverReadyForSave.collectAsStateWithLifecycle()
    val saving by model.saving.collectAsStateWithLifecycle()
    val closing by model.closing.collectAsStateWithLifecycle()
    val closed by model.closed.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val workChoice by model.workChoice.collectAsStateWithLifecycle()
    val metadataRequest by model.metadataWebViewRequest.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(
        key1 = lifecycleOwner,
        key2 = model,
    ) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) model.cancelMetadata()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            model.cancelMetadata()
        }
    }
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
    Box(modifier = Modifier.fillMaxSize()) {
        metadataRequest?.takeIf { it.requestId == (state.metadata as? RegistrationMetadataState.Loading)?.requestId }?.let { request ->
            key(request.requestId) {
                RegistrationMetadataWebViewHost(
                    request = request,
                    onResult = { model.onMetadataWebViewResult(request.requestId, it) },
                    createWebView = createMetadataWebView,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            RegistrationScreen(
                state = state,
                coverFile = coverFile,
                coverPreview = coverPreview,
                onCoverPreviewDecoded = model::onCoverPreviewDecoded,
                coverLoading = coverLoading || closing,
                coverReadyForSave = coverReadyForSave,
                saving = saving,
                onRegister = model::registerNewWork,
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
    }
    workChoice?.let { choice ->
        RegistrationWorkChoiceDialog(
            works = choice.works,
            coverFiles = choice.coverFiles,
            saving = saving,
            canAddToExistingWork = choice.canAddToExistingWork,
            onDismiss = model::dismissWorkChoice,
            onSaveAsNew = model::saveAsNewWork,
            onAdd = model::addToExistingWork,
        )
    }
}
