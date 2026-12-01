package io.github.sekari.feature.library.registration

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import io.github.sekari.feature.library.IncomingShareDialog
import io.github.sekari.feature.library.registration.metadata.RegistrationMetadataWebViewFactory
import io.github.sekari.feature.library.registration.metadata.RegistrationMetadataWebViewHost
import io.github.sekari.feature.library.registration.metadata.createRegistrationMetadataWebView
import io.github.sekari.ui.component.LoadingState

@Composable
fun RegistrationRoute(
    snackbar: SnackbarHostState,
    onMessage: (String) -> Unit,
    sharedText: String? = null,
    hasIncomingShare: Boolean = false,
    onKeepCurrentDraft: () -> Unit = {},
    onClose: () -> Unit,
) {
    val model: RegistrationViewModel = hiltViewModel()
    RegistrationContent(
        model = model,
        snackbar = snackbar,
        onMessage = onMessage,
        sharedText = sharedText,
        hasIncomingShare = hasIncomingShare,
        onKeepCurrentDraft = onKeepCurrentDraft,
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
    sharedText: String? = null,
    hasIncomingShare: Boolean = false,
    onKeepCurrentDraft: () -> Unit = {},
) {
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
    if (closing) {
        BackHandler {}
        LoadingState(label = "등록 화면 닫는 중")
        return
    }
    val state by model.state.collectAsStateWithLifecycle()
    val coverFile by model.coverFile.collectAsStateWithLifecycle()
    val coverPreview by model.coverPreview.collectAsStateWithLifecycle()
    val coverLoading by model.coverLoading.collectAsStateWithLifecycle()
    val coverReadyForSave by model.coverReadyForSave.collectAsStateWithLifecycle()
    val saving by model.saving.collectAsStateWithLifecycle()
    val workChoice by model.workChoice.collectAsStateWithLifecycle()
    val workInfoCandidates by model.workInfoCandidates.collectAsStateWithLifecycle()
    val linkInfoAction by model.linkInfoAction.collectAsStateWithLifecycle()
    val metadataRequest by model.metadataWebViewRequest.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = LocalActivity.current
    val hasManualInput = sharedText == null && (state.hasInput || coverFile != null || coverLoading)
    val canReplaceDraft = hasIncomingShare && !hasManualInput && !saving
    LaunchedEffect(key1 = canReplaceDraft) {
        if (canReplaceDraft) model.closeRegistration()
    }
    LaunchedEffect(
        key1 = model,
        key2 = sharedText,
    ) {
        if (sharedText != null && !hasIncomingShare) model.startSharedDraft(sharedText)
    }
    DisposableEffect(
        key1 = lifecycleOwner,
        key2 = model,
        key3 = activity,
    ) {
        fun cancelOnExit() {
            // A fold can recreate the Activity while the same registration and request are still active.
            if (activity?.isChangingConfigurations != true) model.cancelMetadata()
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) cancelOnExit()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            cancelOnExit()
        }
    }
    val canShowWorkInfo = !hasIncomingShare && !saving && !state.inputLocked && !state.showDiscardConfirmation && workChoice == null
    LaunchedEffect(
        model,
        snackbar,
        linkInfoAction,
        canShowWorkInfo,
    ) {
        val action = linkInfoAction ?: return@LaunchedEffect
        if (!canShowWorkInfo) return@LaunchedEffect
        try {
            val result = snackbar.showSnackbar(
                message = "같은 제목의 작품 정보를 불러왔어요",
                actionLabel = "링크 정보 사용",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) model.useLinkInfo(action)
        } finally {
            model.dismissLinkInfoAction(action)
        }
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
                hinge = registrationWindowHinge(),
                coverFile = coverFile,
                coverPreview = coverPreview,
                onCoverPreviewDecoded = model::onCoverPreviewDecoded,
                coverLoading = coverLoading,
                coverReadyForSave = coverReadyForSave,
                saving = saving,
                onCloseSharedDraft = if (sharedText != null) model::closeRegistration else null,
                snackbar = snackbar,
                onPickCover = {
                    try {
                        picker.launch(arrayOf("image/*"))
                    } catch (_: ActivityNotFoundException) {
                        model.notify("이미지를 선택할 앱이 없습니다.")
                    }
                },
                onFieldEdit = model::onFieldEdit,
                onAction = model::onFormAction,
            )
        }
    }
    if (hasIncomingShare && hasManualInput && !saving) {
        IncomingShareDialog(
            onDiscard = model::closeRegistration,
            onKeep = onKeepCurrentDraft,
        )
    } else if (!hasIncomingShare) {
        val choice = workChoice
        if (choice != null) {
            RegistrationWorkChoiceDialog(
                works = choice.works,
                coverFiles = choice.coverFiles,
                saving = saving,
                canAddToExistingWork = choice.canAddToExistingWork,
                onDismiss = model::dismissWorkChoice,
                onSaveAsNew = model::saveAsNewWork,
                onAdd = model::addToExistingWork,
            )
        } else if (canShowWorkInfo) {
            workInfoCandidates?.let { candidates ->
                RegistrationWorkInfoDialog(
                    candidates = candidates,
                    onDismiss = { model.dismissWorkInfoCandidates(candidates) },
                    onSelect = { model.selectWorkInfoCandidate(candidates, it) },
                )
            }
        }
    }
}
