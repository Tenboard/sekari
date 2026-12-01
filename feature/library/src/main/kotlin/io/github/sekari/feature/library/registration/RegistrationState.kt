package io.github.sekari.feature.library.registration

import io.github.sekari.data.Work
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ShareInputError
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.share.parseShareInput
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.feature.library.holdingRangeError
import io.github.sekari.feature.library.registration.RegistrationMetadataState.Loading
import io.github.sekari.feature.library.workAuthorError
import io.github.sekari.feature.library.workTitleError
import io.github.sekari.feature.library.workTitleLengthError

internal enum class RegistrationKind(
    val label: String,
) {
    UNKNOWN("미지정"),
    COMIC("만화"),
    LIGHT_NOVEL("라이트노벨"),
}

internal enum class RegistrationUnit(
    val label: String,
) {
    VOLUME("권"),
    EPISODE("화"),
}

internal data class RegistrationRange(
    val id: Long,
    val start: String = "",
    val end: String = "",
) {
    val hasInput: Boolean get() = start.isNotBlank() || end.isNotBlank()

    fun toNumberRange(): LongRange? {
        if (start.isBlank() || end.isBlank() || holdingRangeError(start, end) != null) return null
        return start.trim().toLong()..end.trim().toLong()
    }
}

internal data class RegistrationItem(
    val id: Long,
    val platform: Platform = Platform.UNKNOWN,
    val rawLink: String = "",
    val unit: RegistrationUnit? = null,
    val ranges: List<RegistrationRange> = emptyList(),
    val metadataResult: WorkMetadataResult? = null,
    val urlSource: ValueSource? = null,
) {
    val hasInput: Boolean
        get() = platform != Platform.UNKNOWN || rawLink.isNotBlank() || unit != null || ranges.any { it.hasInput }
}

internal sealed interface RegistrationMetadataState {
    data object NotRequested : RegistrationMetadataState

    data class Loading(
        val requestId: Long,
        val itemId: Long,
        val url: String,
        val platform: Platform,
    ) : RegistrationMetadataState

    data class Succeeded(
        val itemId: Long,
    ) : RegistrationMetadataState

    data class Failed(
        val itemId: Long,
        val message: String,
    ) : RegistrationMetadataState

    data object Cancelled : RegistrationMetadataState
}

internal data class RegistrationWorkInfoOverride(
    val itemId: Long,
    val originalUrl: String,
    val platform: Platform,
    val previousKind: RegistrationKind,
) {
    fun matches(state: RegistrationUiState): Boolean =
        state.items.any { it.id == itemId && it.platform == platform && parseRegistrationLink(it.rawLink).url == originalUrl }
}

internal data class RegistrationUiState(
    val title: String = "",
    val author: String = "",
    val kind: RegistrationKind = RegistrationKind.UNKNOWN,
    val items: List<RegistrationItem> = listOf(RegistrationItem(1, ranges = listOf(RegistrationRange(2)))),
    val titleEdited: Boolean = false,
    val metadata: RegistrationMetadataState = RegistrationMetadataState.NotRequested,
    val showDiscardConfirmation: Boolean = false,
    val closeRequested: Boolean = false,
    val nextId: Long = 3,
    val resolvedShortLinkPlatforms: Map<String, Platform> = emptyMap(),
    val workInfoOverride: RegistrationWorkInfoOverride? = null,
    val workInfoLoading: Boolean = false,
) {
    val lookingUp: Boolean get() = metadata is Loading || workInfoLoading
    val inputLocked: Boolean get() = lookingUp || closeRequested
    val hasInput: Boolean
        get() = title.isNotEmpty() || author.isNotEmpty() || kind != RegistrationKind.UNKNOWN || items.any { it.hasInput }
    val validation: RegistrationValidation get() = validateRegistration(this)

    fun resetDraft(): RegistrationUiState = RegistrationUiState(resolvedShortLinkPlatforms = resolvedShortLinkPlatforms)
}

internal data class RegistrationLinkInfo(
    val url: String? = null,
    val detectedPlatform: Platform = Platform.UNKNOWN,
    val supported: Boolean = false,
    val isPlatformHome: Boolean = false,
    val error: String? = null,
) {
    val canLookupMetadata: Boolean get() = url != null && error == null && supported
}

