package io.github.sekari.feature.library.registration

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sekari.data.model.Platform
import io.github.sekari.domain.model.countDistinctOwnedNumbers
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.launch
import java.io.File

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
    onRegister: () -> Unit = {},
    onCloseSharedDraft: (() -> Unit)? = null,
    onAction: (RegistrationAction) -> Unit,
) {
    val coverPicker: @Composable (Modifier) -> Unit = { coverModifier ->
        RegistrationCoverPicker(
            file = coverFile,
            title = state.title,
            preview = coverPreview,
            inputLocked = state.inputLocked,
            coverLoading = coverLoading,
            enabled = !saving,
            onPickCover = onPickCover,
            onCoverPreviewDecoded = onCoverPreviewDecoded,
            modifier = coverModifier,
        )
    }
    if (onCloseSharedDraft != null) {
        SharedWorkPreviewScreen(
            state = state,
            coverLoading = coverLoading,
            coverReadyForSave = coverReadyForSave,
            saving = saving,
            snackbar = snackbar,
            onRegister = onRegister,
            onAction = onAction,
            onClose = onCloseSharedDraft,
            cover = coverPicker,
        )
        return
    }
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.PartiallyExpanded,
            enabledValues = setOf(SheetValue.PartiallyExpanded, SheetValue.Expanded),
        )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0
    LaunchedEffect(
        key1 = keyboardVisible,
        key2 = sheetState.hasExpandedState,
    ) {
        if (keyboardVisible && sheetState.hasExpandedState) sheetState.expand()
    }
    BackHandler {
        if (saving) return@BackHandler
        if (sheetState.currentValue == SheetValue.Expanded) {
            scope.launch { sheetState.partialExpand() }
        } else {
            onAction(RegistrationAction.RequestClose)
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "작품 추가",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    TextButton(
                        onClick = { onAction(RegistrationAction.Reset) },
                        enabled = !saving,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .semantics { contentDescription = "작품 초기화" },
                    ) { Text(text = "초기화") }

                    TextButton(
                        onClick = { onAction(RegistrationAction.RequestClose) },
                        enabled = !saving,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .semantics { contentDescription = "작품 추가 닫기" },
                    ) { Text(text = "닫기") }
                },
            )
        },
        bottomBar = {
            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
            )
        },
    ) { outerPadding ->
        var contentCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
                .consumeWindowInsets(outerPadding)
                .onGloballyPositioned { contentCoordinates = it }
                .testTag("registrationContent"),
        ) {
            val contentHeight = maxHeight
            val horizontalPadding = if (maxWidth < 350.dp) 14.dp else 20.dp
            var coverAreaHeight by remember(
                key1 = maxWidth,
                key2 = density.fontScale,
            ) { mutableIntStateOf(0) }
            val measuredCoverHeight = if (coverAreaHeight == 0) 152.dp else with(density) { coverAreaHeight.toDp() }
            val compactWindow = contentHeight < measuredCoverHeight + 160.dp
            val sheetExpanded = compactWindow || sheetState.currentValue == SheetValue.Expanded
            val coverHeight = if (compactWindow) 0.dp else measuredCoverHeight
            val peekHeight = (contentHeight - coverHeight).coerceAtLeast(0.dp)
            var largeCoverBounds by remember { mutableStateOf<Rect?>(null) }
            var headerCoverBounds by remember { mutableStateOf<Rect?>(null) }
            BottomSheetScaffold(
                scaffoldState = scaffoldState,
                sheetPeekHeight = peekHeight,
                sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                // The sheet's drag handler otherwise consumes taps while it is animating.
                sheetSwipeEnabled = !sheetState.isAnimationRunning,
                sheetDragHandle = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(
                                    32.dp,
                                    4.dp,
                                ).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp))
                                .testTag("registrationDragHandle"),
                        )
                    }
                },
                sheetContent = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((contentHeight - 24.dp).coerceAtLeast(0.dp))
                            .testTag("registrationSheet")
                            .semantics {
                                stateDescription = if (sheetExpanded) "펼쳐짐" else "반쯤 열림"
                            }.padding(horizontal = horizontalPadding),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "작품 정보",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(
                                modifier = Modifier
                                    .size(48.dp, 64.dp)
                                    .coverAnchor(contentCoordinates) { headerCoverBounds = it },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        RegistrationForm(
                            state = state,
                            fetchEnabled = !coverLoading,
                            coverReadyForSave = coverReadyForSave && !coverLoading,
                            saving = saving,
                            onRegister = onRegister,
                            onAction = onAction,
                            modifier = Modifier.weight(1f),
                        )
                    }
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { coverAreaHeight = it.height }
                        .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp)
                        .testTag("coverArea"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                ) {
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(text = state.title.ifEmpty { "작품을 등록해주세요" })
                        val platformSummary = registrationPlatformSummary(state.items)
                        if (platformSummary.isNotEmpty()) {
                            Text(
                                text = platformSummary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(
                        modifier = Modifier
                            .size(80.dp, 120.dp)
                            .coverAnchor(contentCoordinates) { largeCoverBounds = it },
                    )
                }
            }
            coverPicker(
                Modifier.followSheetCover(
                    largeBounds = largeCoverBounds,
                    headerBounds = headerCoverBounds,
                    collapsedOffset = coverHeight,
                    sheetState = sheetState,
                ),
            )
        }
    }
    if (state.showDiscardConfirmation) {
        AlertDialog(
            onDismissRequest = { onAction(RegistrationAction.DismissClose) },
            title = { Text(text = "입력한 내용을 버릴까요?") },
            text = { Text(text = "아직 등록하지 않은 정보와 선택한 표지가 지워져요.") },
            confirmButton = {
                TextButton(
                    onClick = { onAction(RegistrationAction.ConfirmClose) },
                    modifier = Modifier.testTag("discardRegistration"),
                ) { Text(text = "버리고 닫기") }
            },
            dismissButton = {
                TextButton(
                    onClick = { onAction(RegistrationAction.DismissClose) },
                    modifier = Modifier.testTag("keepRegistration"),
                ) { Text(text = "계속 입력") }
            },
        )
    }
}

