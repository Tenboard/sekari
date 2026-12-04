package io.github.sekari.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.sekari.ui.component.BOOK_COVER_ASPECT_RATIO

@Composable
internal fun ShelfSkeletonBook(
    progress: State<Float>,
    index: Int,
) {
    val typography = MaterialTheme.typography
    val density = LocalDensity.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SkeletonBlock(
            progress = progress,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .aspectRatio(BOOK_COVER_ASPECT_RATIO),
        )
        SkeletonBlock(
            progress = progress,
            modifier = Modifier
                .fillMaxWidth(if (index % 2 == 0) 0.73f else 0.64f)
                .height(with(density) { typography.titleSmall.lineHeight.toDp() }),
        )
        SkeletonBlock(
            progress = progress,
            modifier = Modifier
                .fillMaxWidth(0.5f)
                .height(with(density) { typography.labelSmall.lineHeight.toDp() }),
        )
    }
}
