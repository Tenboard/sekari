package io.github.sekari.feature.library.registration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.Platform
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.ui.component.CoverFileImage
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import androidx.compose.ui.semantics.error as semanticsError

@Composable
internal fun RegistrationForm(
    state: RegistrationUiState,
    onAction: (RegistrationAction) -> Unit,
    modifier: Modifier = Modifier,
    candidateCovers: Map<String, RegistrationCoverPreview> = emptyMap(),
    selectedCoverUrl: String? = null,
    fetchEnabled: Boolean = true,
    coverReadyForSave: Boolean = true,
    saving: Boolean = false,
    onRegister: () -> Unit = {},
) {
    val enabled = !state.inputLocked && !saving
    val validation = state.validation
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(
                state = rememberScrollState(),
                overscrollEffect = null,
            ).testTag("registrationForm")
            .padding(top = 8.dp, bottom = 22.dp),
    ) {
        if (state.metadata is RegistrationMetadataState.Loading) {
            LoadingBanner(onAction = onAction)
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RegistrationField(
                    value = state.title,
                    onValueChange = { onAction(RegistrationAction.TitleChanged(it)) },
                    label = "제목 · 필수",
                    enabled = enabled,
                    loading = state.inputLocked && state.title.isEmpty() && !state.titleEdited,
                    error = validation.titleError.takeIf { state.titleEdited },
                    tag = "registrationTitle",
                )
                SupportText(message = if (state.titleEdited) "직접 입력한 값" else "링크만 있어도 시작할 수 있어요.")
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RegistrationField(
                    value = state.author,
                    onValueChange = { onAction(RegistrationAction.AuthorChanged(it)) },
                    label = "작가 표시 · 선택",
                    enabled = enabled,
                    loading = state.inputLocked && state.author.isEmpty() && !state.authorEdited,
                    error = validation.authorError,
                    tag = "registrationAuthor",
                )
                SupportText(message = "역할을 추측하지 않고 확인된 표기를 사용해요.")
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                FieldLabel(label = "작품 종류")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RegistrationKind.entries.forEach { kind ->
                        ChoiceButton(
                            label = kind.label,
                            selected = state.kind == kind,
                            enabled = enabled,
                            onClick = { onAction(RegistrationAction.KindChanged(kind)) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kind-${kind.name}"),
                        )
                    }
                }
            }
        }
        Text(
            text = "플랫폼 연결 · 보유 범위",
            modifier = Modifier.padding(top = 32.dp, bottom = 4.dp),
            style =
                MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                ),
        )
        SupportText(message = "각 플랫폼의 작품 링크와 보유 범위를 함께 입력해 주세요.")
        state.items.forEach { item ->
            key(item.id) {
                PlatformRegistration(
                    item = item,
                    errors = validation.items[item.id],
                    metadata = state.metadata,
                    conflictingResult = item.metadataResult?.takeIf { it.hasTitleConflict(state.title) },
                    currentAuthor = state.author,
                    candidateCover = item.metadataResult
                        ?.metadata
                        ?.coverImageUrl
                        ?.value
                        ?.let(candidateCovers::get),
                    selectedCoverUrl = selectedCoverUrl,
                    enabled = enabled,
                    fetchEnabled = enabled && fetchEnabled,
                    onAction = onAction,
                )
            }
        }
        TextButton(
            onClick = { onAction(RegistrationAction.AddItem) },
            enabled = enabled,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("addPlatform"),
        ) { Text(text = "플랫폼 추가") }
        Button(
            onClick = onRegister,
            enabled = enabled && coverReadyForSave && validation.isValid,
            modifier = Modifier
                .padding(top = 20.dp)
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("registerBook"),
        ) {
            Text(text = if (saving) "저장 중…" else "새 작품으로 등록")
        }
    }
}

