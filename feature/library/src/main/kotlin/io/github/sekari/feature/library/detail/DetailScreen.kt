package io.github.sekari.feature.library.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.data.model.Platform
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.feature.library.kindLabel
import io.github.sekari.feature.library.platformLabel
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private class OpeningPlatformLink(
    val linkId: Long,
)

private enum class DetailAddAction { RANGE, PLATFORM }

private val DetailListContentPadding = 16.dp

@Composable
internal fun DetailScreen(
    state: DetailState,
    savedCoverFile: (String) -> File?,
    onClose: () -> Unit,
    onAddRange: suspend (editionId: Long, linkId: Long, range: LongRange) -> String?,
    onAddPlatform: suspend (
        unit: LibraryHoldingUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ) -> Result<Unit>,
    onOpenLink: suspend (platform: String, url: String) -> Boolean,
) {
    val snackbar = remember { SnackbarHostState() }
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
    val canAddRange = edition?.unit != null && edition.holdingsByPlatform.values.any { it.isNotEmpty() }
    var addingToEditionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var addAction by rememberSaveable { mutableStateOf<DetailAddAction?>(null) }
    val listState = key(detail?.summary?.workId) { rememberLazyListState() }
    val titleScrollThreshold = with(LocalDensity.current) { DetailListContentPadding.roundToPx() }
    val titleInTopBar by remember(listState, titleScrollThreshold) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset >= titleScrollThreshold
        }
    }
    SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                DetailTopBar(
                    onClose = onClose,
                    title = {
                        DetailTopBarTitle(
                            summary = detail?.summary,
                            visible = titleInTopBar,
                        )
                    },
                    addDescription = if (edition?.unit == null) "보유 범위 추가" else "$unitLabel 추가",
                    canAddRange = canAddRange,
                    canAddPlatform = detail != null,
                    onAdd = { action ->
                        addingToEditionId = edition?.id
                        selectedEditionId = addingToEditionId
                        addAction = action
                    },
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbar) },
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
                        edition = edition,
                        unitHoldings = unitHoldings,
                        unitLabel = unitLabel,
                        listState = listState,
                        onSelectEdition = { selectedEditionId = it },
                        savedCoverFile = savedCoverFile,
                        openingLinkId = openingLink?.linkId,
                        onOpenLink = { platform, link ->
                            openLinkJob?.cancel()
                            val request = OpeningPlatformLink(link.id)
                            openingLink = request
                            openLinkJob = scope.launch {
                                val opened = try {
                                    onOpenLink(platform, link.url)
                                } finally {
                                    if (openingLink === request) openingLink = null
                                }
                                if (!opened) snackbar.showSnackbar(message = "링크를 열 수 없습니다.")
                            }
                        },
                        title = {
                            DetailHeaderTitle(
                                summary = state.detail.summary,
                                visible = !titleInTopBar,
                            )
                        },
                    )

                    DetailState.Loading -> CircularProgressIndicator()

                    DetailState.Missing -> Text(text = "작품을 찾을 수 없습니다.")

                    DetailState.Error -> Text(text = "작품 정보를 불러오지 못했습니다.")
                }
            }
        }
    }
    when (addAction) {
        DetailAddAction.RANGE -> if (edition != null && canAddRange && edition.id == addingToEditionId) {
            AddHoldingRangeDialog(
                edition = edition,
                unitLabel = unitLabel,
                onSave = { linkId, range -> onAddRange(edition.id, linkId, range) },
                onDismiss = { addAction = null },
            )
        }

        DetailAddAction.PLATFORM -> if (detail != null && (addingToEditionId == null || edition?.id == addingToEditionId)) {
            AddPlatformDialog(
                initialUnit = if (addingToEditionId == null) LibraryHoldingUnit.VOLUME else edition?.unit,
                onSave = onAddPlatform,
                onDismiss = { addAction = null },
            )
        }

        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkDetailContent(
    detail: LibraryWorkDetail,
    edition: LibraryUnitHoldings?,
    unitHoldings: List<LibraryUnitHoldings>,
    unitLabel: String,
    listState: LazyListState,
    onSelectEdition: (Long) -> Unit,
    savedCoverFile: (String) -> File?,
    openingLinkId: Long?,
    onOpenLink: (platform: String, link: PlatformLinkOption) -> Unit,
    title: @Composable () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("detailList"),
        state = listState,
        contentPadding = PaddingValues(DetailListContentPadding),
        verticalArrangement = Arrangement.spacedBy(space = DetailListContentPadding),
    ) {
        item(key = "header") {
            DetailHeader(
                detail = detail,
                edition = edition,
                unitLabel = unitLabel,
                savedCoverFile = savedCoverFile,
                title = title,
            )
        }
        if (edition == null) {
            item { Text(text = "등록된 보유 정보가 없습니다.") }
            return@LazyColumn
        }

        item(key = "tabs") {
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
        item(key = "holdings") {
            EditionHoldings(
                edition = edition,
                unitLabel = unitLabel,
                openingLinkId = openingLinkId,
                onOpenLink = onOpenLink,
            )
        }
    }
}

@Composable
private fun DetailHeader(
    detail: LibraryWorkDetail,
    edition: LibraryUnitHoldings?,
    unitLabel: String,
    savedCoverFile: (String) -> File?,
    title: @Composable () -> Unit,
) {
    val summary = detail.summary
    val count = edition?.ownedCount ?: 0
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val coverWidth = (maxWidth * 0.28f).coerceAtMost(112.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BookCover(
                file = summary.coverFileName?.let(savedCoverFile),
                title = summary.title,
                modifier = Modifier.width(coverWidth),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                title()
                Text(
                    text = detail.authorDisplay?.takeIf(String::isNotBlank) ?: "작가 미입력",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = listOfNotNull(kindLabel(summary.kind), edition?.unit?.label).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (count > 0) "총 $count$unitLabel 보유" else "보유 범위 미입력",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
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

private data class PlatformLinkOption(
    val id: Long,
    val url: String,
)

@Composable
private fun EditionHoldings(
    edition: LibraryUnitHoldings,
    unitLabel: String,
    openingLinkId: Long?,
    onOpenLink: (platform: String, link: PlatformLinkOption) -> Unit,
) {
    if (edition.holdingsByPlatform.isEmpty()) {
        Text(text = "등록된 플랫폼이 없습니다.")
        return
    }

    var choosingPlatform by rememberSaveable(edition.id) { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        edition.holdingsByPlatform.forEach { (platform, holdings) ->
            val links = holdings
                .mapNotNull { holding ->
                    holding.originalUrl?.takeIf(String::isNotBlank)?.let { url -> PlatformLinkOption(holding.linkId, url) }
                }.distinctBy(PlatformLinkOption::url)
            val singleLink = links.singleOrNull()
            val linkAction = if (links.isEmpty()) {
                Modifier
            } else {
                Modifier.clickable(role = Role.Button) {
                    if (singleLink == null) choosingPlatform = platform else onOpenLink(platform, singleLink)
                }
            }
            ListItem(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .then(linkAction),
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        holdings.forEach { holding ->
                            Text(text = holding.rangeLabel(unitLabel))
                        }
                        if (links.isEmpty()) Text(text = "등록된 링크가 없습니다.")
                        singleLink?.let { link ->
                            Text(
                                text = link.url,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                trailingContent = {
                    when {
                        links.any { it.id == openingLinkId } -> CircularProgressIndicator(
                            modifier = Modifier
                                .size(24.dp)
                                .semantics { contentDescription = "링크를 여는 중" },
                            strokeWidth = 2.dp,
                        )

                        links.isNotEmpty() -> AppIcon(symbol = AppSymbol.NEXT)
                    }
                },
            ) { Text(text = platformLabel(platform)) }
            if (choosingPlatform == platform && links.size > 1) {
                PlatformLinkDialog(
                    links = links,
                    onDismiss = { choosingPlatform = null },
                    onOpenLink = { link ->
                        choosingPlatform = null
                        onOpenLink(platform, link)
                    },
                )
            }
        }
    }
}

internal fun LibraryPlatformHolding.rangeLabel(unitLabel: String): String =
    ranges
        .joinToString { range ->
            if (range.first == range.last) "${range.first}$unitLabel" else "${range.first}~${range.last}$unitLabel"
        }.ifEmpty { "범위 미입력" }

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
                    ListItem(onClick = { onOpenLink(link) }) { Text(text = link.url) }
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
    canAddPlatform: Boolean,
    onAdd: (DetailAddAction) -> Unit,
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
                onClick = { onAdd(DetailAddAction.RANGE) },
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
                    enabled = canAddPlatform,
                ) {
                    AppIcon(
                        symbol = AppSymbol.MORE_VERTICAL,
                        description = "더보기",
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded && canAddPlatform,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(text = "플랫폼 추가") },
                        onClick = {
                            menuExpanded = false
                            onAdd(DetailAddAction.PLATFORM)
                        },
                    )
                }
            }
        },
    )
}

@Preview(name = "작품 정보", showBackground = true, widthDp = 360)
@Preview(name = "큰 글꼴", showBackground = true, widthDp = 320, fontScale = 2f)
@Composable
private fun DetailScreenPreview() {
    val detail = LibraryWorkDetail(
        summary = LibraryCardSummary(
            workId = 1,
            title = "별을 따라 걷는 밤",
            kind = "COMIC",
        ),
        authorDisplay = "한여름 글 · 은하 그림",
        unitHoldings = listOf(
            LibraryUnitHoldings(
                id = 1,
                unit = LibraryHoldingUnit.VOLUME,
                holdingsByPlatform = mapOf(
                    "RIDI" to listOf(LibraryPlatformHolding(1, "https://link.ridi.com/m2btumd", null, listOf(1L..10L))),
                ),
            ),
        ),
    )
    SekariTheme(darkTheme = isSystemInDarkTheme()) {
        DetailScreen(
            state = DetailState.Ready(detail),
            savedCoverFile = { null },
            onClose = {},
            onAddRange = { _, _, _ -> null },
            onAddPlatform = { _, _, _, _ -> Result.success(Unit) },
            onOpenLink = { _, _ -> true },
        )
    }
}
