package io.github.sekari.feature.library.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sekari.data.model.Platform
import io.github.sekari.data.share.parseShareInput
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.feature.library.holdingRangeError

@Composable
internal fun AddPlatformDialog(
    initialUnit: LibraryHoldingUnit?,
    saving: Boolean,
    saveError: String?,
    onSave: (unit: LibraryHoldingUnit?, platform: Platform, rawInput: String, range: LongRange?) -> Unit,
    onClearSaveError: () -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedUnit by rememberSaveable(initialUnit) { mutableStateOf(initialUnit) }
    val units = if (initialUnit == null) LibraryHoldingUnit.entries + listOf(null) else LibraryHoldingUnit.entries

    var rawInput by rememberSaveable(initialUnit) { mutableStateOf("") }
    val share = remember(rawInput) { parseShareInput(rawInput) }
    val platformFromUrl = share.urlPlatform != Platform.UNKNOWN
    val suggestedPlatform = when {
        platformFromUrl -> share.urlPlatform
        share.canFetchMetadata -> share.sharedPlatformHint
        else -> Platform.UNKNOWN
    }
    val suggestionUrl = share.originalUrl.takeIf { suggestedPlatform != Platform.UNKNOWN }
    var platform by rememberSaveable(initialUnit, suggestionUrl, suggestedPlatform) { mutableStateOf(suggestedPlatform) }
    var start by rememberSaveable(initialUnit) { mutableStateOf("") }
    var end by rememberSaveable(initialUnit) { mutableStateOf("") }
    val rangeError = if (selectedUnit != null) holdingRangeError(start, end) else null
    val range = if (selectedUnit != null && start.isNotBlank() && rangeError == null) start.trim().toLong()..end.trim().toLong() else null
    DetailAddDialog(
        title = "플랫폼 추가",
        saving = saving,
        canSave = platform != Platform.UNKNOWN && rangeError == null && (rawInput.isNotBlank() || range != null),
        error = rangeError ?: saveError,
        onSubmit = { onSave(selectedUnit, platform, rawInput, range) },
        onDismiss = onDismiss,
    ) { enabled ->
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            units.forEach { choice ->
                FilterChip(
                    selected = selectedUnit == choice,
                    onClick = {
                        if (selectedUnit != choice) {
                            selectedUnit = choice
                            onClearSaveError()
                        }
                    },
                    label = { Text(text = choice?.label ?: "단위 미지정") },
                    enabled = enabled,
                    modifier = Modifier.testTag("detailEdition-${choice?.name ?: "UNSPECIFIED"}"),
                )
            }
        }
        if (selectedUnit != null) Text(text = "작품 링크나 보유 범위 중 하나 이상을 입력해 주세요.")
        OutlinedTextField(
            value = rawInput,
            onValueChange = {
                if (rawInput != it) {
                    rawInput = it
                    onClearSaveError()
                }
            },
            label = { Text(text = "작품 링크 또는 공유 내용") },
            enabled = enabled,
            maxLines = 3,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                autoCorrectEnabled = false,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("detailPlatformLink"),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Platform.entries.filter { it != Platform.UNKNOWN }.forEach { choice ->
                FilterChip(
                    selected = platform == choice,
                    onClick = {
                        if (platform != choice) {
                            platform = choice
                            onClearSaveError()
                        }
                    },
                    label = { Text(text = choice.label) },
                    enabled = enabled && (!platformFromUrl || choice == platform),
                    modifier = Modifier.testTag("detailPlatform-${choice.name}"),
                )
            }
        }
        if (share.originalUrl != null && !platformFromUrl) {
            Text(
                text = if (suggestedPlatform == Platform.UNKNOWN) {
                    "링크에서 플랫폼을 확인할 수 없어요. 직접 선택해 주세요."
                } else {
                    "공유 문구의 출처를 참고했어요. 플랫폼을 바꿀 수 있어요."
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (selectedUnit != null) {
            DetailRangeFields(
                start = start,
                end = end,
                onStartChange = { start = it },
                onEndChange = { end = it },
                onClearSaveError = onClearSaveError,
                enabled = enabled,
                tagPrefix = "detailPlatform",
            )
        }
    }
}

@Composable
internal fun DetailRangeFields(
    start: String,
    end: String,
    onStartChange: (String) -> Unit,
    onEndChange: (String) -> Unit,
    onClearSaveError: () -> Unit,
    enabled: Boolean,
    tagPrefix: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = start,
            onValueChange = {
                if (start != it) {
                    onStartChange(it)
                    onClearSaveError()
                }
            },
            label = { Text(text = "시작 번호") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .testTag("${tagPrefix}Start"),
        )
        OutlinedTextField(
            value = end,
            onValueChange = {
                if (end != it) {
                    onEndChange(it)
                    onClearSaveError()
                }
            },
            label = { Text(text = "끝 번호") },
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .testTag("${tagPrefix}End"),
        )
    }
}

@Composable
internal fun DetailAddDialog(
    title: String,
    saving: Boolean,
    canSave: Boolean,
    error: String?,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = "추가",
    content: @Composable (enabled: Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(text = title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content(!saving)
                if (error != null) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave && !saving,
                onClick = onSubmit,
            ) { Text(text = if (saving) "저장 중" else confirmLabel) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !saving,
            ) { Text(text = "취소") }
        },
    )
}
