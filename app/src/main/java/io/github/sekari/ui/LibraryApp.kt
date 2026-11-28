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
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.feature.settings.navigation.SettingsDestination
import io.github.sekari.settings.ThemeMode
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.navigation.PendingShare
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
internal fun LibraryApp(
    appModel: AppViewModel,
    pendingShare: PendingShare?,
    shareRejections: ShareRejectionQueue,
    onShareHandled: (SekariDestination.Registration) -> Unit,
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
            onMessage = appModel::notify,
            pendingShare = pendingShare,
            shareRejections = shareRejections,
            onShareHandled = onShareHandled,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryShell(
    destination: NavKey,
    onSelectTab: (SekariDestination) -> Unit,
    onBack: () -> Unit,
    snackbar: SnackbarHostState,
    content: @Composable (PaddingValues) -> Unit,
) {
    val fullScreen = destination is SekariDestination.Registration ||
        destination is SekariDestination.Detail ||
        destination is SekariDestination.WorkMerge
    val library = destination == SekariDestination.Library
    val settings = destination as? SettingsDestination
    val showBottomNavigation = !fullScreen && (settings?.showBottomNavigation ?: true)
    val tab =
        when (destination) {
            SekariDestination.History -> HomeTab.HISTORY
            SekariDestination.More, is SettingsDestination -> HomeTab.MORE
            else -> HomeTab.LIBRARY
        }
    Scaffold(
        contentWindowInsets = if (fullScreen || library) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
        topBar = {
            if (!fullScreen && !library) {
                TopAppBar(
                    title = {
                        Text(
                            text = settings?.title ?: tab.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (settings != null) {
                            IconButton(onClick = onBack) {
                                AppIcon(
                                    symbol = AppSymbol.BACK,
                                    description = settings.navigateUpLabel,
                                )
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (showBottomNavigation) {
                NavigationBar {
                    HomeTab.entries.forEach { target ->
                        val selected = tab == target
                        NavigationBarItem(
                            selected = selected,
                            onClick = { onSelectTab(target.destination) },
                            icon = {
                                AppIcon(
                                    symbol = target.symbol,
                                    filled = selected,
                                )
                            },
                            label = { Text(text = target.label) },
                            modifier = Modifier.testTag("tab-${target.name}"),
                        )
                    }
                }
            }
        },
        snackbarHost = {
            if (!fullScreen) SnackbarHost(hostState = snackbar)
        },
        content = content,
    )
}
