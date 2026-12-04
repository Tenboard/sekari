package io.github.sekari.ui.component

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import java.io.File

const val BOOK_COVER_ASPECT_RATIO = 2f / 3f

@Composable
fun BookCover(
    file: File?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val minimumTitleWidth = 96.dp * LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(BOOK_COVER_ASPECT_RATIO)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clip(RoundedCornerShape(4.dp))
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        val showTitle = maxWidth >= minimumTitleWidth
        val ink = MaterialTheme.colorScheme.onSurfaceVariant
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon(
                symbol = AppSymbol.BOOK,
                modifier = Modifier.size(24.dp),
                tint = ink,
            )
            if (showTitle) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = title.ifBlank { "표지 없음" },
                    style = MaterialTheme.typography.labelSmall,
                    color = ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (file != null) {
            CoverFileImage(
                file = file,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun CoverFileImage(
    file: File,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    onDecoded: (Boolean) -> Unit = {},
) {
    LocalCoverImage(
        source = file,
        modifier = modifier,
        contentScale = contentScale,
        onDecoded = onDecoded,
    )
}

@Composable
fun CoverUriImage(
    uri: Uri,
    modifier: Modifier = Modifier,
    onDecoded: (Boolean) -> Unit,
) {
    LocalCoverImage(
        source = uri,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        onDecoded = onDecoded,
    )
}

@Composable
private fun LocalCoverImage(
    source: Any,
    modifier: Modifier,
    contentScale: ContentScale,
    onDecoded: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val request =
        remember(
            key1 = context,
            key2 = source,
        ) {
            ImageRequest
                .Builder(context)
                .data(source)
                // Temporary covers must be read again after deletion or cache eviction.
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        }
    AsyncImage(
        model = request,
        contentDescription = null,
        modifier = modifier,
        contentScale = contentScale,
        onSuccess = { onDecoded(true) },
        onError = { onDecoded(false) },
    )
}
