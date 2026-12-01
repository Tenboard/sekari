package io.github.sekari.feature.library.registration

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.data.model.Platform
import io.github.sekari.domain.model.countDistinctOwnedNumbers
import io.github.sekari.feature.library.rememberSkeletonProgress
import io.github.sekari.ui.theme.SekariTheme
import java.io.File

@Composable
private fun <T> rememberFormSection(content: @Composable (T) -> Unit): @Composable (T) -> Unit {
    val latest by rememberUpdatedState(content)
    return remember { movableContentOf { value: T -> latest(value) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RegistrationScreen(
    state: RegistrationUiState,
    coverFile: File?,
    coverLoading: Boolean,
    snackbar: SnackbarHostState,
    onPickCover: () -> Unit,
    coverPreview: RegistrationCoverPreview = RegistrationCoverPreview.None,
    onCoverPreviewDecoded: (RegistrationCoverPreview.Ready, Boolean) -> Unit = { _, _ -> },
    coverReadyForSave: Boolean = true,
    saving: Boolean = false,
    onCloseSharedDraft: (() -> Unit)? = null,
    hinge: RegistrationHinge? = null,
    onFieldEdit: (RegistrationFieldEdit) -> String?,
    onAction: (RegistrationAction, RegistrationFormInput?) -> RegistrationTextValues?,
) {
    val fields = rememberRegistrationFormFields(onEdit = onFieldEdit)
    val send: (RegistrationAction) -> Unit = { action ->
        val input = when (action) {
            RegistrationAction.Register, is RegistrationAction.FetchMetadata, RegistrationAction.RequestClose -> fields.read(state)
            else -> null
        }
        onAction(action, input)?.let(fields::accept)
    }
    val shared = onCloseSharedDraft != null
    val shimmer = if (state.lookingUp) rememberSkeletonProgress() else null
    val validation = remember(state) { state.validation }
    val enabled = !state.inputLocked && !saving
    var commonExpanded by rememberSaveable { mutableStateOf(true) }
    var showTabletopPlatforms by rememberSaveable { mutableStateOf(true) }
    var requestedPlatformId by rememberSaveable { mutableStateOf<Long?>(null) }
    val singleScroll = rememberScrollState()
    val commonScroll = rememberScrollState()
    val platformScroll = rememberScrollState()
    val lastHeader = remember { BringIntoViewRequester() }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.PartiallyExpanded,
        enabledValues = setOf(SheetValue.PartiallyExpanded, SheetValue.Expanded),
    )
    LaunchedEffect(key1 = state.lookingUp) {
        if (state.lookingUp) {
            commonExpanded = true
            singleScroll.scrollTo(0)
            commonScroll.scrollTo(0)
        }
    }
    val formState = rememberSaveableStateHolder()
    val commonFields = rememberFormSection { expanded: Boolean ->
        formState.SaveableStateProvider(key = "common") {
            RegistrationCommonFields(
                state = state,
                validation = validation,
                commonExpanded = expanded,
                enabled = enabled,
                shimmer = shimmer,
                fields = fields,
                onAction = send,
            )
        }
    }
    val currentPlatforms by rememberUpdatedState<@Composable () -> Unit> {
        formState.SaveableStateProvider(key = "platforms") {
            RegistrationPlatformFields(
                state = state,
                validation = validation,
                enabled = enabled,
                fetchEnabled = !coverLoading,
                lastHeader = lastHeader,
                fields = fields,
                onAction = send,
            )
        }
    }
    val platformFields = remember { movableContentOf { currentPlatforms() } }
    val coverPicker = rememberFormSection { coverModifier: Modifier ->
        RegistrationCoverPicker(
            file = coverFile,
            title = state.title,
            preview = coverPreview,
            inputLocked = state.inputLocked,
            shimmer = shimmer,
            coverLoading = coverLoading,
            enabled = !saving,
            onPickCover = onPickCover,
            onCoverPreviewDecoded = onCoverPreviewDecoded,
            modifier = coverModifier,
        )
    }
    val hero: @Composable () -> Unit = {
        RegistrationHero(
            state = state,
            emptyTitle = if (shared) "제목 미입력" else "새 작품",
            shimmer = shimmer,
            cover = coverPicker,
        )
    }
    val commonHeader: @Composable () -> Unit = {
        RegistrationCommonHeader(
            expanded = commonExpanded,
            onToggle = { commonExpanded = !commonExpanded },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    val lookupStatus: @Composable () -> Unit = {
        RegistrationLookupStatus(
            state = state,
            onAction = send,
        )
    }
    val singleForm: @Composable () -> Unit = {
        lookupStatus()
        commonFields(commonExpanded)
        Spacer(modifier = Modifier.height(if (commonExpanded) 22.dp else 4.dp))
        platformFields()
    }
    val close: () -> Unit = {
        if (onCloseSharedDraft != null) onCloseSharedDraft() else send(RegistrationAction.RequestClose)
    }
    BackHandler { if (!saving) close() }
    val topBar: @Composable () -> Unit = {
        TopAppBar(
            title = { Text(text = if (shared) "공유한 작품" else "작품 추가") },
            actions = {
                if (shared) {
                    TextButton(
                        onClick = close,
                        enabled = !saving,
                        modifier = Modifier.testTag("cancelSharedDraft"),
                    ) { Text(text = "취소") }
                } else {
                    TextButton(
                        onClick = {
                            commonExpanded = true
                            requestedPlatformId = null
                            send(RegistrationAction.Reset)
                        },
                        enabled = !saving,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .semantics { contentDescription = "작품 초기화" },
                    ) { Text(text = "초기화") }

                    TextButton(
                        onClick = close,
                        enabled = !saving,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .semantics { contentDescription = "작품 추가 닫기" },
                    ) { Text(text = "닫기") }
                }
            },
        )
    }

    RegistrationViewport(hinge = hinge) { panes ->
        val fieldFocus = LocalRegistrationFieldFocus.current
        val layout = panes?.javaClass
        val editing = remember(layout) { fieldFocus.editingTag }
        val keyboardVisible = WindowInsets.isImeVisible
        val keepKeyboardHidden = remember(layout) { fieldFocus.shouldKeepKeyboardHidden(keyboardVisible) }
        LaunchedEffect(key1 = layout) {
            if (editing != null && fieldFocus.prepareRestore(editing, keepKeyboardHidden)) {
                val editingCommon = editing == "registrationTitle" || editing == "registrationAuthor"
                if (editingCommon) commonExpanded = true
                if (panes is RegistrationPanes.Tabletop) showTabletopPlatforms = !editingCommon
            }
        }
        val actions: @Composable () -> Unit = {
            RegistrationActions(
                snackbar = snackbar,
                canAdd = enabled,
                canSave = enabled && !coverLoading && coverReadyForSave && validation.isValid,
                saving = saving,
                onAdd = {
                    requestedPlatformId = state.nextId
                    showTabletopPlatforms = true
                    send(RegistrationAction.AddItem)
                },
                onSave = { send(RegistrationAction.Register) },
                panes = panes as? RegistrationPanes.SideBySide,
            )
        }
        val pendingId = requestedPlatformId
        val addedId = state.items
            .lastOrNull()
            ?.id
            ?.takeIf { pendingId != null && it >= pendingId }
        LaunchedEffect(
            key1 = addedId,
            key2 = panes == null && !shared,
        ) {
            if (addedId != null) {
                if (panes == null && !shared && sheetState.hasExpandedState) sheetState.expand()
                lastHeader.bringIntoView()
                if (requestedPlatformId == pendingId) requestedPlatformId = null
            }
        }
        if (panes is RegistrationPanes.Tabletop) {
            TabletopRegistrationForm(
                panes = panes,
                showPlatforms = showTabletopPlatforms,
                onSelect = { showTabletopPlatforms = it },
                commonScroll = commonScroll,
                platformScroll = platformScroll,
                topBar = topBar,
                hero = hero,
                lookupStatus = lookupStatus,
                common = { commonFields(true) },
                platforms = platformFields,
                actions = actions,
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                topBar()
                Box(modifier = Modifier.weight(1f)) {
                    when {
                        panes is RegistrationPanes.SideBySide -> {
                            WideRegistrationForm(
                                panes = panes,
                                commonScroll = commonScroll,
                                platformScroll = platformScroll,
                                common = {
                                    hero()
                                    Spacer(modifier = Modifier.height(8.dp))
                                    commonHeader()
                                    lookupStatus()
                                    commonFields(commonExpanded)
                                },
                                platforms = platformFields,
                            )
                        }

                        shared -> {
                            RegistrationScrollColumn(
                                scroll = singleScroll,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 20.dp)
                                    .testTag("registrationForm"),
                            ) {
                                hero()
                                Spacer(modifier = Modifier.height(12.dp))
                                commonHeader()
                                singleForm()
                            }
                        }

                        else -> {
                            DirectRegistrationSheet(
                                state = state,
                                sheetState = sheetState,
                                scroll = singleScroll,
                                commonExpanded = commonExpanded,
                                onToggleCommon = { commonExpanded = !commonExpanded },
                                shimmer = shimmer,
                                saving = saving,
                                coverPicker = coverPicker,
                                form = singleForm,
                            )
                        }
                    }
                }
                actions()
            }
        }
    }
    if (state.showDiscardConfirmation) {
        AlertDialog(
            onDismissRequest = { send(RegistrationAction.DismissClose) },
            title = { Text(text = "입력한 내용을 버릴까요?") },
            text = { Text(text = "아직 등록하지 않은 정보와 선택한 표지가 지워져요.") },
            confirmButton = {
                TextButton(
                    onClick = { send(RegistrationAction.ConfirmClose) },
                    modifier = Modifier.testTag("discardRegistration"),
                ) { Text(text = "버리고 닫기") }
            },
            dismissButton = {
                TextButton(
                    onClick = { send(RegistrationAction.DismissClose) },
                    modifier = Modifier.testTag("keepRegistration"),
                ) { Text(text = "계속 입력") }
            },
        )
    }
}

internal fun registrationPlatformSummaries(items: List<RegistrationItem>): List<String> =
    items
        .filter { it.platform != Platform.UNKNOWN }
        .groupBy { it.platform }
        .entries
        .map { (platform, platformItems) ->
            val counts = RegistrationUnit.entries.mapNotNull { unit ->
                val ranges = platformItems.filter { it.unit == unit }.flatMap { it.ranges }.mapNotNull { it.toNumberRange() }
                if (ranges.isEmpty()) null else "${ranges.countDistinctOwnedNumbers()}${unit.label}"
            }
            if (counts.isEmpty()) platform.label else "${platform.label} ${counts.joinToString(", ")}"
        }

@Preview(name = "표지 중심 등록", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun RegistrationScreenPreview() {
    val state = RegistrationUiState()
    SekariTheme(darkTheme = false) {
        RegistrationScreen(
            state = state,
            coverFile = null,
            coverLoading = false,
            snackbar =
                remember {
                    SnackbarHostState()
                },
            onPickCover = {},
            onFieldEdit = { state.textValue(it.key) },
            onAction = { _, _ -> null },
        )
    }
}
