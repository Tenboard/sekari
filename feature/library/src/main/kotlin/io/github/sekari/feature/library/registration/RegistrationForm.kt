package io.github.sekari.feature.library.registration

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.sekari.data.model.Platform
import io.github.sekari.feature.library.SkeletonBlock
import io.github.sekari.ui.icon.AppIcon
import io.github.sekari.ui.icon.AppSymbol
import io.github.sekari.ui.theme.SekariTheme
import androidx.compose.ui.semantics.error as semanticsError

@Composable
internal fun RegistrationCommonFields(
    state: RegistrationUiState,
    validation: RegistrationValidation,
    commonExpanded: Boolean,
    enabled: Boolean,
    shimmer: State<Float>?,
    fields: RegistrationFormFields,
    onAction: (RegistrationAction) -> Unit,
) {
    val titleField = fields.rememberField(
        id = RegistrationTextKey.Title,
        value = state.title,
    )
    val authorField = fields.rememberField(
        id = RegistrationTextKey.Author,
        value = state.author,
    )
    if (commonExpanded) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            RegistrationField(
                field = titleField,
                label = "제목 · 필수",
                placeholder = "작품 제목",
                enabled = enabled,
                shimmer = shimmer,
                error = validation.titleError.takeIf { state.titleEdited },
                tag = "registrationTitle",
            )
            RegistrationField(
                field = authorField,
                label = "작가 표시 · 선택",
                placeholder = "작가 이름",
                enabled = enabled,
                shimmer = shimmer,
                error = validation.authorError,
                tag = "registrationAuthor",
            )
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                FieldLabel(label = "작품 종류 · 필수")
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
                if (!state.lookingUp && (state.titleEdited || state.hasInput)) {
                    validation.kindError?.let { InputError(message = it) }
                }
            }
        }
    } else {
        listOfNotNull(validation.titleError, validation.authorError, validation.kindError).forEach { InputError(message = it) }
    }
}

@Composable
internal fun RegistrationPlatformFields(
    state: RegistrationUiState,
    validation: RegistrationValidation,
    enabled: Boolean,
    fetchEnabled: Boolean,
    lastHeader: BringIntoViewRequester,
    scrollPosition: RegistrationScrollPosition,
    fields: RegistrationFormFields,
    onAction: (RegistrationAction) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "플랫폼 연결 · 보유 범위",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = "${state.items.size}개 항목",
            modifier = Modifier
                .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
    state.items.forEachIndexed { index, item ->
        key(item.id) {
            PlatformRegistration(
                item = item,
                number = index + 1,
                modifier = scrollPosition.track(platformId = item.id),
                headerModifier = if (index == state.items.lastIndex) Modifier.bringIntoViewRequester(lastHeader) else Modifier,
                errors = validation.items[item.id],
                metadata = state.metadata,
                enabled = enabled,
                fetchEnabled = enabled && fetchEnabled,
                fields = fields,
                onAction = onAction,
            )
        }
    }
}

@Composable
private fun RegistrationField(
    field: TextFieldState,
    label: String,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    shimmer: State<Float>? = null,
    error: String? = null,
    showError: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    placeholder: String? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val fieldFocus = LocalRegistrationFieldFocus.current
    val requester = remember { FocusRequester() }
    val activity = LocalActivity.current

    fun recordFocus(focused: Boolean) {
        // The old window can emit a blur before the navigation entry finishes saving its state.
        if (activity?.isChangingConfigurations != true) fieldFocus.onFocusChanged(tag, requester, focused)
    }
    DisposableEffect(fieldFocus, tag, requester) {
        onDispose { recordFocus(false) }
    }
    val restoreFocus = if (enabled && fieldFocus.pendingTag == tag) {
        Modifier.onGloballyPositioned { fieldFocus.restoreIfPending(tag, requester) }
    } else {
        Modifier
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        FieldLabel(label = label)
        BasicTextField(
            state = field,
            enabled = enabled,
            lineLimits = if (minLines == 1) {
                TextFieldLineLimits.SingleLine
            } else {
                TextFieldLineLimits.MultiLine(minHeightInLines = minLines, maxHeightInLines = 5)
            },
            keyboardOptions = if (fieldFocus.keepKeyboardHiddenFor == tag) {
                keyboardOptions.copy(showKeyboardOnFocus = false)
            } else {
                keyboardOptions
            },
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
                    if (enabled) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surfaceContainerLow,
                    RoundedCornerShape(8.dp),
                ).border(
                    1.dp,
                    if (error != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    },
                    RoundedCornerShape(8.dp),
                ).padding(12.dp)
                .focusRequester(requester)
                .then(restoreFocus)
                .onFocusChanged { focusState ->
                    isFocused = focusState.isFocused
                    recordFocus(focusState.isFocused)
                },
            decorator = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (shimmer != null && field.text.isBlank()) {
                        SkeletonBlock(
                            progress = shimmer,
                            modifier = Modifier
                                .fillMaxWidth(0.66f)
                                .height(16.dp)
                                .testTag("${tag}Loading"),
                        )
                    } else if (field.text.isEmpty() && placeholder != null && !isFocused) {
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 4.dp)
            .testTag("metadataStatus")
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "작품 정보를 불러오고 있어요.",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(
            onClick = { onAction(RegistrationAction.CancelMetadata) },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("cancelMetadata"),
        ) { Text(text = "불러오기 취소") }
    }
}

