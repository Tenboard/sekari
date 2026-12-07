package io.github.sekari.feature.library.registration

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DirectRegistrationSheet(
    state: RegistrationUiState,
    sheetState: SheetState,
    scroll: ScrollState,
    commonExpanded: Boolean,
    onToggleCommon: () -> Unit,
    shimmer: State<Float>?,
    saving: Boolean,
    coverPicker: @Composable (Modifier) -> Unit,
    form: @Composable () -> Unit,
) {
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
    BackHandler(enabled = !saving && sheetState.currentValue == SheetValue.Expanded) {
        scope.launch { sheetState.partialExpand() }
    }
    var contentCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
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
        val scrollHeader = compactWindow && keyboardVisible
        val trackHeaderHeight = remember(scroll) {
            var previousHeight = 0
            Modifier.onSizeChanged { size ->
                // Keep the same form content at the top as the header enters or leaves the scroll column.
                if (scroll.value > 0) scroll.dispatchRawDelta((size.height - previousHeight).toFloat())
                previousHeight = size.height
            }
        }
        val header: @Composable () -> Unit = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RegistrationCommonHeader(
                    expanded = commonExpanded,
                    onToggle = onToggleCommon,
                    modifier = Modifier.weight(1f),
                )
                val coverSize = Modifier.size(48.dp, 64.dp)
                if (scrollHeader) {
                    coverPicker(coverSize)
                } else {
                    Spacer(modifier = coverSize.coverAnchor(contentCoordinates) { headerCoverBounds = it })
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetPeekHeight = peekHeight,
            sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            // The sheet's drag handler otherwise consumes taps while it is animating.
            sheetSwipeEnabled = !sheetState.isAnimationRunning,
            sheetDragHandle = if (scrollHeader) null else RegistrationDragHandle,
            sheetContent = {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("registrationSheet")
                        .semantics {
                            stateDescription = if (sheetExpanded) "펼쳐짐" else "반쯤 열림"
                        }.padding(horizontal = horizontalPadding),
                ) {
                    if (!scrollHeader) header()
                    RegistrationScrollColumn(
                        scroll = scroll,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("registrationForm"),
                    ) {
                        Column(modifier = trackHeaderHeight) {
                            if (scrollHeader) header()
                        }
                        form()
                    }
                }
            },
        ) {
            RegistrationHero(
                state = state,
                emptyTitle = "새 작품",
                shimmer = shimmer,
                modifier = Modifier
                    .onSizeChanged { coverAreaHeight = it.height }
                    .padding(start = horizontalPadding, end = horizontalPadding, top = 4.dp, bottom = 8.dp),
            ) { modifier ->
                Spacer(modifier = modifier.coverAnchor(contentCoordinates) { largeCoverBounds = it })
            }
        }
        if (!scrollHeader) {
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
}

private val RegistrationDragHandle: @Composable () -> Unit = {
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
}
