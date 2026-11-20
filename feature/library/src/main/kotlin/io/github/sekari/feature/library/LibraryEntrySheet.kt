package io.github.sekari.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.sekari.data.LibraryEntry

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryEntrySheet(
    entry: LibraryEntry,
    onDismiss: () -> Unit,
    openUrl: (String) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = entry.work.title,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = listOf(kindLabel(entry.work.kind), entry.edition.label).filter { it.isNotBlank() }.joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val links = entry.links.mapNotNull { link -> link.url?.let { url -> link.platform to url } }
            if (links.isEmpty()) Text(text = "저장된 링크가 없어요.")
            links.forEachIndexed { index, (platform, url) ->
                OutlinedButton(
                    onClick = { openUrl(url) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            contentDescription =
                                "${entry.work.title}, ${platformLabel(platform)} 링크 ${index + 1} 열기"
                        },
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(text = "${platformLabel(platform)} 열기")
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}
