package io.github.sekari.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.sekari.ui.component.BOOK_COVER_ASPECT_RATIO

@Composable
internal fun WorkDetailHeader(
    stacked: Boolean,
    cover: @Composable (Modifier) -> Unit,
    content: @Composable () -> Unit,
) {
    if (stacked) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                cover(Modifier.width(168.dp).align(Alignment.CenterHorizontally))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
            }
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val coverWidth = (maxWidth * 0.28f).coerceAtMost(112.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                cover(Modifier.width(coverWidth))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = coverWidth / BOOK_COVER_ASPECT_RATIO),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) { content() }
            }
        }
    }
}
