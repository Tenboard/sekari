package io.github.sekari.feature.library.registration

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.sekari.feature.library.SkeletonBlock
import io.github.sekari.feature.library.rememberSkeletonProgress
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.component.CoverFileImage
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import java.io.File

private enum class CoverDisplay(
    val description: String,
) {
    EMPTY("표지 미확인"),
    LOADING("표지를 불러오는 중"),
    LOADED("불러온 표지"),
    FAILED("표지를 불러오지 못했어요"),
    SELECTED("선택한 표지"),
}

@Composable
internal fun RegistrationCoverPicker(
    file: File?,
    title: String,
    preview: RegistrationCoverPreview,
    inputLocked: Boolean,
    shimmer: State<Float>?,
    coverLoading: Boolean,
    enabled: Boolean,
    onPickCover: () -> Unit,
    onCoverPreviewDecoded: (RegistrationCoverPreview.Ready, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var decodeState by remember(key1 = preview) { mutableStateOf(CoverDisplay.LOADING) }
    val display =
        when {
            preview == RegistrationCoverPreview.Loading -> CoverDisplay.LOADING
            preview is RegistrationCoverPreview.Ready && decodeState != CoverDisplay.FAILED -> decodeState
            file != null -> CoverDisplay.SELECTED
            shimmer != null || coverLoading -> CoverDisplay.LOADING
            preview == RegistrationCoverPreview.Failed || decodeState == CoverDisplay.FAILED -> CoverDisplay.FAILED
            else -> CoverDisplay.EMPTY
        }
    val actionLabel = if (file != null || display == CoverDisplay.LOADED) "표지 바꾸기" else "표지 선택"
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .testTag("pickCover")
            .semantics {
                contentDescription = actionLabel
                stateDescription = display.description
            }.clickable(
                enabled = enabled && !inputLocked && !coverLoading,
                role = Role.Button,
                onClickLabel = actionLabel,
                onClick = onPickCover,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (file != null && display != CoverDisplay.LOADED) {
            BookCover(
                file = file,
                title = title.ifBlank { "표지 미리보기" },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (preview is RegistrationCoverPreview.Ready) {
            key(preview) {
                CoverFileImage(
                    file = preview.file,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                ) { success ->
                    decodeState = if (success) CoverDisplay.LOADED else CoverDisplay.FAILED
                    onCoverPreviewDecoded(preview, success)
                }
            }
        }
        if (display == CoverDisplay.EMPTY || display == CoverDisplay.FAILED) {
            Column(
                modifier = Modifier.clearAndSetSemantics {},
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppIcon(
                    symbol = AppSymbol.BOOK,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (display == CoverDisplay.EMPTY) "표지 선택" else "표지 오류",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (coverLoading || (display == CoverDisplay.LOADING && file == null)) {
            SkeletonBlock(
                progress = shimmer ?: rememberSkeletonProgress(),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("registrationCoverLoading"),
            )
        }
    }
}