internal fun registrationPlatformSummary(items: List<RegistrationItem>): String =
    items
        .filter { it.platform != Platform.UNKNOWN }
        .groupBy { it.platform }
        .entries
        .joinToString(" · ") { (platform, platformItems) ->
            val counts = RegistrationUnit.entries.mapNotNull { unit ->
                val ranges = platformItems.filter { it.unit == unit }.flatMap { it.ranges }.mapNotNull { it.toNumberRange() }
                if (ranges.isEmpty()) null else "${ranges.countDistinctOwnedNumbers()}${unit.label}"
            }
            if (counts.isEmpty()) platform.label else "${platform.label} ${counts.joinToString(", ")}"
        }

@Composable
internal fun RegistrationSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "Registration shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 1000, easing = LinearEasing)),
        label = "Band position",
    )
    val surface = MaterialTheme.colorScheme.surfaceContainerHighest
    val base = lerp(surface, MaterialTheme.colorScheme.onSurface, 0.08f)
    val highlight = lerp(surface, Color.White, 0.18f)
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(base)
            .drawWithCache {
                val band = Size(size.width * 0.65f, size.height)
                val brush = Brush.horizontalGradient(listOf(base, highlight, base))
                onDrawBehind {
                    translate(left = (size.width + band.width) * progress - band.width) {
                        drawRect(brush = brush, size = band)
                    }
                }
            }.clearAndSetSemantics {},
    )
}

@Preview(name = "표지 중심 등록", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun RegistrationScreenPreview() {
    SekariTheme(darkTheme = false) {
        RegistrationScreen(
            state = RegistrationUiState(),
            coverFile = null,
            coverLoading = false,
            snackbar =
                remember {
                    SnackbarHostState()
                },
            onPickCover = {},
            onAction = {},
        )
    }
}