private fun Platform.conflictsWith(other: Platform): Boolean = this != Platform.UNKNOWN && other != Platform.UNKNOWN && this != other

private fun platformMismatchMessage(
    selected: Platform,
    confirmed: Platform,
    canLookup: Boolean,
): String {
    val guidance = if (canLookup) "정보를 불러오거나 플랫폼을 수정해 주세요." else "플랫폼이나 링크를 수정해 주세요."
    return "선택한 플랫폼은 ${selected.label}이고 링크의 플랫폼은 ${confirmed.label}예요. $guidance"
}

internal fun parseRegistrationLink(rawLink: String): RegistrationLinkInfo {
    val parsed = parseShareInput(rawLink)
    return RegistrationLinkInfo(
        url = parsed.originalUrl,
        detectedPlatform = parsed.urlPlatform,
        supported = parsed.canFetchMetadata,
        isPlatformHome = parsed.isPlatformHome,
        error =
            when (parsed.error) {
                ShareInputError.INPUT_TOO_LONG -> "링크 또는 공유 내용은 ${MAX_SHARE_LENGTH}자 이내로 입력해 주세요."
                ShareInputError.MISSING_URL, ShareInputError.MULTIPLE_URLS -> "http 또는 https 링크 하나를 입력해 주세요."
                ShareInputError.INVALID_URL -> "올바른 http 또는 https 링크를 입력해 주세요."
                null -> null
            },
    )
}

internal data class RegistrationItemErrors(
    val platformError: String? = null,
    val linkError: String? = null,
    val unitError: String? = null,
    val groupError: String? = null,
    val ranges: Map<Long, String> = emptyMap(),
) {
    val hasErrors: Boolean
        get() = platformError != null || linkError != null || unitError != null || groupError != null || ranges.isNotEmpty()
}

internal data class RegistrationValidation(
    val titleError: String?,
    val authorError: String?,
    val kindError: String?,
    val items: Map<Long, RegistrationItemErrors>,
) {
    val isValid: Boolean get() = titleError == null && authorError == null && kindError == null && items.values.none { it.hasErrors }
}

private data class EnteredRange(
    val itemId: Long,
    val rangeId: Long,
    val platform: Platform,
    val unit: RegistrationUnit,
    val numbers: LongRange,
)

private fun validateRegistration(state: RegistrationUiState): RegistrationValidation {
    val errors = linkedMapOf<Long, RegistrationItemErrors>()
    val enteredRanges = mutableListOf<EnteredRange>()
    val itemsByEditionAndUrl = mutableMapOf<Pair<RegistrationUnit?, String>, MutableList<Long>>()
    for (item in state.items) {
        if (!item.hasInput) continue
        val link = parseRegistrationLink(item.rawLink)
        if (link.url != null) {
            itemsByEditionAndUrl.getOrPut(item.unit to link.url) { mutableListOf() }.add(item.id)
        }
        val rangeErrors = item.ranges.mapNotNull { range -> holdingRangeError(range.start, range.end)?.let { range.id to it } }.toMap()
        val hasRange = item.ranges.any { it.start.isNotBlank() || it.end.isNotBlank() }
        val linkPlatform = state.resolvedShortLinkPlatforms[link.url] ?: link.detectedPlatform
        val linkError = when {
            link.error != null -> link.error
            item.platform.conflictsWith(linkPlatform) -> platformMismatchMessage(item.platform, linkPlatform, link.canLookupMetadata)
            else -> null
        }
        errors[item.id] =
            RegistrationItemErrors(
                platformError = if (item.platform == Platform.UNKNOWN && (item.rawLink.isNotBlank() || hasRange)) "플랫폼을 선택해 주세요." else null,
                linkError = linkError,
                unitError = if (hasRange && item.unit == null) "권 또는 화를 선택해 주세요." else null,
                groupError = if (item.rawLink.isBlank() && !hasRange) "보유 범위를 입력하거나 항목을 삭제해 주세요." else null,
                ranges = rangeErrors,
            )
        if (item.platform != Platform.UNKNOWN && item.unit != null) {
            for (range in item.ranges) {
                val numbers = range.toNumberRange() ?: continue
                enteredRanges += EnteredRange(item.id, range.id, item.platform, item.unit, numbers)
            }
        }
    }
    for (itemIds in itemsByEditionAndUrl.values.filter { it.size > 1 }) {
        for (id in itemIds) {
            errors[id] = errors.getValue(id).copy(groupError = "같은 단위에 같은 링크가 있어요. 보유 범위는 한 항목에 추가해 주세요.")
        }
    }
    for ((index, range) in enteredRanges.withIndex()) {
        for (other in enteredRanges.take(index)) {
            if (range.platform == other.platform && range.unit == other.unit && range.numbers.first <= other.numbers.last &&
                other.numbers.first <= range.numbers.last
            ) {
                for (conflict in listOf(range, other)) {
                    val itemErrors = errors.getValue(conflict.itemId)
                    errors[conflict.itemId] = itemErrors.copy(ranges = itemErrors.ranges + (conflict.rangeId to "같은 플랫폼에서 같은 단위의 범위가 겹쳐요."))
                }
            }
        }
    }
    return RegistrationValidation(
        titleError = workTitleError(state.title),
        authorError = workAuthorError(state.author),
        kindError = if (state.kind == RegistrationKind.UNKNOWN) "작품 종류를 선택해 주세요." else null,
        items = errors,
    )
}

