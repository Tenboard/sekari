package io.github.sekari.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CoverRegistration(
    coverFile: File?,
    coverLoading: Boolean,
    snackbar: SnackbarHostState,
    onPickCover: () -> Unit,
    onClose: () -> Unit,
) {
    val sheetState = rememberStandardBottomSheetState(initialValue = SheetValue.PartiallyExpanded, skipHiddenState = true)
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState, snackbarHostState = snackbar)
    val scope = rememberCoroutineScope()
    BackHandler {
        if (sheetState.currentValue == SheetValue.Expanded) {
            scope.launch { sheetState.partialExpand() }
        } else {
            onClose()
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(title = { Text("작품 추가") }, navigationIcon = {
                IconButton(onClick = onClose) { AppIcon(AppSymbol.CLOSE, description = "작품 추가 닫기") }
            })
        },
    ) { outerPadding ->
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .padding(outerPadding)
                .consumeWindowInsets(outerPadding)
                .testTag("registrationContent"),
        ) {
            val contentHeight = maxHeight
            BottomSheetScaffold(
                scaffoldState = scaffoldState,
                sheetPeekHeight = contentHeight / 2,
                sheetDragHandle = { BottomSheetDefaults.DragHandle(modifier = Modifier.testTag("registrationDragHandle")) },
                sheetContent = {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .height((contentHeight - 48.dp).coerceAtLeast(160.dp))
                            .testTag("registrationSheet")
                            .semantics {
                                stateDescription = if (sheetState.currentValue == SheetValue.Expanded) "펼쳐짐" else "반쯤 열림"
                            }.padding(horizontal = 24.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("작품 정보", style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = {
                                scope.launch {
                                    if (sheetState.currentValue == SheetValue.Expanded) {
                                        sheetState.partialExpand()
                                    } else {
                                        sheetState.expand()
                                    }
                                }
                            }, modifier = Modifier.testTag("expandRegistration")) {
                                Text(if (sheetState.currentValue == SheetValue.Expanded) "접기" else "펼치기")
                            }
                        }
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("작품 등록을 준비하고 있어요", style = MaterialTheme.typography.titleMedium)
                            Text("지금은 표지를 선택해 미리 볼 수 있어요.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(
                            onClick = {},
                            enabled = false,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 20.dp)
                                    .heightIn(min = 52.dp)
                                    .testTag("registerBook"),
                        ) {
                            Text("등록")
                        }
                    }
                },
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(contentHeight / 2)
                        .padding(16.dp)
                        .testTag("coverArea"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        BookCover(coverFile, "표지 미리보기", Modifier.fillMaxHeight())
                        if (coverLoading) CircularProgressIndicator()
                    }
                    OutlinedButton(
                        onClick = onPickCover,
                        enabled = !coverLoading,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("chooseCover"),
                    ) {
                        Text(
                            if (coverLoading) {
                                "표지 불러오는 중"
                            } else if (coverFile == null) {
                                "표지 선택"
                            } else {
                                "표지 바꾸기"
                            },
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "표지 중심 등록", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun CoverRegistrationPreview() {
    SekariTheme(false) { CoverRegistration(null, false, remember { SnackbarHostState() }, {}, {}) }
}
