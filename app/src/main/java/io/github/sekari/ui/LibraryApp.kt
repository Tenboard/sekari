package io.github.sekari.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sekari.feature.library.LibraryRoute
import io.github.sekari.feature.settings.SettingsRoute
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme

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
    appModel: AppViewModel,
    openUrl: (String) -> Unit,
    onTheme: @Composable (Boolean) -> Unit,
) {
    val mode by appModel.theme.collectAsStateWithLifecycle()
    val dark =
        when (mode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    onTheme(dark)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(appModel.message) {
        appModel.message?.let {
            snackbar.showSnackbar(it)
            appModel.clearMessage()
        }
    }
    SekariTheme(dark) {
        LibraryRoute(snackbar, openUrl, appModel::notify) { onAdd, libraryContent ->
            LibraryShell(onAdd, appModel::notify, snackbar, libraryContent)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryShell(
    onAdd: () -> Unit,
    onMessage: (String) -> Unit,
    snackbar: SnackbarHostState,
    libraryContent: @Composable (PaddingValues) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(HomeTab.LIBRARY) }
    var settingsVisible by rememberSaveable { mutableStateOf(false) }
    BackHandler(settingsVisible || tab != HomeTab.LIBRARY) {
        when {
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
                SettingsRoute(padding, onMessage)
            }

            tab == HomeTab.LIBRARY -> {
                libraryContent(padding)
            }

            tab == HomeTab.HISTORY -> {
                HistoryScreen(emptyList(), false, null, padding, {})
            }

            else -> {
                MoreScreen(padding) { settingsVisible = true }
            }
        }
    }
}
