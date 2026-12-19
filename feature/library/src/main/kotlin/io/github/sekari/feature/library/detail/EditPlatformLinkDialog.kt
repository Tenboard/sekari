package io.github.sekari.feature.library.detail

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import io.github.sekari.data.share.parseShareInput
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.domain.model.LibraryUnitHoldings

@Composable
internal fun EditPlatformLinkDialog(
    edition: LibraryUnitHoldings,
    unitLabel: String,
    saving: Boolean,
    saveError: String?,
    onSave: (linkId: Long, expectedUrl: String?, rawInput: String) -> Unit,
    onClearSaveError: () -> Unit,
    shareNotice: @Composable () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val holdings = remember(edition.holdingsByPlatform) { edition.holdingsByPlatform.values.flatten() }
    val initial = holdings.singleOrNull()
    var linkId by rememberSaveable(edition.id) { mutableStateOf(initial?.linkId) }
    var expectedUrl by rememberSaveable(edition.id) { mutableStateOf(initial?.originalUrl) }
    val input = rememberDetailTextInput(
        key = edition.id,
        maxLength = MAX_SHARE_LENGTH,
        initial = initial?.originalUrl.orEmpty(),
    )
    val selected = holdings.find { it.linkId == linkId }
    val selectionChanged = linkId != null && (selected == null || selected.originalUrl != expectedUrl)
    val parsed = remember(input.text) { parseShareInput(input.text) }
    val urlChanged = parsed.originalUrl != null && parsed.originalUrl != expectedUrl
    val error = when {
        selectionChanged && !saving -> "기존 링크가 바뀌었어요. 현재 주소를 확인하고 항목을 다시 선택해 주세요."
        input.tooLong -> SHARE_LENGTH_ERROR
        parsed.error != null -> "공유 내용에 올바른 http 또는 https 링크 하나를 입력해 주세요."
        else -> saveError
    }

    DetailAddDialog(
        title = { Text(text = "플랫폼 링크 수정") },
        saving = saving,
        canSave = selected != null && !selectionChanged && !input.tooLong && urlChanged,
        error = error,
        onSubmit = { if (selected != null) onSave(selected.linkId, expectedUrl, input.text) },
        shareNotice = shareNotice,
        onDismiss = onDismiss,
        confirmLabel = "저장",
    ) { enabled ->
        HoldingLinkChoices(
            holdingsByPlatform = edition.holdingsByPlatform,
            unitLabel = unitLabel,
            selectedId = linkId.takeUnless { selectionChanged },
            enabled = enabled,
            tagPrefix = "editLinkTarget",
        ) { holding ->
            if (linkId != holding.linkId || selectionChanged) {
                if (linkId != holding.linkId) input.reset(holding.originalUrl.orEmpty())
                linkId = holding.linkId
                expectedUrl = holding.originalUrl
                onClearSaveError()
            }
        }
        if (linkId != null) {
            OutlinedTextField(
                value = input.text,
                onValueChange = { input.update(it, onClearSaveError) },
                label = { Text(text = "작품 링크 또는 공유 내용") },
                enabled = enabled && !selectionChanged,
                isError = input.tooLong || parsed.error != null,
                maxLines = 3,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    autoCorrectEnabled = false,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editPlatformLinkInput"),
            )
        }
    }
}
