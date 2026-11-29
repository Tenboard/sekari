package io.github.sekari.feature.library

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun rememberShelfShimmer(): State<Float> {
    val transition = rememberInfiniteTransition(label = "서재 로딩")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_700.milliseconds.inWholeMilliseconds.toInt(), easing = LinearEasing),
        ),
        label = "대각선 하이라이트",
    )
}

@Composable
internal fun ShelfSkeletonBook(
    progress: State<Float>,
    index: Int,
) {
    val typography = MaterialTheme.typography
    val density = LocalDensity.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ShelfSkeletonBlock(
            progress = progress,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .aspectRatio(2f / 3f),
        )
        ShelfSkeletonBlock(
            progress = progress,
            modifier = Modifier
                .fillMaxWidth(if (index % 2 == 0) 0.73f else 0.64f)
                .height(with(density) { typography.titleSmall.lineHeight.toDp() }),
        )
        ShelfSkeletonBlock(
            progress = progress,
            modifier = Modifier
                .fillMaxWidth(0.5f)
                .height(with(density) { typography.labelSmall.lineHeight.toDp() }),
        )
    }
}

@Composable
internal fun ShelfSkeletonBlock(
    progress: State<Float>,
    modifier: Modifier,
) {
    val window = LocalWindowInfo.current.containerSize
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    val highlight = lerp(MaterialTheme.colorScheme.surfaceBright, Color.White, 0.24f)
    var origin by remember { mutableStateOf(Offset.Zero) }
    Spacer(
        modifier = modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .drawWithCache {
                // For a 45° sweep, (x + y) / 2 locates every block on the same diagonal axis.
                val extent = (window.width + window.height) / 2f
                val band = extent * 0.1f
                val brush = Brush.linearGradient(
                    colors = listOf(base, highlight, base),
                    start = Offset(-band, -band),
                    end = Offset(band, band),
                )
                val radius = CornerRadius(4.dp.toPx())
                onDrawBehind {
                    val center = (extent + 2 * band) * progress.value - band
                    val shift = Offset(center, center) - origin
                    translate(left = shift.x, top = shift.y) {
                        drawRoundRect(brush = brush, topLeft = -shift, size = size, cornerRadius = radius)
                    }
                }
            },
    )
}
