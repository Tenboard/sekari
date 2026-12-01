package io.github.sekari.feature.library.registration

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
internal fun RegistrationScrollColumn(
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(
                state = scroll,
                overscrollEffect = null,
            ).padding(top = 8.dp, bottom = 22.dp),
    ) { content() }
}

@Composable
internal fun WideRegistrationForm(
    panes: RegistrationPanes.SideBySide,
    commonScroll: ScrollState,
    platformScroll: ScrollState,
    common: @Composable () -> Unit,
    platforms: @Composable () -> Unit,
) {
    RegistrationColumns(
        panes = panes,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.outlineVariant),
        left = {
            RegistrationScrollColumn(
                scroll = commonScroll,
                modifier = Modifier
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 20.dp)
                    .testTag("registrationCommonPane"),
                content = common,
            )
        },
        right = {
            RegistrationScrollColumn(
                scroll = platformScroll,
                modifier = Modifier
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .padding(horizontal = 20.dp)
                    .testTag("registrationForm"),
                content = platforms,
            )
        },
    )
}

@Composable
internal fun TabletopRegistrationForm(
    panes: RegistrationPanes.Tabletop,
    showPlatforms: Boolean,
    onSelect: (Boolean) -> Unit,
    commonScroll: ScrollState,
    platformScroll: ScrollState,
    topBar: @Composable () -> Unit,
    hero: @Composable () -> Unit,
    lookupStatus: @Composable () -> Unit,
    common: @Composable () -> Unit,
    platforms: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(panes.upperHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            topBar()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = Modifier.widthIn(max = 540.dp)) { hero() }
            }
            Box(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 16.dp),
            ) {
                lookupStatus()
            }
        }
        Spacer(modifier = Modifier.height(panes.hingeHeight))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .testTag("registrationTabletopControls"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PrimaryTabRow(
                selectedTabIndex = if (showPlatforms) 1 else 0,
                modifier = Modifier.widthIn(max = 540.dp),
            ) {
                Tab(
                    selected = !showPlatforms,
                    onClick = { onSelect(false) },
                    text = { Text(text = "작품 공통 정보") },
                )
                Tab(
                    selected = showPlatforms,
                    onClick = { onSelect(true) },
                    text = { Text(text = "플랫폼 · 보유 범위") },
                )
            }
            RegistrationScrollColumn(
                scroll = if (showPlatforms) platformScroll else commonScroll,
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 16.dp)
                    .testTag("registrationForm"),
            ) {
                if (showPlatforms) platforms() else common()
            }
        }
        actions()
    }
}
