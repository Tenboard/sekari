package io.github.sekari.feature.library.registration

import io.github.sekari.data.metadata.MetadataUrlPolicy
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource

// Leave room in saved instance state for navigation and the rest of the activity.
private const val MAX_DRAFT_ESTIMATED_BYTES = 128 * 1024
private const val CURRENT_DRAFT_VERSION = 7
private const val FLAG_INTERRUPTED = 1
private const val FLAG_WORK_INFO = 2

// Fixed-width codes let a lookup record its outcome even when the draft is at the saved-state limit.
private val Platform.draftCode: Char
    get() = when (this) {
        Platform.UNKNOWN -> '-'
        Platform.RIDI -> 'R'
        Platform.NAVER_SERIES -> 'S'
        Platform.KAKAO_PAGE -> 'K'
    }

private fun platformFromDraftCode(code: Char): Platform = requireNotNull(Platform.entries.firstOrNull { it.draftCode == code })

internal fun registrationDraftFitsSavedState(values: List<String>): Boolean {
    var estimatedBytes = 0L
    for (value in values) {
        estimatedBytes += value.length * 2L + 16L
        if (estimatedBytes > MAX_DRAFT_ESTIMATED_BYTES) return false
    }
    return true
}

internal fun RegistrationUiState.toSavedValues(): ArrayList<String> =
    arrayListOf<String>().apply {
        val workInfoSource = workInfoOverride
        addAll(listOf(CURRENT_DRAFT_VERSION.toString(), title, author, kind.name))
        add(if (titleEdited) "1" else "0")
        add(nextId.toString())
        val interrupted =
            metadata is RegistrationMetadataState.Loading || metadata == RegistrationMetadataState.Cancelled || workInfoLoading
        // Reuse the one-character status field so ordinary v5 drafts keep the same saved-state budget.
        val flags = (if (interrupted) FLAG_INTERRUPTED else 0) or (if (workInfoSource != null) FLAG_WORK_INFO else 0)
        add(flags.toString())
        add(items.size.toString())
        for (item in items) {
            val resolved = if (resolvedShortLinkPlatforms.isNotEmpty()) {
                resolvedShortLinkPlatforms[parseRegistrationLink(item.rawLink).url]
            } else {
                null
            }
            val platforms = "${item.platform.draftCode}${resolved?.draftCode ?: Platform.UNKNOWN.draftCode}"
            val source = when (item.urlSource) {
                null -> ""
                ValueSource.SHARED_TEXT -> "S"
                ValueSource.USER -> "U"
                else -> error("등록 링크의 입력 출처를 확인해 주세요.")
            }
            addAll(listOf(item.id.toString(), platforms + source, item.rawLink, item.unit?.name.orEmpty(), item.ranges.size.toString()))
            for (range in item.ranges) addAll(listOf(range.id.toString(), range.start, range.end))
        }
        if (workInfoSource != null) addAll(listOf(workInfoSource.itemId.toString(), workInfoSource.previousKind.name))
    }

internal fun registrationStateFromSavedValues(values: List<String>): RegistrationUiState? {
    if (!registrationDraftFitsSavedState(values)) return null
    var index = 0

    fun read(): String = values[index++]
    return try {
        val version = read().toInt()
        require(version in 1..CURRENT_DRAFT_VERSION)
        val title = read()
        val author = read()
        val kind = RegistrationKind.valueOf(read())
        val titleOrigin = read()
        val legacyAuthorOrigin = if (version < 4) read() else null
        val nextId = read().toLong()
        val flags = readDraftFlags(version, read())
        val itemCount = read().toInt().also { require(it >= 0 && it <= (values.size - index) / 5) }
        val ids = mutableSetOf<Long>()
        val resolvedPlatforms = mutableMapOf<String, Platform>()

        fun readId(): Long = read().toLong().also { require(it in 1..<nextId && ids.add(it)) }
        val items =
            List(itemCount) {
                val id = readId()
                val platforms = read()
                val rawLink = read()
                val platform = if (version >= 3) {
                    require(platforms.length == 2 || (version >= 5 && platforms.length == 3))
                    val resolved = platformFromDraftCode(platforms[1])
                    if (resolved != Platform.UNKNOWN) {
                        val url = requireNotNull(parseRegistrationLink(rawLink).url)
                        require(MetadataUrlPolicy.isNaverShortLinkHost(url))
                        val previous = resolvedPlatforms.put(url, resolved)
                        require(previous == null || previous == resolved)
                    }
                    platformFromDraftCode(platforms[0])
                } else {
                    Platform.valueOf(platforms)
                }
                val unit = read().takeIf { it.isNotEmpty() }?.let(RegistrationUnit::valueOf)
                val rangeCount = read().toInt().also { require(it >= 0 && it <= (values.size - index) / 3) }
                val ranges = List(rangeCount) { RegistrationRange(readId(), read(), read()) }
                val sourceCode = if (version >= 5) platforms.getOrNull(2) else null
                val urlSource = when (sourceCode) {
                    null -> null
                    'S' -> ValueSource.SHARED_TEXT
                    'U' -> ValueSource.USER
                    else -> throw IllegalArgumentException("알 수 없는 등록 링크의 입력 출처입니다.")
                }
                RegistrationItem(id, platform, rawLink, unit, ranges, urlSource = urlSource)
            }
        val workInfoOverride = if (version == 6 || flags and FLAG_WORK_INFO != 0) {
            val itemId = read().toLong()
            val item = requireNotNull(items.firstOrNull { it.id == itemId })
            val url = requireNotNull(parseRegistrationLink(item.rawLink).url)
            RegistrationWorkInfoOverride(item.id, url, item.platform, RegistrationKind.valueOf(read()))
        } else {
            null
        }
        require(index == values.size && nextId > 0 && nextId < Long.MAX_VALUE - 2)

        fun checkLegacyOrigin(origin: String) {
            if (origin == "true" || origin == "false") return
            val id = origin.toLong()
            require(version >= 2 && items.any { it.id == id })
        }

        val titleEdited = if (version >= 4) {
            require(titleOrigin == "0" || titleOrigin == "1")
            titleOrigin == "1"
        } else {
            checkLegacyOrigin(titleOrigin)
            checkLegacyOrigin(requireNotNull(legacyAuthorOrigin))
            titleOrigin == "true"
        }
        RegistrationUiState(
            title = title,
            author = author,
            kind = kind,
            items = items,
            titleEdited = titleEdited,
            resolvedShortLinkPlatforms = resolvedPlatforms,
            metadata = if (flags and FLAG_INTERRUPTED != 0) RegistrationMetadataState.Cancelled else RegistrationMetadataState.NotRequested,
            nextId = nextId,
            workInfoOverride = workInfoOverride,
        )
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }
}

private fun readDraftFlags(
    version: Int,
    value: String,
): Int =
    when {
        version < 3 -> {
            if (value.toBooleanStrict()) FLAG_INTERRUPTED else 0
        }

        version < 7 -> {
            require(value == "0" || value == "1")
            value.toInt()
        }

        else -> {
            require(value.length == 1)
            value.toInt().also { require(it in 0..(FLAG_INTERRUPTED or FLAG_WORK_INFO)) }
        }
    }
