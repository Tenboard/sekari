package io.github.sekari.feature.library.detail

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.domain.model.HoldingGrouping
import io.github.sekari.domain.model.HoldingRow
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.domain.model.PlatformLinkOption
import io.github.sekari.domain.model.holdingRows
import io.github.sekari.domain.model.platformLinkOptions
import io.github.sekari.domain.model.summarizeOwnedRanges
import io.github.sekari.feature.library.IncomingShareDialog
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.feature.library.ShareRejectionSnackbarHost
import io.github.sekari.feature.library.WorkDetailHeader
import io.github.sekari.feature.library.kindLabel
import io.github.sekari.feature.library.platformLabel
import io.github.sekari.feature.library.rangeLabel
import io.github.sekari.feature.library.rememberPendingShareRejections
import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private class OpeningPlatformLink(
    val row: HoldingRow,
)

@Composable
internal fun DetailScreen(
    state: DetailState,
    savedCoverFile: (String) -> File?,
    onClose: () -> Unit,
    onAddRange: (editionId: Long, linkId: Long, range: LongRange) -> Unit,
    onAddPlatform: (
        unit: LibraryHoldingUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ) -> Unit,
    onUpdateWorkInfo: (edit: WorkInfoEdit, replacementCover: Uri?) -> Unit,
    onOpenLink: suspend (platform: String, url: String) -> Boolean,
    onLinkOpened: suspend (title: String, link: PlatformLinkOption, selectionLabel: String?) -> Boolean = { _, _, _ -> true },
    recentRangeId: Long? = null,
    onAddNext: (NextHoldingRequest) -> Unit = {},
    onUndoNext: (AddedHolding) -> Unit = {},
    onAddFirstRange: (editionId: Long, linkId: Long, range: LongRange, unit: LibraryHoldingUnit?) -> Unit = { _, _, _, _ -> },
    onUpdateHoldingRange: (
        editionId: Long,
        linkId: Long,
        originals: List<LibraryHoldingRange>,
        range: LongRange,
    ) -> Unit = { _, _, _, _ -> },
    onUpdatePlatformLink: (editionId: Long, linkId: Long, expectedUrl: String?, rawInput: String) -> Unit = { _, _, _, _ -> },
    saveState: DetailSaveState = DetailSaveState.Idle,
    onClearSaveResult: (DetailSaveState) -> Unit = {},
    grouping: HoldingGrouping = HoldingGrouping.RANGE,
    onGroupingChange: (HoldingGrouping) -> Unit = {},
    groupingError: String? = null,
    onClearGroupingError: () -> Unit = {},
    hasIncomingShare: Boolean = false,
    onKeepCurrentDraft: () -> Unit = {},
    onMerge: (() -> Unit)? = null,
    onRequestDelete: (LibraryCardSummary) -> Unit = {},
    shareRejections: ShareRejectionQueue? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    val pendingRejections = rememberPendingShareRejections(incoming = shareRejections)
    val scope = rememberCoroutineScope()
    var openLinkJob by remember { mutableStateOf<Job?>(null) }
    var openingLink by remember { mutableStateOf<OpeningPlatformLink?>(null) }
    val detail = (state as? DetailState.Ready)?.detail
    val unitHoldings = remember(detail?.unitHoldings) {
        detail?.unitHoldings.orEmpty().sortedBy { it.unit?.ordinal ?: Int.MAX_VALUE }
    }
    var selectedEditionId by rememberSaveable { mutableStateOf<Long?>(null) }
    val edition = unitHoldings.find { it.id == selectedEditionId } ?: unitHoldings.firstOrNull()
    val unitLabel = when (edition?.unit) {
        LibraryHoldingUnit.VOLUME -> "권"
        LibraryHoldingUnit.EPISODE -> "화"
        null -> "편"
    }
    val hasPlatformItems = edition?.holdingsByPlatform?.values?.any { it.isNotEmpty() } == true
    val canAddRange = edition?.unit != null && hasPlatformItems
    var editingEditionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var activeEdit by rememberSaveable { mutableStateOf<DetailEdit?>(null) }
    var editingWorkId by rememberSaveable { mutableStateOf<Long?>(null) }
    var nextLinkIds by rememberSaveable { mutableStateOf(longArrayOf()) }
    val workId = detail?.summary?.workId
    var added by remember(workId) { mutableStateOf<AddedHolding?>(null) }

    val openEditor: (DetailEdit) -> Unit = { edit ->
        added = null
        editingWorkId = workId
        if (edit != DetailEdit.WORK_INFO) {
            editingEditionId = edition?.id
            selectedEditionId = editingEditionId
        }
        activeEdit = edit
    }

    val editingSelectedEdition = edition != null && edition.id == editingEditionId
    val editorToShow = activeEdit?.takeIf { edit ->
        detail != null && editingWorkId == workId && when (edit) {
            DetailEdit.WORK_INFO -> true
            DetailEdit.PLATFORM -> editingEditionId == null || editingSelectedEdition
            DetailEdit.ADD_RANGE, DetailEdit.ADD_NEXT -> canAddRange && editingSelectedEdition
            DetailEdit.UNDO_NEXT -> false
            DetailEdit.EDIT_RANGE, DetailEdit.EDIT_LINK -> editingSelectedEdition
        }
    }
    val waitingForEditorData = activeEdit != null && state == DetailState.Loading
    var choosingGrouping by rememberSaveable(workId) { mutableStateOf(false) }
    LaunchedEffect(key1 = saveState) {
        if (saveState is DetailSaveState.Saved) {
            if (activeEdit == saveState.edit) {
                activeEdit = null
                added = saveState.added
                saveState.selectedEditionId?.let { selectedEditionId = it }
                if (saveState.edit == DetailEdit.WORK_INFO) {
                    scope.launch { snackbar.showSnackbar(message = "작품 정보를 수정했어요.") }
                }
            }
            if (saveState.edit == DetailEdit.UNDO_NEXT) {
                scope.launch { snackbar.showSnackbar(message = "추가를 취소했어요.") }
            }
            onClearSaveResult(saveState)
        } else if (saveState is DetailSaveState.Failed && saveState.edit == DetailEdit.UNDO_NEXT) {
            scope.launch { snackbar.showSnackbar(message = saveState.message) }
            onClearSaveResult(saveState)
        }
    }
    LaunchedEffect(key1 = added) {
        val last = added ?: return@LaunchedEffect
        val request = last.request
        val number = "${request.number}${request.unitLabel}"
        val particle = if (request.unitLabel == "화") "를" else "을"
        val result = snackbar.showSnackbar(
            message = "${platformLabel(request.platform)}에 $number$particle 추가했어요.",
            actionLabel = "실행 취소",
            duration = SnackbarDuration.Long,
        )
        added = null
        if (result == SnackbarResult.ActionPerformed) onUndoNext(last)
    }
    LaunchedEffect(key1 = groupingError) {
        if (groupingError != null) {
            scope.launch { snackbar.showSnackbar(message = groupingError) }
            onClearGroupingError()
        }
    }
    var page by key(workId, edition?.id, grouping) {
        rememberSaveable { mutableLongStateOf(0L) }
    }
    val listState = key(workId, edition?.id, grouping, page) { rememberLazyListState() }
    val titleScrollThreshold = with(LocalDensity.current) { DetailListContentPadding.roundToPx() }
    val titleInTopBar by remember(listState, titleScrollThreshold) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset >= titleScrollThreshold
        }
    }
    DetailViewport { wide ->
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                DetailTopBar(
                    onClose = onClose,
                    title = {
                        if (!wide) {
                            DetailTopBarTitle(
                                summary = detail?.summary,
                                visible = titleInTopBar,
                            )
                        }
                    },
                    addDescription = if (edition?.unit == null) "보유 범위 추가" else "$unitLabel 추가",
                    canAddRange = canAddRange,
                    canEditRange = edition?.holdingsByPlatform?.values?.any { holdings ->
                        holdings.any(edition::canEditRange)
                    } == true,
                    canEditLink = hasPlatformItems,
                    hasWork = detail != null,
                    onChooseGrouping = { choosingGrouping = true },
                    onMerge = onMerge,
                    onDelete = { detail?.summary?.let(onRequestDelete) },
                    onEdit = openEditor,
                )
            },
            snackbarHost = {
                ShareRejectionSnackbarHost(
                    waiting = pendingRejections.takeIf { editorToShow == null && !waitingForEditorData },
                    hostState = snackbar,
                )
            },
        ) { outerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(outerPadding)
                    .consumeWindowInsets(outerPadding)
                    .testTag("detailContent"),
                contentAlignment = Alignment.Center,
            ) {
                when (state) {
                    is DetailState.Ready -> WorkDetailContent(
                        detail = state.detail,
                        wide = wide,
                        platformPriority = state.platformPriority,
                        edition = edition,
                        unitHoldings = unitHoldings,
                        unitLabel = unitLabel,
                        grouping = grouping,
                        onChooseGrouping = { choosingGrouping = true },
                        recentRangeId = recentRangeId,
                        listState = listState,
                        page = page,
                        onPageChange = { page = it },
                        onSelectEdition = {
                            if (it != edition?.id) added = null
                            selectedEditionId = it
                        },
                        added = added,
                        onAddNext = { row ->
                            nextLinkIds = row.sources.map { it.holding.linkId }.toLongArray()
                            openEditor(DetailEdit.ADD_NEXT)
                        },
                        savedCoverFile = savedCoverFile,
                        openingRow = openingLink?.row,
                        onOpenLink = { row, link ->
                            openLinkJob?.cancel()
                            val request = OpeningPlatformLink(row)
                            openingLink = request
                            openLinkJob = scope.launch {
                                val errorMessage = try {
                                    if (onOpenLink(link.platform, link.url)) {
                                        val label = row.selectionLabel(link, grouping, unitLabel)
                                        if (onLinkOpened(state.detail.summary.title, link, label)) null else "링크는 열었지만 기록을 저장하지 못했어요."
                                    } else {
                                        "링크를 열 수 없습니다."
                                    }
                                } finally {
                                    if (openingLink === request) openingLink = null
                                }
                                if (errorMessage != null) snackbar.showSnackbar(message = errorMessage)
                            }
                        },
                        title = {
                            if (wide) {
                                Text(
                                    text = state.detail.summary.title,
                                    modifier = Modifier
                                        .testTag("detailHeaderTitle")
                                        .semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            } else {
                                DetailHeaderTitle(
                                    summary = state.detail.summary,
                                    visible = !titleInTopBar,
                                )
                            }
                        },
                    )

                    DetailState.Loading -> DetailLoading(wide = wide)

                    DetailState.Missing -> Text(text = "작품을 찾을 수 없습니다.")

                    DetailState.Error -> Text(text = "작품 정보를 불러오지 못했습니다.")
                }
            }
        }
    }
    if (choosingGrouping && detail != null) {
        DetailGroupingDialog(
            grouping = grouping,
            onGroupingChange = onGroupingChange,
            onDismiss = { choosingGrouping = false },
        )
    }
    val saving = saveState is DetailSaveState.Saving || saveState is DetailSaveState.Saved
    if (detail == null || editingWorkId != workId || activeEdit == null) {
        if (hasIncomingShare && !saving && !waitingForEditorData) {
            LaunchedEffect(key1 = Unit) { onClose() }
        }
        return
    }
    val failure = (saveState as? DetailSaveState.Failed)?.takeIf { it.edit == activeEdit }
    val clearError: () -> Unit = { if (failure != null) onClearSaveResult(failure) }
    val dismissEditor = {
        activeEdit = null
        clearError()
    }
    val shareNotice: @Composable () -> Unit = {
        if (pendingRejections != null) ShareRejectionSnackbarHost(waiting = pendingRejections)
    }
    when (editorToShow) {
        DetailEdit.WORK_INFO -> WorkInfoEditSheet(
            detail = detail,
            savedCoverFile = savedCoverFile,
            saving = saving,
            saveError = failure?.message,
            onClearSaveError = clearError,
            onSave = onUpdateWorkInfo,
            shareNotice = shareNotice,
            onDismiss = dismissEditor,
        )

        DetailEdit.ADD_RANGE -> if (edition != null) {
            AddHoldingRangeDialog(
                edition = edition,
                unitLabel = unitLabel,
                onSave = { linkId, range -> onAddRange(edition.id, linkId, range) },
                shareNotice = shareNotice,
                saving = saving,
                saveError = failure?.message,
                onClearSaveError = clearError,
                onDismiss = dismissEditor,
            )
        }

        DetailEdit.ADD_NEXT -> if (edition != null) {
            NextHoldingDialog(
                edition = edition,
                linkIds = nextLinkIds,
                unitLabel = unitLabel,
                saving = saving,
                saveError = failure?.message,
                onClearSaveError = clearError,
                onSave = onAddNext,
                shareNotice = shareNotice,
                onDismiss = dismissEditor,
            )
        }

        DetailEdit.PLATFORM -> AddPlatformDialog(
            initialUnit = if (editingEditionId == null) LibraryHoldingUnit.VOLUME else edition?.unit,
            onSave = onAddPlatform,
            shareNotice = shareNotice,
            saving = saving,
            saveError = failure?.message,
            onClearSaveError = clearError,
            onDismiss = dismissEditor,
        )

        DetailEdit.EDIT_RANGE -> if (edition != null) {
            EditHoldingRangeDialog(
                edition = edition,
                unitLabel = unitLabel,
                recentRangeId = recentRangeId,
                saving = saving,
                saveError = failure?.message,
                onDismiss = dismissEditor,
                onClearSaveError = clearError,
                onSave = { linkId, originals, range -> onUpdateHoldingRange(edition.id, linkId, originals, range) },
                onSaveFirstRange = { linkId, range, unit -> onAddFirstRange(edition.id, linkId, range, unit) },
                shareNotice = shareNotice,
            )
        }

        DetailEdit.EDIT_LINK -> if (edition != null) {
            EditPlatformLinkDialog(
                edition = edition,
                unitLabel = unitLabel,
                saving = saving,
                saveError = failure?.message,
                onSave = { linkId, expectedUrl, rawInput -> onUpdatePlatformLink(edition.id, linkId, expectedUrl, rawInput) },
                shareNotice = shareNotice,
                onClearSaveError = clearError,
                onDismiss = dismissEditor,
            )
        }

        DetailEdit.UNDO_NEXT, null -> Unit
    }
    if (hasIncomingShare && !saving) {
        IncomingShareDialog(
            onDiscard = onClose,
            onKeep = onKeepCurrentDraft,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkDetailContent(
    detail: LibraryWorkDetail,
    wide: Boolean,
    platformPriority: PlatformPrioritySettings,
    edition: LibraryUnitHoldings?,
    unitHoldings: List<LibraryUnitHoldings>,
    unitLabel: String,
    grouping: HoldingGrouping,
    onChooseGrouping: () -> Unit,
    recentRangeId: Long?,
    listState: LazyListState,
    page: Long,
    onPageChange: (Long) -> Unit,
    onSelectEdition: (Long) -> Unit,
    added: AddedHolding?,
    onAddNext: (HoldingRow) -> Unit,
    savedCoverFile: (String) -> File?,
    openingRow: HoldingRow?,
    onOpenLink: (HoldingRow, PlatformLinkOption) -> Unit,
    title: @Composable () -> Unit,
) {
    val rows = remember(edition, grouping, recentRangeId) {
        val groups = if (grouping == HoldingGrouping.INDIVIDUAL) HoldingGrouping.RANGE else grouping
        val markedRangeId = recentRangeId.takeIf { grouping == HoldingGrouping.RANGE }
        edition?.holdingRows(groups, markedRangeId)?.toList().orEmpty()
    }
    val header: @Composable () -> Unit = {
        DetailHeader(
            detail = detail,
            edition = edition,
            unitLabel = unitLabel,
            savedCoverFile = savedCoverFile,
            stacked = wide,
            grouping = grouping,
            onChooseGrouping = onChooseGrouping,
            title = title,
        )
    }
    DetailListLayout(
        wide = wide,
        listState = listState,
        header = header,
    ) {
        if (edition == null) {
            item { Text(text = "등록된 보유 정보가 없습니다.") }
            return@DetailListLayout
        }
        stickyHeader(key = "tabs") {
            PrimaryTabRow(selectedTabIndex = unitHoldings.indexOfFirst { it.id == edition.id }) {
                unitHoldings.forEach { target ->
                    Tab(
                        selected = edition.id == target.id,
                        onClick = { onSelectEdition(target.id) },
                        text = { Text(text = target.unit?.label ?: "단위 미지정") },
                    )
                }
            }
        }
        if (rows.isEmpty()) {
            item {
                Text(
                    text = "등록된 플랫폼이 없습니다.",
                    modifier = Modifier.padding(top = DetailSectionSpacing),
                )
            }
        } else {
            holdingItems(
                editionId = edition.id,
                grouping = grouping,
                rows = rows,
                ownedCount = edition.ownedCount,
                page = page,
                onPageChange = onPageChange,
            ) { row ->
                HoldingListItem(
                    row = row,
                    platformPriority = platformPriority,
                    unitLabel = unitLabel,
                    grouping = grouping,
                    isOpening = row == openingRow,
                    justAdded = added != null && row.ranges.any { added.request.number in it } &&
                        row.sources.any { it.holding.linkId == added.request.linkId },
                    onAddNext = if (edition.unit != null) ({ onAddNext(row) }) else null,
                    onOpenLink = { link -> onOpenLink(row, link) },
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun DetailHeader(
    detail: LibraryWorkDetail,
    edition: LibraryUnitHoldings?,
    unitLabel: String,
    savedCoverFile: (String) -> File?,
    stacked: Boolean,
    grouping: HoldingGrouping,
    onChooseGrouping: () -> Unit,
    title: @Composable () -> Unit,
) {
    val summary = detail.summary
    val count = edition?.ownedCount ?: 0
    WorkDetailHeader(
        stacked = stacked,
        cover = { modifier ->
            BookCover(
                file = summary.coverFileName?.let(savedCoverFile),
                title = summary.title,
                modifier = modifier.testTag("detailCover"),
            )
        },
    ) {
        if (stacked) {
            Text(
                text = kindLabel(summary.kind),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        title()
        Text(
            text = detail.authorDisplay?.takeIf(String::isNotBlank) ?: "작가 미입력",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (!stacked) {
            Text(
                text = listOfNotNull(kindLabel(summary.kind), edition?.unit?.label).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = if (count > 0) "총 $count$unitLabel 보유" else "보유 범위 미입력",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        val groupingLabel = when (grouping) {
            HoldingGrouping.RANGE -> "범위별"
            HoldingGrouping.PLATFORM -> "플랫폼별"
            HoldingGrouping.INDIVIDUAL -> "권·화 개별"
        }
        Row(
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClickLabel = "묶음 기준 변경", onClick = onChooseGrouping),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "묶음 기준 · $groupingLabel",
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            AppIcon(
                symbol = AppSymbol.NEXT,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) -90f else 90f),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun SharedTransitionScope.DetailHeaderTitle(
    summary: LibraryCardSummary,
    visible: Boolean,
) {
    val style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
    Box {
        // Keep the multiline title's space while the shared title is in the app bar.
        Text(
            text = summary.title,
            modifier = Modifier
                .clearAndSetSemantics { hideFromAccessibility() }
                .alpha(0f),
            style = style,
        )
        SharedWorkTitle(
            workId = summary.workId,
            visible = visible,
            modifier = Modifier.matchParentSize(),
        ) { titleModifier ->
            Text(
                text = summary.title,
                modifier = titleModifier
                    .testTag("detailHeaderTitle")
                    .semantics { heading() },
                style = style,
            )
        }
    }
}

@Composable
private fun SharedTransitionScope.DetailTopBarTitle(
    summary: LibraryCardSummary?,
    visible: Boolean,
) {
    if (summary == null) return
    SharedWorkTitle(
        workId = summary.workId,
        visible = visible,
    ) { titleModifier ->
        Text(
            text = summary.title,
            modifier = titleModifier
                .testTag("detailTopBarTitle")
                .semantics { heading() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SharedTransitionScope.SharedWorkTitle(
    workId: Long,
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        content(
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "detail-title:$workId"),
                animatedVisibilityScope = this,
            ),
        )
    }
}

@Composable
private fun HoldingListItem(
    row: HoldingRow,
    platformPriority: PlatformPrioritySettings,
    unitLabel: String,
    grouping: HoldingGrouping,
    isOpening: Boolean,
    justAdded: Boolean,
    onAddNext: (() -> Unit)?,
    onOpenLink: (PlatformLinkOption) -> Unit,
) {
    val platforms = row.sources
        .map { it.platform }
        .distinct()
        .joinToString(" · ", transform = ::platformLabel)
    val links = row.platformLinkOptions(platformPriority)
    var choosingLink by rememberSaveable(links) { mutableStateOf(false) }
    val singleLink = links.singleOrNull()
    val platformFirst = grouping == HoldingGrouping.PLATFORM
    val numbers = row.ranges.rangeLabel(unitLabel)
    ListItem(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .holdingActions(
                hasLink = links.isNotEmpty(),
                unitLabel = unitLabel,
                onAddNext = onAddNext,
            ) {
                if (singleLink == null) choosingLink = true else onOpenLink(singleLink)
            },
        verticalAlignment = if (platformFirst) Alignment.CenterVertically else ListItemDefaults.verticalAlignment(),
        colors = ListItemDefaults.colors(
            containerColor = if (justAdded) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface,
        ),
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (justAdded && platformFirst) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // ListItem treats different first and last baselines as multiple supporting lines.
                        Text(
                            text = numbers,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .alignByBaseline(),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Surface(
                            modifier = Modifier.alignByBaseline(),
                            color = MaterialTheme.colorScheme.primary,
                            shape = MaterialTheme.shapes.extraLarge,
                        ) {
                            Text(
                                text = "+1$unitLabel",
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 1.dp)
                                    .graphicsLayer { translationY = -1.dp.toPx() },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                } else {
                    Text(text = if (platformFirst) numbers else platforms)
                }
                if (row.isRecent) {
                    Text(
                        text = "방금 추가한 범위예요",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (links.isEmpty()) Text(text = "등록된 링크가 없습니다.")
            }
        },
        trailingContent = {
            when {
                isOpening -> CircularProgressIndicator(
                    modifier = Modifier
                        .size(24.dp)
                        .semantics { contentDescription = "링크를 여는 중" },
                    strokeWidth = 2.dp,
                )

                links.isNotEmpty() -> AppIcon(
                    symbol = AppSymbol.NEXT,
                    modifier = Modifier.testTag("holdingChevron"),
                )
            }
        },
    ) {
        Text(
            text = if (platformFirst) platforms else numbers,
            style = MaterialTheme.typography.titleMedium,
        )
    }
    if (choosingLink && links.size > 1) {
        PlatformLinkDialog(
            links = links,
            onDismiss = { choosingLink = false },
            onOpenLink = { link ->
                choosingLink = false
                onOpenLink(link)
            },
        )
    }
}

private fun Modifier.holdingActions(
    hasLink: Boolean,
    unitLabel: String,
    onAddNext: (() -> Unit)?,
    onOpen: () -> Unit,
): Modifier {
    val label = "다음 $unitLabel 추가"
    if (hasLink) {
        return combinedClickable(
            role = Role.Button,
            onClick = onOpen,
            onLongClickLabel = label.takeIf { onAddNext != null },
            onLongClick = onAddNext,
        )
    }
    if (onAddNext == null) return this
    // A holding without a URL has no tap action to announce or launch.
    return pointerInput(onAddNext) { detectTapGestures(onLongPress = { onAddNext() }) }
        .semantics(mergeDescendants = true) {
            onLongClick(label = label) {
                onAddNext()
                true
            }
        }
}

internal fun LibraryPlatformHolding.rangeLabel(unitLabel: String): String = numberRanges.rangeLabel(unitLabel)

private fun HoldingRow.selectionLabel(
    link: PlatformLinkOption,
    grouping: HoldingGrouping,
    unitLabel: String,
): String? {
    // A platform row can combine holdings for several different URLs.
    val selectedRanges = if (grouping == HoldingGrouping.PLATFORM) {
        sources
            .filter { it.platform == link.platform && it.holding.originalUrl == link.url }
            .flatMap { it.holding.numberRanges }
            .summarizeOwnedRanges()
            .ranges
    } else {
        ranges
    }
    return selectedRanges.takeIf { it.isNotEmpty() }?.rangeLabel(unitLabel)
}

@Composable
private fun PlatformLinkDialog(
    links: List<PlatformLinkOption>,
    onDismiss: () -> Unit,
    onOpenLink: (PlatformLinkOption) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "열 링크 선택") },
        text = {
            LazyColumn {
                items(
                    items = links,
                    key = { it.id },
                ) { link ->
                    ListItem(
                        onClick = { onOpenLink(link) },
                        supportingContent = { Text(text = link.url) },
                    ) { Text(text = platformLabel(link.platform)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = "취소") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(
    onClose: () -> Unit,
    title: @Composable () -> Unit,
    addDescription: String,
    canAddRange: Boolean,
    canEditRange: Boolean,
    canEditLink: Boolean,
    hasWork: Boolean,
    onChooseGrouping: () -> Unit,
    onEdit: (DetailEdit) -> Unit,
    onMerge: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    TopAppBar(
        title = title,
        navigationIcon = {
            IconButton(onClick = onClose) {
                AppIcon(
                    symbol = AppSymbol.BACK,
                    description = "뒤로 가기",
                )
            }
        },
        actions = {
            IconButton(
                onClick = { onEdit(DetailEdit.ADD_RANGE) },
                enabled = canAddRange,
                colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            ) {
                AppIcon(
                    symbol = AppSymbol.ADD,
                    description = addDescription,
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = hasWork,
                ) {
                    AppIcon(
                        symbol = AppSymbol.MORE_VERTICAL,
                        description = "더보기",
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded && hasWork,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(text = "작품 정보 수정") },
                        onClick = {
                            menuExpanded = false
                            onEdit(DetailEdit.WORK_INFO)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(text = "보유 범위 수정") },
                        enabled = canEditRange,
                        onClick = {
                            menuExpanded = false
                            onEdit(DetailEdit.EDIT_RANGE)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(text = "플랫폼 링크 수정") },
                        enabled = canEditLink,
                        onClick = {
                            menuExpanded = false
                            onEdit(DetailEdit.EDIT_LINK)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(text = "플랫폼 추가") },
                        onClick = {
                            menuExpanded = false
                            onEdit(DetailEdit.PLATFORM)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(text = "묶음 정렬") },
                        onClick = {
                            menuExpanded = false
                            onChooseGrouping()
                        },
                    )
                    if (onMerge != null) {
                        DropdownMenuItem(
                            text = { Text(text = "다른 작품과 합치기") },
                            onClick = {
                                menuExpanded = false
                                onMerge()
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "작품 삭제",
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun DetailGroupingDialog(
    grouping: HoldingGrouping,
    onGroupingChange: (HoldingGrouping) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "묶음 기준") },
        text = {
            LazyColumn(modifier = Modifier.selectableGroup()) {
                items(items = HoldingGrouping.entries) { mode ->
                    val selected = mode == grouping
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = {
                                    onDismiss()
                                    if (!selected) onGroupingChange(mode)
                                },
                            ).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = null,
                        )
                        Text(
                            text = when (mode) {
                                HoldingGrouping.PLATFORM -> "플랫폼별 묶음"
                                HoldingGrouping.RANGE -> "범위별 묶음"
                                HoldingGrouping.INDIVIDUAL -> "권·화 개별 보기"
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(text = "닫기") }
        },
    )
}

@Preview(name = "작품 정보", showBackground = true, widthDp = 360)
@Preview(name = "펼친 작품 상세", showBackground = true, widthDp = 744, heightDp = 620)
@Preview(name = "큰 글꼴", showBackground = true, widthDp = 320, fontScale = 2f)
@Composable
private fun DetailScreenPreview() {
    var grouping by remember { mutableStateOf(HoldingGrouping.RANGE) }
    val detail = LibraryWorkDetail(
        summary = LibraryCardSummary(
            workId = 1,
            title = "별이 내리는 역",
            kind = "LIGHT_NOVEL",
        ),
        authorDisplay = "서이안",
        unitHoldings = listOf(
            LibraryUnitHoldings(
                id = 1,
                unit = LibraryHoldingUnit.VOLUME,
                holdingsByPlatform = mapOf(
                    "RIDI" to listOf(
                        LibraryPlatformHolding(1, "https://ridibooks.com/books/8100101", null, listOf(LibraryHoldingRange(1, 1L..6L))),
                    ),
                    "NAVER_SERIES" to listOf(
                        LibraryPlatformHolding(
                            2,
                            "https://series.naver.com/novel/detail.series?productNo=8100102",
                            null,
                            listOf(LibraryHoldingRange(2, 4L..8L)),
                        ),
                    ),
                ),
            ),
            LibraryUnitHoldings(
                id = 2,
                unit = LibraryHoldingUnit.EPISODE,
                holdingsByPlatform = mapOf(
                    "KAKAO_PAGE" to listOf(
                        LibraryPlatformHolding(3, "https://page.kakao.com/content/9200202", null, listOf(LibraryHoldingRange(3, 1L..24L))),
                    ),
                ),
            ),
        ),
    )
    SekariTheme(darkTheme = isSystemInDarkTheme()) {
        DetailScreen(
            state = DetailState.Ready(detail),
            grouping = grouping,
            onGroupingChange = { grouping = it },
            savedCoverFile = { null },
            onClose = {},
            onAddRange = { _, _, _ -> },
            onAddPlatform = { _, _, _, _ -> },
            onUpdateWorkInfo = { _, _ -> },
            onOpenLink = { _, _ -> true },
        )
    }
}
