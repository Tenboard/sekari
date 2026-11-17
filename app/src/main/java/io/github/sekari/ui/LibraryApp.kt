package io.github.sekari.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.navigation.SekariDestination
import io.github.sekari.ui.navigation.SekariNavHost
import io.github.sekari.ui.theme.SekariTheme

internal enum class HomeTab(
    val label: String,
    val symbol: AppSymbol,
    val destination: SekariDestination,
) {
    LIBRARY("서재", AppSymbol.LIBRARY, SekariDestination.Library),
    HISTORY("기록", AppSymbol.HISTORY, SekariDestination.History),
    MORE("더보기", AppSymbol.MORE, SekariDestination.More),
}

@Composable
fun LibraryApp(
    appModel: AppViewModel,
    openUrl: (String) -> Unit,
    onTheme: @Composable (Boolean) -> Unit,
) {
    val mode by appModel.theme.collectAsStateWithLifecycle()
    val message by appModel.message.collectAsStateWithLifecycle()
    val dark =
        when (mode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    onTheme(dark)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(key1 = message) {
        message?.let {
            snackbar.showSnackbar(it)
            appModel.clearMessage()
        }
    }
    SekariTheme(darkTheme = dark) {
        SekariNavHost(
            snackbar = snackbar,
            openUrl = openUrl,
            onMessage = appModel::notify,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryShell(
    destination: SekariDestination,
    onSelectTab: (SekariDestination) -> Unit,
    onBack: () -> Unit,
    snackbar: SnackbarHostState,
    content: @Composable (PaddingValues) -> Unit,
) {
    val registration = destination is SekariDestination.Registration
    val library = destination == SekariDestination.Library
    val settings = destination == SekariDestination.Settings
    val tab =
        when (destination) {
            SekariDestination.History -> HomeTab.HISTORY
            SekariDestination.More, SekariDestination.Settings -> HomeTab.MORE
            else -> HomeTab.LIBRARY
        }
    Scaffold(
        contentWindowInsets = if (registration || library) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
        topBar = {
            if (!registration && !library) {
                TopAppBar(
                    title = { Text(text = if (settings) "설정" else tab.label) },
                    navigationIcon = {
                        if (settings) {
                            IconButton(onClick = onBack) {
                                AppIcon(
                                    symbol = AppSymbol.BACK,
                                    description = "더보기로 돌아가기",
                                )
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (!registration) {
                NavigationBar {
                    HomeTab.entries.forEach { target ->
                        NavigationBarItem(
                            selected = tab == target,
                            onClick = { onSelectTab(target.destination) },
                            icon = { AppIcon(symbol = target.symbol) },
                            label = { Text(text = target.label) },
                            modifier = Modifier.testTag("tab-${target.name}"),
                        )
                    }
                }
            }
        },
        snackbarHost = {
            if (!registration) SnackbarHost(hostState = snackbar)
        },
        content = content,
    )
}
