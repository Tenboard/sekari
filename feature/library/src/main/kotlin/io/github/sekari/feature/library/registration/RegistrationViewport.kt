package io.github.sekari.feature.library.registration

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.map

internal data class RegistrationHinge(
    val bounds: IntRect,
    val vertical: Boolean,
)

@Composable
internal fun registrationWindowHinge(): RegistrationHinge? {
    val activity = LocalActivity.current ?: return null
    val folds = remember(activity) {
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { info ->
            info.displayFeatures
                .filterIsInstance<FoldingFeature>()
                .firstOrNull { it.isSeparating || it.occlusionType == FoldingFeature.OcclusionType.FULL }
                ?.let {
                    val bounds = it.bounds
                    RegistrationHinge(
                        bounds = IntRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                        vertical = it.orientation == FoldingFeature.Orientation.VERTICAL,
                    )
                }
        }
    }
    val hinge by folds.collectAsStateWithLifecycle(initialValue = null)
    return hinge
}

internal sealed interface RegistrationPanes {
    data class SideBySide(
        val leftWidth: Dp,
        val hingeWidth: Dp? = null,
    ) : RegistrationPanes

    data class Tabletop(
        val upperHeight: Dp,
        val hingeHeight: Dp,
    ) : RegistrationPanes
}

private val TwoPaneWidth = 700.dp

private fun flatPanes(width: Dp): RegistrationPanes.SideBySide? =
    if (width >= TwoPaneWidth) RegistrationPanes.SideBySide(leftWidth = width * 0.45f) else null

@Composable
internal fun RegistrationViewport(
    hinge: RegistrationHinge?,
    content: @Composable (RegistrationPanes?) -> Unit,
) {
    val view = LocalView.current
    val lastKeyboardVisible by rememberUpdatedState(newValue = WindowInsets.isImeVisible)
    val focusSaver = remember(key1 = view) {
        RegistrationFieldFocus.saver {
            // Saving can precede the next composition after the user opens or dismisses the IME.
            ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) ?: lastKeyboardVisible
        }
    }
    val fieldFocus = rememberSaveable(saver = focusSaver) { RegistrationFieldFocus() }
    CompositionLocalProvider(LocalRegistrationFieldFocus provides fieldFocus) {
        RegistrationViewportLayout(
            hinge = hinge,
            content = content,
        )
    }
}

@Composable
private fun RegistrationViewportLayout(
    hinge: RegistrationHinge?,
    content: @Composable (RegistrationPanes?) -> Unit,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .onGloballyPositioned { origin = it.positionInWindow() }
            .testTag("registrationViewport"),
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        if (hinge == null) {
            content(flatPanes(maxWidth))
            return@BoxWithConstraints
        }
        val density = LocalDensity.current
        val bounds = hinge.bounds
        val vertical = hinge.vertical
        val extent = if (vertical) maxWidth else maxHeight
        val start = with(density) { (if (vertical) bounds.left - origin.x else bounds.top - origin.y).toDp() }
        val end = with(density) { (if (vertical) bounds.right - origin.x else bounds.bottom - origin.y).toDp() }
        val crossesViewport = with(density) {
            if (vertical) {
                bounds.bottom > origin.y && bounds.top < origin.y + maxHeight.toPx()
            } else {
                bounds.right > origin.x && bounds.left < origin.x + maxWidth.toPx()
            }
        }
        if (!crossesViewport || end <= 0.dp || start >= extent) {
            content(flatPanes(maxWidth))
            return@BoxWithConstraints
        }
        val before = start.coerceAtLeast(0.dp)
        val after = (extent - end).coerceAtLeast(0.dp)
        val gap = extent - before - after
        when {
            vertical && maxWidth >= TwoPaneWidth && minOf(before, after) >= 280.dp -> {
                content(RegistrationPanes.SideBySide(leftWidth = before, hingeWidth = gap))
            }

            !vertical && before >= 160.dp && after >= 176.dp -> {
                content(RegistrationPanes.Tabletop(upperHeight = before, hingeHeight = gap))
            }

            else -> {
                // A short window or an open IME may leave room on only one side of the fold.
                val available = maxOf(before, after)
                val offset = if (after > before) extent - after else 0.dp
                val safePane = if (vertical) {
                    Modifier.absoluteOffset(x = offset).width(available)
                } else {
                    Modifier.absoluteOffset(y = offset).height(available)
                }
                val safeWidth = if (vertical) available else maxWidth
                Box(modifier = safePane) { content(flatPanes(safeWidth)) }
            }
        }
    }
}

@Composable
internal fun RegistrationColumns(
    panes: RegistrationPanes.SideBySide,
    modifier: Modifier = Modifier,
    left: @Composable () -> Unit,
    right: @Composable () -> Unit,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Absolute.Left,
    ) {
        Box(modifier = Modifier.width(panes.leftWidth)) { left() }
        Spacer(modifier = Modifier.width(panes.hingeWidth ?: 1.dp))
        Box(modifier = Modifier.weight(1f)) { right() }
    }
}
