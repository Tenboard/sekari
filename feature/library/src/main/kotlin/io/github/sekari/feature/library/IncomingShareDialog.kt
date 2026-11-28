package io.github.sekari.feature.library

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
internal fun IncomingShareDialog(
    onDiscard: () -> Unit,
    onKeep: () -> Unit,
    title: String = "작성 중인 내용을 버리고 공유한 작품을 열까요?",
    keepLabel: String = "계속 작성",
    discardLabel: String = "버리고 열기",
) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(text = title) },
        confirmButton = {
            TextButton(onClick = onDiscard) { Text(text = discardLabel) }
        },
        dismissButton = {
            TextButton(onClick = onKeep) { Text(text = keepLabel) }
        },
    )
}
