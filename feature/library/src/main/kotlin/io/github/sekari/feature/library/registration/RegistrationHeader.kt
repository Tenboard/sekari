package io.github.sekari.feature.library.registration

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sekari.feature.library.SkeletonBlock
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol

@Composable
internal fun RegistrationHero(
    state: RegistrationUiState,
    emptyTitle: String,
    shimmer: State<Float>?,
    modifier: Modifier = Modifier,
    cover: @Composable (Modifier) -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(12.dp)
            .testTag("coverArea"),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cover(Modifier.size(80.dp, 120.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (shimmer != null && state.title.isBlank()) {
                SkeletonBlock(
                    progress = shimmer,
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .height(26.dp)
                        .testTag("registrationHeroTitleLoading"),
                )
            } else {
                Text(
                    text = state.title.ifBlank { emptyTitle },
                    modifier = Modifier
                        .testTag("sharedWorkTitle")
                        .semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (shimmer != null && state.author.isBlank()) {
                SkeletonBlock(
                    progress = shimmer,
                    modifier = Modifier
                        .fillMaxWidth(0.56f)
                        .height(16.dp),
                )
            } else {
                Text(
                    text = "${state.author.ifBlank { "작가 미입력" }} · ${state.kind.label}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val summaries = registrationPlatformSummaries(state.items)
            if (summaries.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    summaries.forEach { summary ->
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RegistrationCommonHeader(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("toggleCommonInfo")
            .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "작품 공통 정보",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
        )
        AppIcon(
            symbol = AppSymbol.NEXT,
            modifier = Modifier
                .size(20.dp)
                .rotate(if (expanded) -90f else 90f),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun RegistrationActions(
    snackbar: SnackbarHostState,
    canAdd: Boolean,
    canSave: Boolean,
    saving: Boolean,
    onAdd: () -> Unit,
    onSave: () -> Unit,
) {
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onAdd,
                enabled = canAdd,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("addPlatform"),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                AppIcon(
                    symbol = AppSymbol.ADD,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(text = "플랫폼 추가")
            }
            Button(
                onClick = onSave,
                enabled = canSave,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("registerBook"),
            ) { Text(text = if (saving) "저장 중…" else "작품 등록") }
        }
    }
}
