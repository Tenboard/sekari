package io.github.sekari.feature.library.registration

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private object KeepRestoredPosition : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = 0f
}

@Composable
internal fun RegistrationScrollColumn(
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Returning focus to an editor during layout restoration must not move the restored viewport.
    val revealSpec = if (LocalRegistrationFieldFocus.current.pendingTag != null) KeepRestoredPosition else LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides revealSpec) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(
                    state = scroll,
                    overscrollEffect = null,
                ).padding(bottom = 22.dp),
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
internal fun WideRegistrationForm(
    commonScroll: ScrollState,
    platformScroll: ScrollState,
    common: @Composable () -> Unit,
    platforms: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.outlineVariant),
        horizontalArrangement = Arrangement.Absolute.Left,
    ) {
        RegistrationScrollColumn(
            scroll = commonScroll,
            modifier = Modifier
                .fillMaxWidth(0.45f)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 20.dp)
                .testTag("registrationCommonPane"),
            content = common,
        )
        Spacer(modifier = Modifier.width(1.dp))
        RegistrationScrollColumn(
            scroll = platformScroll,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(horizontal = 20.dp)
                .testTag("registrationForm"),
            content = platforms,
        )
    }
}
