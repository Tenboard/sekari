package io.github.sekari.feature.library.detail

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryEditionDetail
import io.github.sekari.domain.model.LibraryEditionUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.feature.library.kindLabel
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import java.io.File

@Composable
fun DetailScreen(
    detail: LibraryWorkDetail,
    selectedEditionId: Long?,
    savedCoverFile: (String) -> File?,
    onClose: () -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { DetailTopBar(onClose = onClose) },
    ) { outerPadding ->
        val summary = detail.summary
        val edition = detail.editions.find { it.id == selectedEditionId }
        val editionLabel = edition?.let { it.unit?.label ?: it.label.ifBlank { "판본 미지정" } }
        val count = edition?.ownedCount ?: 0
        val unit = when (edition?.unit) {
            LibraryEditionUnit.VOLUME -> "권"
            LibraryEditionUnit.EPISODE -> "화"
            null -> "편"
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
                .consumeWindowInsets(outerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("detailContent"),
        ) {
            val coverWidth = (maxWidth * 0.28f).coerceAtMost(112.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                BookCover(
                    file = summary.coverFileName?.let(savedCoverFile),
                    title = summary.title,
                    modifier = Modifier.width(coverWidth),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = summary.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = detail.authorDisplay?.takeIf(String::isNotBlank) ?: "작가 미입력",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = listOfNotNull(kindLabel(summary.kind), editionLabel).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (count > 0) "총 $count$unit 보유" else "보유 범위 미입력",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(onClose: () -> Unit) {
    TopAppBar(
        title = { Text(text = "작품 정보") },
        navigationIcon = {
            IconButton(onClick = onClose) {
                AppIcon(
                    symbol = AppSymbol.BACK,
                    description = "뒤로 가기",
                )
            }
        },
    )
}

@Preview(name = "작품 정보", showBackground = true, widthDp = 360)
@Preview(name = "큰 글꼴", showBackground = true, widthDp = 320, fontScale = 2f)
@Composable
private fun DetailScreenPreview() {
    val detail = LibraryWorkDetail(
        summary = LibraryCardSummary(
            workId = 1,
            title = "별을 따라 걷는 밤",
            kind = "COMIC",
        ),
        authorDisplay = "한여름 글 · 은하 그림",
        editions = listOf(
            LibraryEditionDetail(
                id = 1,
                unit = LibraryEditionUnit.VOLUME,
                label = "",
                holdingsByPlatform = mapOf("RIDI" to listOf(LibraryPlatformHolding(1, null, null, listOf(1L..10L)))),
            ),
        ),
    )
    SekariTheme(darkTheme = isSystemInDarkTheme()) {
        DetailScreen(
            detail = detail,
            selectedEditionId = 1,
            savedCoverFile = { null },
            onClose = {},
        )
    }
}
