package io.github.sekari.feature.library.registration

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sekari.ui.component.BookCover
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
    onAction: (RegistrationAction) -> Unit,
) {
    val sheetState =
        rememberStandardBottomSheetState(
            initialValue = SheetValue.PartiallyExpanded,
            skipHiddenState = true,
        )
    val scaffoldState =
        rememberBottomSheetScaffoldState(
            bottomSheetState = sheetState,
            snackbarHostState = snackbar,
        )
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
                        onClick = { onAction(RegistrationAction.RequestClose) },
                        modifier = Modifier.padding(end = 8.dp).semantics { contentDescription = "작품 추가 닫기" },
                    ) { Text(text = "닫기") }
                },
            )
        },
    ) { outerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
                .consumeWindowInsets(outerPadding)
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
            val coverHeight = if (compactWindow) 0.dp else measuredCoverHeight
            val peekHeight = (contentHeight - coverHeight).coerceAtLeast(0.dp)
            BottomSheetScaffold(
                scaffoldState = scaffoldState,
                sheetPeekHeight = peekHeight,
                sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                sheetDragHandle = {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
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
                                stateDescription =
                                    if (compactWindow || sheetState.currentValue == SheetValue.Expanded) "펼쳐짐" else "반쯤 열림"
                            }.padding(horizontal = horizontalPadding),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                text = "작품 정보",
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        RegistrationForm(
                            state = state,
                            onAction = onAction,
                            modifier = Modifier.weight(1f),
                        )
                    }
                },
            ) {
                if (!compactWindow) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { coverAreaHeight = it.height }
                            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp)
                            .testTag("coverArea"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(80.dp, 120.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .testTag("pickCover")
                                .semantics { contentDescription = if (coverFile == null) "표지 선택" else "표지 바꾸기" }
                                .clickable(
                                    enabled = !state.inputLocked && !coverLoading,
                                    role = Role.Button,
                                    onClickLabel = "표지 선택",
                                    onClick = onPickCover,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (state.inputLocked && coverFile == null) {
                                RegistrationSkeleton(modifier = Modifier.fillMaxSize())
                            } else if (coverFile == null) {
                                Box(
                                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "표지\n미확인",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            } else {
                                BookCover(
                                    file = coverFile,
                                    title = state.title.ifBlank { "표지 미리보기" },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (coverLoading) CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = if (coverLoading) "표지를 준비하고 있어요" else "표지는 없어도 등록할 수 있어요.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = onPickCover,
                                enabled = !state.inputLocked && !coverLoading,
                                modifier = Modifier.testTag("pickCoverButton"),
                            ) { Text(text = if (coverFile == null) "표지 선택" else "표지 바꾸기") }
                        }
                    }
                }
            }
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

@Composable
internal fun RegistrationSkeleton(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.surfaceContainerHighest,
                MaterialTheme.shapes.small,
            ).clearAndSetSemantics {},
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