internal sealed interface RegistrationAction {
    data object Register : RegistrationAction

    data class ApplyWorkInfo(
        val itemId: Long,
        val originalUrl: String,
        val work: Work,
    ) : RegistrationAction

    data class UseLinkInfo(
        val source: RegistrationWorkInfoOverride,
    ) : RegistrationAction

    data class TitleChanged(
        val value: String,
    ) : RegistrationAction

    data class AuthorChanged(
        val value: String,
    ) : RegistrationAction

    data class KindChanged(
        val value: RegistrationKind,
    ) : RegistrationAction

    data object AddItem : RegistrationAction

    data class RemoveItem(
        val itemId: Long,
    ) : RegistrationAction

    data class PlatformChanged(
        val itemId: Long,
        val platform: Platform,
    ) : RegistrationAction

    data class LinkChanged(
        val itemId: Long,
        val value: String,
    ) : RegistrationAction

    data class UnitChanged(
        val itemId: Long,
        val unit: RegistrationUnit?,
    ) : RegistrationAction

    data class AddRange(
        val itemId: Long,
    ) : RegistrationAction

    data class RemoveRange(
        val itemId: Long,
        val rangeId: Long,
    ) : RegistrationAction

    data class RangeStartChanged(
        val itemId: Long,
        val rangeId: Long,
        val value: String,
    ) : RegistrationAction

    data class RangeEndChanged(
        val itemId: Long,
        val rangeId: Long,
        val value: String,
    ) : RegistrationAction

    data class FetchMetadata(
        val itemId: Long,
    ) : RegistrationAction

    data class MetadataStarted(
        val itemId: Long,
        val requestId: Long,
    ) : RegistrationAction

    data class MetadataSucceeded(
        val requestId: Long,
        val result: WorkMetadataResult,
    ) : RegistrationAction

    data class MetadataFailed(
        val requestId: Long,
        val message: String,
    ) : RegistrationAction

    data object Reset : RegistrationAction

    data object CancelMetadata : RegistrationAction

    data object RequestClose : RegistrationAction

    data object DismissClose : RegistrationAction

    data object ConfirmClose : RegistrationAction
}

