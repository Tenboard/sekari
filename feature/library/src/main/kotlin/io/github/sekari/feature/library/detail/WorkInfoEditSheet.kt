package io.github.sekari.feature.library.detail

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.sekari.data.model.WorkFieldEdit
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.data.model.changedWorkField
import io.github.sekari.domain.model.LibraryWorkDetail
import io.github.sekari.feature.library.registration.RegistrationKind
import io.github.sekari.feature.library.workAuthorError
import io.github.sekari.feature.library.workTitleError
import io.github.sekari.feature.library.workTitleLengthError
import io.github.sekari.ui.component.BookCover
import io.github.sekari.ui.component.CoverUriImage
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkInfoEditSheet(
    detail: LibraryWorkDetail,
    savedCoverFile: (String) -> File?,
    saving: Boolean,
    saveError: String?,
    onSave: (edit: WorkInfoEdit, replacementCover: Uri?) -> Unit,
    onClearSaveError: () -> Unit,
    shareNotice: @Composable () -> Unit = {},
    onDismiss: () -> Unit,
) = key(detail.summary.workId) {
    val originalTitle = rememberSaveable { detail.summary.title }
    val originalAuthor by rememberSaveable { mutableStateOf(detail.authorDisplay) }
    val originalKind = rememberSaveable { detail.summary.kind }
    var title by rememberSaveable { mutableStateOf(originalTitle) }
    var author by rememberSaveable { mutableStateOf(originalAuthor.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(originalKind) }
    var replacementCover by rememberSaveable { mutableStateOf<Uri?>(null) }
    var originalCoverFileName by rememberSaveable { mutableStateOf(detail.summary.coverFileName) }
    var selectionAttempt by remember { mutableIntStateOf(0) }
    var coverDecoded by remember(replacementCover, selectionAttempt) { mutableStateOf<Boolean?>(null) }
    var pickerError by remember { mutableStateOf<String?>(null) }
    val titleError = workTitleError(title)
    val authorError = workAuthorError(author)
    var rejectedTitleMessage by remember { mutableStateOf<String?>(null) }
    var rejectedAuthorMessage by remember { mutableStateOf<String?>(null) }
    val titleMessage = rejectedTitleMessage ?: titleError
    val authorMessage = rejectedAuthorMessage ?: authorError
    val edit = WorkInfoEdit(
        title = if (title.trim() == originalTitle.trim()) null else WorkFieldEdit(originalTitle, title.trim()),
        authorDisplay = if (author ==
            originalAuthor.orEmpty()
        ) {
            null
        } else {
            changedWorkField(originalAuthor, author.takeIf(String::isNotBlank))
        },
        kind = changedWorkField(originalKind, kind),
        originalCoverFileName = originalCoverFileName,
    )
    val changed = edit.title != null || edit.authorDisplay != null || edit.kind != null || replacementCover != null
    val canSave = changed && titleError == null && authorError == null && (replacementCover == null || coverDecoded == true)
    val picker = rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !saving) {
            if (uri.scheme == "content") {
                pickerError = null
                selectionAttempt++
                replacementCover = uri
                onClearSaveError()
            } else {
                pickerError = "이미지를 열 수 없어요. 다른 이미지를 선택해 주세요."
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        sheetGesturesEnabled = !saving,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !saving,
            shouldDismissOnClickOutside = !saving,
        ),
    ) {
        shareNotice()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(state = rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "작품 정보 수정",
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { next ->
                    if (next != title) {
                        rejectedTitleMessage = workTitleLengthError(next)
                        if (rejectedTitleMessage == null) {
                            title = next
                            onClearSaveError()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editWorkTitle"),
                enabled = !saving,
                label = { Text(text = "제목 · 필수") },
                singleLine = true,
                isError = titleMessage != null,
                supportingText = titleMessage?.let { { Text(text = it) } },
            )
            OutlinedTextField(
                value = author,
                onValueChange = { next ->
                    if (next != author) {
                        rejectedAuthorMessage = workAuthorError(next)
                        if (rejectedAuthorMessage == null) {
                            author = next
                            onClearSaveError()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editWorkAuthor"),
                enabled = !saving,
                label = { Text(text = "작가 표시 · 선택") },
                isError = authorMessage != null,
                supportingText = authorMessage?.let { { Text(text = it) } },
                maxLines = 3,
            )
            Column {
                Text(
                    text = "작품 종류",
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RegistrationKind.entries.forEach { choice ->
                        FilterChip(
                            selected = kind == choice.name,
                            onClick = {
                                if (kind != choice.name) {
                                    kind = choice.name
                                    onClearSaveError()
                                }
                            },
                            label = { Text(text = choice.label) },
                            modifier = Modifier.testTag("editWorkKind-${choice.name}"),
                            enabled = !saving,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val coverModifier = Modifier
                    .width(64.dp)
                    .aspectRatio(2f / 3f)
                val selected = replacementCover
                if (selected == null) {
                    BookCover(
                        file = detail.summary.coverFileName?.let(savedCoverFile),
                        title = title,
                        modifier = coverModifier,
                    )
                } else {
                    key(selected, selectionAttempt) {
                        CoverUriImage(
                            uri = selected,
                            modifier = coverModifier
                                .testTag("editWorkCoverPreview")
                                .clip(MaterialTheme.shapes.small)
                                .background(Color.White),
                        ) { success -> coverDecoded = success }
                    }
                }
                Column {
                    val buttonTextInset = ButtonDefaults.TextButtonContentPadding.calculateStartPadding(LocalLayoutDirection.current)
                    Column(modifier = Modifier.padding(start = buttonTextInset)) {
                        Text(
                            text = "대표 표지",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        if (selected != null && coverDecoded == null) {
                            Text(
                                text = "표지를 불러오는 중…",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                try {
                                    if (replacementCover == null) originalCoverFileName = detail.summary.coverFileName
                                    picker.launch(arrayOf("image/*"))
                                } catch (_: ActivityNotFoundException) {
                                    pickerError = "이미지를 선택할 앱이 없습니다."
                                } catch (_: SecurityException) {
                                    pickerError = "이미지를 선택할 권한이 없어요."
                                }
                            },
                            enabled = !saving,
                            modifier = Modifier.testTag("editWorkPickCover"),
                        ) { Text(text = if (detail.summary.coverFileName == null && selected == null) "표지 선택" else "표지 바꾸기") }
                        if (selected != null) {
                            TextButton(
                                onClick = {
                                    replacementCover = null
                                    pickerError = null
                                    onClearSaveError()
                                },
                                enabled = !saving,
                                modifier = Modifier.testTag("editWorkResetCover"),
                            ) { Text(text = "선택 취소") }
                        }
                    }
                }
            }
            val coverError = pickerError ?: if (coverDecoded == false) "선택한 이미지를 읽을 수 없어요. 다시 선택해 주세요." else null
            coverError?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            saveError?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = { if (!saving) onDismiss() },
                    enabled = !saving,
                ) { Text(text = "취소") }
                Button(
                    onClick = { onSave(edit, replacementCover) },
                    enabled = canSave && !saving,
                ) { Text(text = "저장") }
            }
        }
    }
}
