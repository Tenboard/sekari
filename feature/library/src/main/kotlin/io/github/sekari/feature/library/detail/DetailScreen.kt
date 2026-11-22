package io.github.sekari.feature.library.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.data.model.Platform
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryEditionDetail
import io.github.sekari.domain.model.LibraryEditionUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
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

@Composable
internal fun DetailScreen(
    state: DetailState,
    savedCoverFile: (String) -> File?,
    onClose: () -> Unit,
    onAddRange: suspend (editionId: Long, linkId: Long, range: LongRange) -> String?,
    onAddPlatform: suspend (
        editionId: Long?,
        unit: LibraryEditionUnit?,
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
    val editions = (state as? DetailState.Ready)?.detail?.editions.orEmpty()
    val editionsByUnit = remember(editions) {
        editions.sortedBy { it.unit?.ordinal ?: Int.MAX_VALUE }.groupBy { it.unit }
    }
    var selectedEditionId by rememberSaveable { mutableStateOf<Long?>(null) }
    val edition = editions.find { it.id == selectedEditionId } ?: editionsByUnit.values.firstOrNull()?.first()
    val unitLabel = when (edition?.unit) {
        LibraryEditionUnit.VOLUME -> "권"
        LibraryEditionUnit.EPISODE -> "화"
        null -> "편"
    }
    val canAddRange = edition?.unit != null && edition.holdingsByPlatform.values.any { it.isNotEmpty() }
    var addingToEditionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var addAction by rememberSaveable { mutableStateOf<DetailAddAction?>(null) }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            DetailTopBar(
                onClose = onClose,
                addDescription = if (edition?.unit == null) "보유 범위 추가" else "$unitLabel 추가",
                canAddRange = canAddRange,
                canAddPlatform = edition != null,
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
                    editionsByUnit = editionsByUnit,
                    unitLabel = unitLabel,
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
                )

                DetailState.Loading -> CircularProgressIndicator()

                DetailState.Missing -> Text(text = "작품을 찾을 수 없습니다.")

                DetailState.Error -> Text(text = "작품 정보를 불러오지 못했습니다.")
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

        DetailAddAction.PLATFORM -> if (edition != null && edition.id == addingToEditionId) {
            AddPlatformDialog(
                edition = edition,
                editions = editions,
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
    edition: LibraryEditionDetail?,
    editionsByUnit: Map<LibraryEditionUnit?, List<LibraryEditionDetail>>,
    unitLabel: String,
    onSelectEdition: (Long) -> Unit,
    savedCoverFile: (String) -> File?,
    openingLinkId: Long?,
    onOpenLink: (platform: String, link: PlatformLinkOption) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        DetailHeader(
            detail = detail,
            edition = edition,
            unitLabel = unitLabel,
            savedCoverFile = savedCoverFile,
        )
        if (edition == null) {
            Text(text = "등록된 판본이 없습니다.")
            return@Column
        }

        val units = editionsByUnit.keys.toList()
        PrimaryTabRow(selectedTabIndex = units.indexOf(edition.unit)) {
            units.forEach { unit ->
                Tab(
                    selected = edition.unit == unit,
                    onClick = { if (unit != edition.unit) onSelectEdition(editionsByUnit.getValue(unit).first().id) },
                    text = { Text(text = unit?.label ?: "기타 판본") },
                )
            }
        }
        val editions = editionsByUnit.getValue(edition.unit)
        if (editions.size > 1) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                editions.forEachIndexed { index, item ->
                    FilterChip(
                        selected = item.id == edition.id,
                        onClick = { onSelectEdition(item.id) },
                        label = { Text(text = item.label.ifBlank { "판본 ${index + 1}" }) },
                    )
                }
            }
        }
        EditionHoldings(
            edition = edition,
            unitLabel = unitLabel,
            openingLinkId = openingLinkId,
            onOpenLink = onOpenLink,
        )
    }
}

@Composable
private fun DetailHeader(
    detail: LibraryWorkDetail,
    edition: LibraryEditionDetail?,
    unitLabel: String,
    savedCoverFile: (String) -> File?,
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
                Text(
                    text = summary.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = detail.authorDisplay?.takeIf(String::isNotBlank) ?: "작가 미입력",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = listOfNotNull(kindLabel(summary.kind), edition?.displayLabel).joinToString(" · "),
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

private data class PlatformLinkOption(
    val id: Long,
    val url: String,
)

@Composable
private fun EditionHoldings(
    edition: LibraryEditionDetail,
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
            val links = holdings.mapNotNull { holding ->
                holding.originalUrl?.takeIf(String::isNotBlank)?.let { url -> PlatformLinkOption(holding.linkId, url) }
            }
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

internal val LibraryEditionDetail.displayLabel: String
    get() = listOfNotNull(unit?.label, label.takeIf(String::isNotBlank)).joinToString(" · ").ifEmpty { "판본 미지정" }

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
    addDescription: String,
    canAddRange: Boolean,
    canAddPlatform: Boolean,
    onAdd: (DetailAddAction) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(text = "작품 정보") },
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
        editions = listOf(
            LibraryEditionDetail(
                id = 1,
                unit = LibraryEditionUnit.VOLUME,
                label = "",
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
            onAddPlatform = { _, _, _, _, _ -> Result.success(Unit) },
            onOpenLink = { _, _ -> true },
        )
    }
}