@Composable
private fun RegistrationField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    error: String? = null,
    showError: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    placeholder: String? = null,
) {
    var isFocused by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        FieldLabel(label = label)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = minLines == 1,
            minLines = minLines,
            maxLines = if (minLines == 1) 1 else 5,
            keyboardOptions = keyboardOptions,
            textStyle =
                MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag(tag)
                .semantics {
                    contentDescription = label
                    if (error != null) semanticsError(error)
                }.background(
                    if (enabled) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerHighest,
                    RoundedCornerShape(8.dp),
                ).border(
                    1.dp,
                    if (error !=
                        null
                    ) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    RoundedCornerShape(8.dp),
                ).padding(12.dp)
                .onFocusChanged { focusState ->
                    isFocused = focusState.isFocused
                },
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (loading && value.isEmpty()) {
                        RegistrationSkeleton(
                            modifier = Modifier
                                .fillMaxWidth(0.66f)
                                .height(16.dp),
                        )
                    } else if (value.isEmpty() && placeholder != null && !isFocused) {
                        Text(
                            text = placeholder,
                            style =
                                MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 16.sp,
                                    lineHeight = 24.sp,
                                ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (showError) error?.let { InputError(message = it) }
    }
}

@Composable
private fun ChoiceButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { this.selected = selected },
        shape = RoundedCornerShape(9.dp),
        border =
            BorderStroke(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            ),
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            ),
        contentPadding = PaddingValues(8.dp),
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LoadingBanner(onAction: (RegistrationAction) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp)
            .background(
                MaterialTheme.colorScheme.surfaceContainerHighest,
                RoundedCornerShape(12.dp),
            ).padding(12.dp)
            .testTag("metadataStatus")
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = "정보를 불러오는 동안 입력을 잠시 잠갔어요.\n입력한 내용은 유지하고, 비어 있는 정보만 채워요.",
            fontSize = 13.sp,
        )
        OutlinedButton(
            onClick = { onAction(RegistrationAction.CancelMetadata) },
            modifier = Modifier
                .padding(top = 4.dp)
                .heightIn(min = 48.dp)
                .testTag("cancelMetadata"),
        ) { Text(text = "불러오기 취소") }
    }
}

@Composable
private fun PlatformRegistration(
    item: RegistrationItem,
    errors: RegistrationItemErrors?,
    metadata: RegistrationMetadataState,
    conflictingResult: WorkMetadataResult?,
    currentAuthor: String,
    candidateCover: RegistrationCoverPreview?,
    selectedCoverUrl: String?,
    enabled: Boolean,
    fetchEnabled: Boolean,
    onAction: (RegistrationAction) -> Unit,
) {
    var expanded by rememberSaveable(item.id) { mutableStateOf(true) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(16.dp),
            ).padding(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("togglePlatform-${item.id}")
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AppIcon(
                symbol = AppSymbol.NEXT,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(20.dp)
                    .rotate(if (expanded) 90f else 0f),
            )
            Row {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = if (item.platform == Platform.UNKNOWN) "플랫폼 선택" else item.platform.label,
                        style =
                            MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                    )
                    SupportText(message = platformSummary(item))
                }

                RemovePlatform(
                    itemId = item.id,
                    enabled = enabled,
                    onAction = onAction,
                )
            }
        }
        if (expanded) {
            val link = remember(key1 = item.rawLink) { parseRegistrationLink(item.rawLink) }
            val canLookup = link.canLookupMetadata(item.platform)
            Column(
                modifier = Modifier.padding(top = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PlatformHeader(
                    item = item,
                    enabled = enabled,
                    onAction = onAction,
                )
                errors?.platformError?.let { InputError(message = it) }
                RegistrationField(
                    value = item.rawLink,
                    onValueChange = { onAction(RegistrationAction.LinkChanged(item.id, it)) },
                    label = "이 플랫폼의 작품 링크 · 선택",
                    enabled = enabled,
                    tag = "link-${item.id}",
                    error = errors?.linkError,
                    minLines = 2,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            autoCorrectEnabled = false,
                        ),
                    placeholder = "작품 링크 또는 공유 내용 붙여넣기",
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { onAction(RegistrationAction.FetchMetadata(item.id)) },
                        enabled = fetchEnabled && canLookup,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("fetchMetadata-${item.id}"),
                    ) { Text(text = "정보 불러오기") }
                    TextButton(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("openLink-${item.id}"),
                    ) { Text(text = "링크 열기") }
                    TextButton(
                        onClick = { onAction(RegistrationAction.LinkChanged(item.id, "")) },
                        enabled = enabled && item.rawLink.isNotEmpty(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clearLink-${item.id}"),
                    ) { Text(text = "링크 제거") }
                }
                PlatformStatus(
                    item = item,
                    metadata = metadata,
                    canLookup = canLookup,
                )
                if (conflictingResult != null) {
                    TitleConflictCandidates(
                        itemId = item.id,
                        result = conflictingResult,
                        currentAuthor = currentAuthor,
                        cover = candidateCover,
                        selectedCoverUrl = selectedCoverUrl,
                        enabled = fetchEnabled,
                        onAction = onAction,
                    )
                }
                LinkFacts(
                    item = item,
                    originalUrl = link.url,
                )
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    FieldLabel(label = "판본")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RegistrationUnit.entries.forEach { unit ->
                            ChoiceButton(
                                label = unit.label,
                                selected = item.unit == unit,
                                enabled = enabled,
                                onClick = {
                                    onAction(
                                        RegistrationAction.UnitChanged(
                                            item.id,
                                            if (item.unit == unit) null else unit,
                                        ),
                                    )
                                },
                                modifier = Modifier
                                    .weight(
                                        1f,
                                    ).testTag("unit-${if (unit == RegistrationUnit.VOLUME) "volume" else "episode"}-${item.id}"),
                            )
                        }
                    }
                    errors?.unitError?.let { InputError(message = it) }
                }
                Column {
                    FieldLabel(label = "보유 범위")
                    item.ranges.forEach { range ->
                        key(range.id) {
                            OwnershipRange(
                                item = item,
                                range = range,
                                error = errors?.ranges?.get(range.id),
                                enabled = enabled,
                                onAction = onAction,
                            )
                        }
                    }
                    TextButton(
                        onClick = { onAction(RegistrationAction.AddRange(item.id)) },
                        enabled = enabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("addRange-${item.id}"),
                    ) { Text(text = "범위 추가") }
                    SupportText(message = "하나만 등록하려면 양쪽에 같은 번호를 입력해 주세요.")
                    errors?.groupError?.let { InputError(message = it) }
                }
            }
        }
    }
}