internal fun reduceRegistration(
    state: RegistrationUiState,
    action: RegistrationAction,
): RegistrationUiState {
    if (state.closeRequested) return state
    when (action) {
        RegistrationAction.RequestClose -> {
            return state.copy(showDiscardConfirmation = state.hasInput, closeRequested = !state.hasInput)
        }

        RegistrationAction.DismissClose -> {
            return state.copy(showDiscardConfirmation = false)
        }

        RegistrationAction.ConfirmClose -> {
            return state.copy(showDiscardConfirmation = false, closeRequested = true, metadata = RegistrationMetadataState.Cancelled)
        }

        RegistrationAction.CancelMetadata -> {
            return if (state.metadata is RegistrationMetadataState.Loading) {
                state.copy(
                    metadata = RegistrationMetadataState.Cancelled,
                )
            } else {
                state
            }
        }

        RegistrationAction.Register, is RegistrationAction.FetchMetadata -> {
            return state
        }

        is RegistrationAction.MetadataSucceeded -> {
            val loading = state.metadata as? RegistrationMetadataState.Loading ?: return state
            val item = state.items.firstOrNull { it.id == loading.itemId } ?: return state
            val result = action.result
            val link = parseRegistrationLink(item.rawLink)
            if (loading.requestId != action.requestId || link.url != loading.url ||
                item.platform != loading.platform || result.originalUrl != loading.url ||
                !link.canLookupMetadata || result.resolvedPlatform == Platform.UNKNOWN ||
                link.detectedPlatform.conflictsWith(result.resolvedPlatform)
            ) {
                return state
            }
            val title = result.metadata.title
                ?.value
                ?.takeIf { workTitleLengthError(it) == null }
            val author = result.metadata.authorDisplay
                ?.value
                ?.takeIf { workAuthorError(it) == null }
            return state
                .copy(
                    title = title ?: state.title,
                    titleEdited = title == null && state.titleEdited,
                    author = author ?: state.author,
                    resolvedShortLinkPlatforms = if (link.detectedPlatform == Platform.UNKNOWN) {
                        state.resolvedShortLinkPlatforms + (result.originalUrl to result.resolvedPlatform)
                    } else {
                        state.resolvedShortLinkPlatforms
                    },
                    items =
                        state.items.map {
                            if (it.id == item.id) it.copy(platform = result.resolvedPlatform, metadataResult = result) else it
                        },
                    metadata = RegistrationMetadataState.Succeeded(item.id),
                    workInfoOverride = state.workInfoOverride?.let { source ->
                        if (source.itemId == item.id && source.originalUrl == result.originalUrl) {
                            source.copy(platform = result.resolvedPlatform)
                        } else {
                            source
                        }
                    },
                ).withoutStaleWorkInfo()
        }

        is RegistrationAction.MetadataFailed -> {
            val loading = state.metadata as? RegistrationMetadataState.Loading ?: return state
            val item = state.items.firstOrNull { it.id == loading.itemId } ?: return state
            return if (loading.requestId == action.requestId && parseRegistrationLink(item.rawLink).url == loading.url &&
                item.platform == loading.platform
            ) {
                state.copy(metadata = RegistrationMetadataState.Failed(item.id, action.message))
            } else {
                state
            }
        }

        else -> {}
    }
    if (state.inputLocked) return state

    fun changeItem(
        id: Long,
        transform: (RegistrationItem) -> RegistrationItem,
    ): RegistrationUiState = state.copy(items = state.items.map { if (it.id == id) transform(it) else it })

    fun changeRange(
        itemId: Long,
        rangeId: Long,
        transform: (RegistrationRange) -> RegistrationRange,
    ): RegistrationUiState =
        changeItem(itemId) { item ->
            item.copy(
                ranges = item.ranges.map { range -> if (range.id == rangeId) transform(range) else range },
            )
        }

    return when (action) {
        is RegistrationAction.ApplyWorkInfo -> {
            if (state.showDiscardConfirmation) return state
            val item = state.items.firstOrNull { it.id == action.itemId } ?: return state
            if (parseRegistrationLink(item.rawLink).url != action.originalUrl) return state
            val kind = RegistrationKind.entries.firstOrNull { it.name == action.work.kind } ?: return state
            val previous = state.workInfoOverride?.takeIf { it.matches(state) && it.itemId == item.id }
            state.copy(
                title = action.work.title,
                author = action.work.authorDisplay.orEmpty(),
                kind = kind,
                titleEdited = false,
                workInfoOverride = previous ?: RegistrationWorkInfoOverride(item.id, action.originalUrl, item.platform, state.kind),
            )
        }

        is RegistrationAction.UseLinkInfo -> {
            if (state.showDiscardConfirmation) return state
            val source = state.workInfoOverride ?: return state
            if (source != action.source || !source.matches(state)) return state
            val item = state.items.first { it.id == source.itemId }
            val candidates = item.metadataResult
                ?.takeIf { it.originalUrl == source.originalUrl && it.resolvedPlatform == item.platform }
                ?.metadata
                ?: parseShareInput(item.rawLink).candidates
            state.copy(
                title = candidates.title
                    ?.value
                    ?.takeIf { workTitleLengthError(it) == null }
                    .orEmpty(),
                author = candidates.authorDisplay
                    ?.value
                    ?.takeIf { workAuthorError(it) == null }
                    .orEmpty(),
                kind = source.previousKind,
                titleEdited = true,
                workInfoOverride = null,
            )
        }

        is RegistrationAction.TitleChanged -> {
            state.copy(title = action.value, titleEdited = true)
        }

        is RegistrationAction.AuthorChanged -> {
            state.copy(author = action.value)
        }

        is RegistrationAction.KindChanged -> {
            if (state.kind == action.value) state else state.copy(kind = action.value, workInfoOverride = null)
        }

        RegistrationAction.AddItem -> {
            state.copy(
                items =
                    state.items + RegistrationItem(state.nextId, ranges = listOf(RegistrationRange(state.nextId + 1))),
                nextId = state.nextId + 2,
            )
        }

        is RegistrationAction.RemoveItem -> {
            state.copy(items = state.items.filterNot { it.id == action.itemId }, metadata = RegistrationMetadataState.NotRequested)
        }

        is RegistrationAction.PlatformChanged -> {
            changeItem(action.itemId) { item ->
                item.copy(
                    platform = action.platform,
                    metadataResult = item.metadataResult?.takeIf { it.resolvedPlatform == action.platform },
                )
            }.copy(metadata = RegistrationMetadataState.NotRequested)
        }

        is RegistrationAction.LinkChanged -> {
            changeItem(action.itemId) { item ->
                val newUrl = parseRegistrationLink(action.value).url
                val source = if (item.urlSource == ValueSource.SHARED_TEXT && newUrl != parseRegistrationLink(item.rawLink).url) {
                    ValueSource.USER
                } else {
                    item.urlSource
                }
                item.copy(
                    rawLink = action.value,
                    metadataResult = item.metadataResult?.takeIf { it.originalUrl == newUrl },
                    urlSource = source,
                )
            }.copy(metadata = RegistrationMetadataState.NotRequested)
        }

        is RegistrationAction.UnitChanged -> {
            changeItem(action.itemId) { it.copy(unit = action.unit) }
        }

        is RegistrationAction.AddRange -> {
            if (state.items.any { it.id == action.itemId }) {
                changeItem(action.itemId) {
                    it.copy(
                        ranges =
                            it.ranges + RegistrationRange(state.nextId),
                    )
                }.copy(nextId = state.nextId + 1)
            } else {
                state
            }
        }

        is RegistrationAction.RemoveRange -> {
            changeItem(action.itemId) {
                it.copy(
                    ranges =
                        it.ranges.filterNot { range ->
                            range.id ==
                                action.rangeId
                        },
                )
            }
        }

        is RegistrationAction.RangeStartChanged -> {
            changeRange(action.itemId, action.rangeId) { it.copy(start = action.value) }
        }

        is RegistrationAction.RangeEndChanged -> {
            changeRange(action.itemId, action.rangeId) { it.copy(end = action.value) }
        }

        is RegistrationAction.MetadataStarted -> {
            val item = state.items.firstOrNull { it.id == action.itemId } ?: return state
            val link = parseRegistrationLink(item.rawLink)
            if (link.url == null || !link.canLookupMetadata) {
                state
            } else {
                state.copy(metadata = Loading(action.requestId, item.id, link.url, item.platform))
            }
        }

        RegistrationAction.Reset -> {
            state.resetDraft()
        }
    }.withoutStaleWorkInfo()
}

private fun RegistrationUiState.withoutStaleWorkInfo(): RegistrationUiState =
    if (workInfoOverride != null && !workInfoOverride.matches(this)) copy(workInfoOverride = null) else this