@Composable
private fun PlatformRegistration(
    item: RegistrationItem,
    number: Int,
    headerModifier: Modifier,
    modifier: Modifier,
    errors: RegistrationItemErrors?,
    metadata: RegistrationMetadataState,
    enabled: Boolean,
    fetchEnabled: Boolean,
    fields: RegistrationFormFields,
    onAction: (RegistrationAction) -> Unit,
) {
    var expanded by rememberSaveable(item.id) { mutableStateOf(true) }
    val rangeState = rememberSaveableStateHolder()
    val linkField = fields.rememberField(
        id = RegistrationTextKey.Link(item.id),
        value = item.rawLink,
    )
    val findingPlatform = item.platform == Platform.UNKNOWN && metadata is RegistrationMetadataState.Loading && metadata.itemId == item.id
    val platformError = errors?.platformError.takeUnless { findingPlatform }
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Row(
            modifier = headerModifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .background(
                    if (expanded) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
                ).testTag("togglePlatform-${item.id}")
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = number.toString().padStart(2, '0'),
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp))
                    .padding(horizontal = 7.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        findingPlatform -> "플랫폼 확인 중"
                        item.platform == Platform.UNKNOWN -> "플랫폼 선택"
                        else -> item.platform.label
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
                SupportText(message = platformSummary(item))
            }
            AppIcon(
                symbol = AppSymbol.NEXT,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(if (expanded) -90f else 90f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!expanded && errors?.hasErrors == true) {
            Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
                (listOfNotNull(platformError, errors.linkError, errors.unitError, errors.groupError) + errors.ranges.values)
                    .distinct()
                    .forEach { InputError(message = it) }
            }
        }
        if (expanded) {
            val link = remember(key1 = item.rawLink) { parseRegistrationLink(item.rawLink) }
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PlatformPicker(
                    item = item,
                    enabled = enabled,
                    onAction = onAction,
                    modifier = Modifier.fillMaxWidth(),
                )
                platformError?.let { InputError(message = it) }
                RegistrationField(
                    field = linkField,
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
                if (link.canLookupMetadata) {
                    SupportText(message = "불러오면 이 작품의 제목·작가·표지를 링크에서 확인한 값으로 덮어써요. 이 항목의 플랫폼도 링크에 맞추고, 보유 범위는 유지해요.")
                } else if (link.isPlatformHome) {
                    SupportText(message = "플랫폼 홈 링크예요. 작품 상세 페이지에서 다시 공유하거나 직접 입력해 주세요.")
                } else if (link.url != null && link.error == null) {
                    SupportText(message = "이 링크에서는 작품 정보를 불러올 수 없어요. 직접 입력해 주세요.")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { onAction(RegistrationAction.FetchMetadata(item.id)) },
                        enabled = fetchEnabled && link.canLookupMetadata,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("fetchMetadata-${item.id}"),
                    ) {
                        Text(
                            text = if (metadata is RegistrationMetadataState.Failed &&
                                metadata.itemId == item.id
                            ) {
                                "정보 다시 불러오기"
                            } else {
                                "정보 불러오기"
                            },
                        )
                    }
                    LinkInfoButton(
                        item = item,
                        linkField = linkField,
                    )
                    TextButton(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("openLink-${item.id}"),
                    ) { Text(text = "링크 열기") }
                    TextButton(
                        onClick = { linkField.clearText() },
                        enabled = enabled && item.rawLink.isNotEmpty(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clearLink-${item.id}"),
                    ) { Text(text = "링크 제거") }
                }
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    FieldLabel(label = "보유 단위")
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
                    rangeState.SaveableStateProvider(key = "ranges") {
                        item.ranges.forEach { range ->
                            key(range.id) {
                                OwnershipRange(
                                    item = item,
                                    range = range,
                                    error = errors?.ranges?.get(range.id),
                                    enabled = enabled,
                                    fields = fields,
                                    onAction = onAction,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { onAction(RegistrationAction.AddRange(item.id)) },
                            enabled = enabled,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("addRange-${item.id}"),
                        ) { Text(text = "범위 추가") }
                        RemovePlatform(
                            itemId = item.id,
                            enabled = enabled,
                            onAction = onAction,
                        )
                    }
                    SupportText(message = "하나만 등록하려면 양쪽에 같은 번호를 입력해 주세요.")
                    errors?.groupError?.let { InputError(message = it) }
                }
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
internal fun RegistrationLookupStatus(
    state: RegistrationUiState,
    onAction: (RegistrationAction) -> Unit,
) {
    if (state.lookingUp) {
        LoadingBanner(onAction = onAction)
        return
    }
    val metadata = state.metadata
    val message = when (metadata) {
        is RegistrationMetadataState.Failed -> {
            "${metadata.message} 직접 입력할 수 있어요."
        }

        is RegistrationMetadataState.Succeeded -> {
            val item = state.items.firstOrNull { it.id == metadata.itemId } ?: return
            "${item.platform.label} 작품 정보를 반영했어요."
        }

        RegistrationMetadataState.Cancelled -> {
            "불러오기를 취소했어요. 이어서 직접 입력해 주세요."
        }

        else -> {
            return
        }
    }
    val failed = metadata is RegistrationMetadataState.Failed
    Text(
        text = message,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .background(
                if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                RoundedCornerShape(12.dp),
            ).padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(if (metadata is RegistrationMetadataState.Failed) "metadataStatus-${metadata.itemId}" else "metadataResult")
            .semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
        color = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun OwnershipRange(
    item: RegistrationItem,
    range: RegistrationRange,
    error: String?,
    enabled: Boolean,
    fields: RegistrationFormFields,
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
                field = fields.rememberField(
                    id = RegistrationTextKey.Start(item.id, range.id),
                    value = range.start,
                ),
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
                field = fields.rememberField(
                    id = RegistrationTextKey.End(item.id, range.id),
                    value = range.end,
                ),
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
private fun LinkInfoButton(
    item: RegistrationItem,
    linkField: TextFieldState,
) {
    var showInfo by rememberSaveable(item.id) { mutableStateOf(false) }
    TextButton(
        onClick = { showInfo = true },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("linkFacts-${item.id}"),
    ) { Text(text = "링크 정보") }
    if (!showInfo) return

    val rawLink = linkField.text.toString()
    val link = remember(key1 = rawLink) { parseRegistrationLink(rawLink) }
    val finalUrl = item.metadataResult
        ?.takeIf { it.originalUrl == link.url }
        ?.finalUrl
        ?.takeUnless { it.isBlank() || it == link.url }
    Dialog(
        onDismissRequest = { showInfo = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = 366.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "링크 정보",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(top = 8.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    FieldLabel(label = "원본 링크")
                    Text(
                        text = link.url ?: link.error ?: "확인된 링크가 없어요.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (finalUrl != null) {
                        FieldLabel(
                            label = "확인한 최종 링크",
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            text = finalUrl,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Button(
                    onClick = { showInfo = false },
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.medium,
                ) { Text(text = "닫기") }
            }
        }
    }
}

@Composable
private fun FieldLabel(
    label: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = label,
        modifier = modifier,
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
    val state = RegistrationUiState()
    SekariTheme(darkTheme = false) {
        RegistrationScreen(
            state = state,
            coverFile = null,
            coverLoading = false,
            snackbar = remember { SnackbarHostState() },
            onPickCover = {},
            onFieldEdit = { state.textValue(it.key) },
            onAction = { _, _ -> null },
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
        RegistrationScreen(
            state = state,
            coverFile = null,
            coverLoading = false,
            snackbar = remember { SnackbarHostState() },
            onPickCover = {},
            onFieldEdit = { state.textValue(it.key) },
            onAction = { _, _ -> null },
        )
    }
}

@Preview(name = "조회 실패 · 수동 입력", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun RegistrationFailurePreview() {
    val state =
        RegistrationUiState(metadata = RegistrationMetadataState.Failed(1, "작품 정보를 확인하지 못했어요."))
    SekariTheme(darkTheme = true) {
        RegistrationScreen(
            state = state,
            coverFile = null,
            coverLoading = false,
            snackbar = remember { SnackbarHostState() },
            onPickCover = {},
            onFieldEdit = { state.textValue(it.key) },
            onAction = { _, _ -> null },
        )
    }
}