@Composable
private fun PlatformHeader(
    item: RegistrationItem,
    enabled: Boolean,
    onAction: (RegistrationAction) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (maxWidth < 300.dp || fontScale > 1.3f) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlatformPicker(
                    item = item,
                    enabled = enabled,
                    onAction = onAction,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                PlatformPicker(
                    item = item,
                    enabled = enabled,
                    onAction = onAction,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun RemovePlatform(
    itemId: Long,
    enabled: Boolean,
    onAction: (RegistrationAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = { onAction(RegistrationAction.RemoveItem(itemId)) },
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("removePlatform-$itemId"),
    ) { Text(text = "항목 삭제") }
}

@Composable
private fun PlatformPicker(
    item: RegistrationItem,
    enabled: Boolean,
    onAction: (RegistrationAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        FieldLabel(label = "플랫폼")
        Box {
            OutlinedButton(
                onClick = { menuExpanded = true },
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("platform-${item.id}"),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors =
                    ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                contentPadding = PaddingValues(12.dp),
            ) {
                Text(
                    text = if (item.platform == Platform.UNKNOWN) "선택해 주세요" else item.platform.label,
                    modifier = Modifier.weight(1f),
                    fontSize = 16.sp,
                )
                AppIcon(
                    symbol = AppSymbol.NEXT,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(90f),
                )
            }
            DropdownMenu(
                expanded = menuExpanded && enabled,
                onDismissRequest = { menuExpanded = false },
            ) {
                Platform.entries.forEach { platform ->
                    DropdownMenuItem(
                        text = { Text(text = platform.label) },
                        onClick = {
                            menuExpanded = false
                            onAction(RegistrationAction.PlatformChanged(item.id, platform))
                        },
                        modifier = Modifier.testTag("platform-${item.id}-${platform.name}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlatformStatus(
    item: RegistrationItem,
    metadata: RegistrationMetadataState,
    canLookup: Boolean,
) {
    val message =
        when {
            metadata is RegistrationMetadataState.Loading && metadata.itemId == item.id -> "작품 정보를 불러오고 있어요."
            metadata is RegistrationMetadataState.Failed && metadata.itemId == item.id -> metadata.message + " 직접 입력할 수 있어요."
            metadata == RegistrationMetadataState.Cancelled -> "불러오기를 취소했어요. 이어서 직접 입력해 주세요."
            item.metadataResult != null -> "작품 정보를 확인했어요."
            canLookup -> "정보 불러오기로 작품 정보를 확인할 수 있어요."
            else -> "작품 링크를 입력하거나 직접 입력해 주세요."
        }
    Text(
        text = message,
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceContainerHighest,
                RoundedCornerShape(10.dp),
            ).padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("metadataStatus-${item.id}")
            .semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
        color =
            if (metadata is RegistrationMetadataState.Failed &&
                metadata.itemId == item.id
            ) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
    )
}

@Composable
private fun TitleConflictCandidates(
    itemId: Long,
    result: WorkMetadataResult,
    currentAuthor: String,
    cover: RegistrationCoverPreview?,
    selectedCoverUrl: String?,
    enabled: Boolean,
    onAction: (RegistrationAction) -> Unit,
) {
    val metadata = result.metadata
    val title = metadata.title?.value ?: return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label = "입력한 제목과 조회한 제목이 달라요")
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
        )
        metadata.authorDisplay?.value?.let { author ->
            FieldLabel(label = "작가 후보")
            if (author.length <= MAX_SHARE_LENGTH) {
                Text(
                    text = author,
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = { onAction(RegistrationAction.ApplyAuthorCandidate(itemId, result.originalUrl)) },
                    enabled = enabled && currentAuthor != author,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("applyAuthorCandidate-$itemId"),
                ) { Text(text = if (currentAuthor == author) "사용 중인 작가" else "이 작가 사용") }
            } else {
                SupportText(message = "작가 표시가 너무 길어 직접 입력해야 해요.")
            }
        }
        metadata.coverImageUrl?.value?.let { url ->
            FieldLabel(label = "표지 후보")
            when (cover) {
                is RegistrationCoverPreview.Ready -> {
                    var decoded by remember(key1 = cover) { mutableStateOf(false) }
                    CoverFileImage(
                        file = cover.file,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(72.dp)
                            .height(108.dp)
                            .testTag("coverCandidate-$itemId")
                            .semantics { contentDescription = "$title 표지 후보" },
                        onDecoded = { success ->
                            decoded = success
                            if (!success) onAction(RegistrationAction.CandidateCoverDecodeFailed(cover))
                        },
                    )
                    OutlinedButton(
                        onClick = { onAction(RegistrationAction.ApplyCoverCandidate(itemId, result.originalUrl)) },
                        enabled = enabled && decoded && selectedCoverUrl != url,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("applyCoverCandidate-$itemId"),
                    ) { Text(text = if (selectedCoverUrl == url) "사용 중인 표지" else "이 표지 사용") }
                }

                RegistrationCoverPreview.Loading -> {
                    SupportText(message = "표지 후보를 불러오고 있어요.")
                }

                RegistrationCoverPreview.Failed -> {
                    SupportText(message = "표지를 읽을 수 없어요. 정보 불러오기를 눌러 다시 시도해 주세요.")
                }

                RegistrationCoverPreview.None, null -> {
                    SupportText(message = "정보 불러오기를 눌러 표지를 확인해 주세요.")
                }
            }
        }
        if (metadata.authorDisplay == null && metadata.coverImageUrl == null) {
            SupportText(message = "이 링크에서 작가와 표지를 확인할 수 없어요.")
        }
    }
}

@Composable
private fun OwnershipRange(
    item: RegistrationItem,
    range: RegistrationRange,
    error: String?,
    enabled: Boolean,
    onAction: (RegistrationAction) -> Unit,
) {
    Column(
        modifier = Modifier.padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            RegistrationField(
                value = range.start,
                onValueChange = {
                    onAction(
                        RegistrationAction.RangeStartChanged(
                            item.id,
                            range.id,
                            it,
                        ),
                    )
                },
                label = "시작 번호",
                enabled = enabled,
                tag = "range-start-${range.id}",
                modifier = Modifier.weight(1f),
                error = error,
                showError = false,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                placeholder = "0",
            )
            Text(
                text = "~",
                modifier = Modifier.padding(bottom = 13.dp),
                fontSize = 16.sp,
            )
            RegistrationField(
                value = range.end,
                onValueChange = {
                    onAction(
                        RegistrationAction.RangeEndChanged(
                            item.id,
                            range.id,
                            it,
                        ),
                    )
                },
                label = "끝 번호",
                enabled = enabled,
                tag = "range-end-${range.id}",
                modifier = Modifier.weight(1f),
                error = error,
                showError = false,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                placeholder = "0",
            )
            TextButton(
                onClick = { onAction(RegistrationAction.RemoveRange(item.id, range.id)) },
                enabled = enabled,
                modifier = Modifier
                    .width(48.dp)
                    .heightIn(min = 48.dp)
                    .testTag("removeRange-${range.id}"),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                Text(
                    text = "삭제",
                    fontSize = 12.sp,
                )
            }
        }
        if (error != null) {
            InputError(message = error)
        } else {
            rangeSummary(range, item.unit)?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun rangeSummary(
    range: RegistrationRange,
    unit: RegistrationUnit?,
): String? {
    if (unit == null) return null
    val numbers = range.toNumberRange() ?: return null
    return "${numbers.first}~${numbers.last}${unit.label} · ${numbers.last - numbers.first + 1}개"
}

private fun platformSummary(item: RegistrationItem): String {
    val ranges = item.ranges.mapNotNull { rangeSummary(it, item.unit)?.substringBefore(" · ") }
    val holding =
        if (ranges.isNotEmpty()) {
            ranges.joinToString(", ")
        } else if (item.ranges.any { it.hasInput }) {
            "범위 확인 필요"
        } else {
            "보유 범위 미입력"
        }
    return "$holding · ${if (item.rawLink.isBlank()) "링크 없음" else "링크 입력됨"}"
}

@Composable
private fun LinkFacts(
    item: RegistrationItem,
    originalUrl: String?,
) {
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("linkFacts-${item.id}")
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AppIcon(
                symbol = AppSymbol.NEXT,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(if (expanded) 90f else 0f),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "링크 정보",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column {
                    SupportText(message = "원본 링크")
                    Text(
                        text = originalUrl ?: "확인된 링크가 없어요.",
                        fontSize = 12.sp,
                    )
                }
                Column {
                    SupportText(message = "확인한 최종 링크")
                    Text(
                        text = item.metadataResult?.finalUrl ?: "아직 확인하지 않았어요.",
                        fontSize = 12.sp,
                    )
                }
                SupportText(message = "작품 링크가 특정 권·화의 뷰어를 여는지는 별도 확인이 필요해요.")
            }
        }
    }
}

@Composable
private fun FieldLabel(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SupportText(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun InputError(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
    )
}

@Preview(
    name = "등록 입력 · 큰 글꼴",
    widthDp = 320,
    heightDp = 700,
    fontScale = 1.5f,
    showBackground = true,
)
@Composable
private fun RegistrationFormPreview() {
    SekariTheme(darkTheme = false) {
        RegistrationForm(
            state = RegistrationUiState(),
            onAction = {},
        )
    }
}

@Preview(name = "정보 조회 중 · 입력 잠금", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun RegistrationLoadingPreview() {
    val state =
        RegistrationUiState(
            metadata =
                RegistrationMetadataState.Loading(
                    1,
                    1,
                    "https://link.ridi.com/m2btumd",
                    Platform.RIDI,
                ),
        )
    SekariTheme(darkTheme = false) {
        RegistrationForm(
            state = state,
            onAction = {},
        )
    }
}

@Preview(name = "조회 실패 · 수동 입력", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun RegistrationFailurePreview() {
    val state =
        RegistrationUiState(metadata = RegistrationMetadataState.Failed(1, "작품 정보를 확인하지 못했어요."))
    SekariTheme(darkTheme = true) {
        RegistrationForm(
            state = state,
            onAction = {},
        )
    }
}
