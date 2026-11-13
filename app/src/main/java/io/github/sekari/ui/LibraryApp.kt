package io.github.sekari.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sekari.data.Edition
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.Work
import io.github.sekari.settings.ThemeMode

internal enum class HomeTab(
    val label: String,
    val symbol: AppSymbol,
) {
    LIBRARY("서재", AppSymbol.LIBRARY),
    HISTORY("기록", AppSymbol.HISTORY),
    MORE("더보기", AppSymbol.MORE),
}

@Composable
fun LibraryApp(
    model: LibraryViewModel,
    openUrl: (String) -> Unit,
    onTheme: @Composable (Boolean) -> Unit,
) {
    val entries by model.entries.collectAsStateWithLifecycle()
    val mode by model.theme.collectAsStateWithLifecycle()
    val dark =
        when (mode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    onTheme(dark)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model.message) {
        model.message?.let {
            snackbar.showSnackbar(it)
            model.clearMessage()
        }
    }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(model::selectCover)
        }
    SekariTheme(dark) {
        if (model.registrationVisible) {
            CoverRegistration(
                model.coverFileName,
                model.coverLoading,
                snackbar,
                onPickCover = {
                    try {
                        picker.launch(arrayOf("image/*"))
                    } catch (_: ActivityNotFoundException) {
                        model.notify("이미지를 선택할 앱이 없습니다.")
                    }
                },
                onClose = { model.showRegistration(false) },
            )
        } else {
            LibraryShell(
                entries,
                model.loading,
                model.loadError,
                mode,
                model::setTheme,
                model.search,
                model::search,
                { model.showRegistration(true) },
                openUrl,
                snackbar,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryShell(
    entries: List<LibraryEntry>,
    loading: Boolean,
    error: String?,
    mode: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    search: String,
    onSearch: (String) -> Unit,
    onAdd: () -> Unit,
    openUrl: (String) -> Unit,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    var tab by rememberSaveable { mutableStateOf(HomeTab.LIBRARY) }
    var settingsVisible by rememberSaveable { mutableStateOf(false) }
    var selectedEdition by rememberSaveable { mutableStateOf<Long?>(null) }
    BackHandler(settingsVisible || selectedEdition != null || tab != HomeTab.LIBRARY) {
        when {
            selectedEdition != null -> selectedEdition = null
            settingsVisible -> settingsVisible = false
            else -> tab = HomeTab.LIBRARY
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(if (settingsVisible) "설정" else tab.label) },
                navigationIcon = {
                    if (settingsVisible) {
                        IconButton(onClick = { settingsVisible = false }) {
                            AppIcon(AppSymbol.BACK, description = "더보기로 돌아가기")
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                HomeTab.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = tab == destination,
                        onClick = {
                            tab = destination
                            settingsVisible = false
                        },
                        icon = { AppIcon(destination.symbol) },
                        label = { Text(destination.label) },
                        modifier = Modifier.testTag("tab-${destination.name}"),
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == HomeTab.LIBRARY) {
                FloatingActionButton(onClick = onAdd, modifier = Modifier.testTag("addBook")) {
                    AppIcon(AppSymbol.ADD, description = "작품 추가")
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            settingsVisible -> {
                SettingsScreen(mode, padding, onTheme)
            }

            tab == HomeTab.LIBRARY -> {
                LibraryGrid(
                    entries,
                    search,
                    loading,
                    error,
                    padding,
                    onSearch,
                    { selectedEdition = it },
                    onAdd,
                )
            }

            tab == HomeTab.HISTORY -> {
                HistoryScreen(emptyList(), false, null, padding, {})
            }

            else -> {
                MoreScreen(padding) { settingsVisible = true }
            }
        }
    }
    entries.firstOrNull { it.edition.id == selectedEdition }?.let { entry ->
        ModalBottomSheet(
            onDismissRequest = { selectedEdition = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    entry.work.title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    listOf(kindLabel(entry.work.kind), entry.edition.label).filter { it.isNotBlank() }.joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.links.isEmpty()) Text("저장된 링크가 없어요.")
                entry.links.forEachIndexed { index, link ->
                    OutlinedButton(
                        onClick = { openUrl(link.url) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .semantics {
                                    contentDescription =
                                        "${entry.work.title}, ${platformLabel(link.platform)} 링크 ${index + 1} 열기"
                                },
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("${platformLabel(link.platform)} 열기")
                            Text(link.url, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SekariTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    val colors =
        if (darkTheme) {
            darkColorScheme(primary = Color(0xFF9DD2BB))
        } else {
            lightColorScheme(primary = Color(0xFF315E50), background = Color(0xFFFAF8F4), surface = Color(0xFFFAF8F4))
        }
    MaterialTheme(colorScheme = colors, content = content)
}

@Preview(name = "서재 · 라이트", showBackground = true, widthDp = 360, heightDp = 800)
@Preview(name = "서재 · 큰 글꼴", showBackground = true, widthDp = 360, heightDp = 800, fontScale = 2f)
@Preview(
    name = "서재 · 다크",
    showBackground = true,
    widthDp = 360,
    heightDp = 800,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Preview(name = "서재 · 태블릿", showBackground = true, widthDp = 840, heightDp = 900)
@Composable
private fun LibraryGridPreview() {
    val entries =
        listOf("책장 속 작은 모험", "별을 따라 걷는 밤", "어느 여름의 도서관", "이야기의 다음 장").mapIndexed { index, title ->
            val id = index.toLong() + 1
            LibraryEntry(
                Edition(id = id, workId = id),
                Work(id, title, if (index % 2 == 0) "COMIC" else "LIGHT_NOVEL"),
                emptyList(),
            )
        }
    SekariTheme(isSystemInDarkTheme()) {
        LibraryShell(entries, false, null, ThemeMode.SYSTEM, {}, "", {}, {}, {})
    }
}
