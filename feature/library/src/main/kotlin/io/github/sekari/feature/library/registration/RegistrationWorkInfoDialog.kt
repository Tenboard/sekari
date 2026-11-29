package io.github.sekari.feature.library.registration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.sekari.ui.component.BookCover

@Composable
internal fun RegistrationWorkInfoDialog(
    candidates: RegistrationWorkInfoCandidates,
    onDismiss: () -> Unit,
    onSelect: (Long) -> Unit,
) {
    var selectedWorkId by remember(candidates.requestId) { mutableStateOf<Long?>(null) }
    val selected = selectedWorkId?.takeIf { id -> candidates.works.any { it.work.id == id } }
    val labelsById = remember(candidates.works) { candidates.works.registrationLabelsByWorkId() }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("workInfoCandidateDialog"),
        title = { Text(text = "공통 정보를 가져올 작품") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .selectableGroup(),
            ) {
                item {
                    Text(
                        text = "작품을 선택해 주세요. 플랫폼·링크·권/화·보유 범위는 유지돼요.",
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                items(
                    items = candidates.works,
                    key = { it.work.id },
                ) { record ->
                    val work = record.work
                    val labels = labelsById.getValue(work.id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = selected == work.id,
                                role = Role.RadioButton,
                                onClick = { selectedWorkId = work.id },
                            ).padding(vertical = 8.dp)
                            .testTag("workInfoCandidate-${work.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(
                            selected = selected == work.id,
                            onClick = null,
                        )
                        BookCover(
                            file = candidates.coverFiles[work.id],
                            title = work.title,
                            modifier = Modifier
                                .width(48.dp)
                                .testTag("workInfoCandidateCover-${work.id}"),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = labels.title,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = labels.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { selected?.let(onSelect) },
                enabled = selected != null,
                modifier = Modifier.testTag("applyWorkInfo"),
            ) { Text(text = "정보 불러오기") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "링크 정보 유지") }
        },
    )
}
