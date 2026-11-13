package io.github.sekari.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sekari.data.CoverStorage

@Composable
internal fun BookCover(
    fileName: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val storage = remember(context) { CoverStorage(context) }
    val bitmap by produceState<ImageBitmap?>(null, fileName, storage) {
        value = null
        value = fileName?.let { storage.load(it)?.asImageBitmap() }
    }
    val minimumTitleWidth = 96.dp * LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier
            .aspectRatio(2f / 3f)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        val showTitle = maxWidth >= minimumTitleWidth
        bitmap?.let {
            Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } ?: run {
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(24.dp)) {
                    drawRoundRect(ink, cornerRadius = CornerRadius(2.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                    drawLine(ink, Offset(size.width * .25f, 0f), Offset(size.width * .25f, size.height), 1.5.dp.toPx())
                }
                if (showTitle) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        title.ifBlank { "표지 없음" },
                        style = MaterialTheme.typography.labelSmall,
                        color = ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
