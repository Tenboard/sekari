package io.github.sekari.feature.library.registration

import io.github.sekari.data.model.Platform

// Leave room in saved instance state for navigation and the rest of the activity.
private const val MAX_DRAFT_ESTIMATED_BYTES = 128 * 1024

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
        addAll(listOf("1", title, author, kind.name, titleEdited.toString(), authorEdited.toString(), nextId.toString()))
        add((metadata is RegistrationMetadataState.Loading || metadata == RegistrationMetadataState.Cancelled).toString())
        add(items.size.toString())
        for (item in items) {
            addAll(listOf(item.id.toString(), item.platform.name, item.rawLink, item.unit?.name.orEmpty(), item.ranges.size.toString()))
            for (range in item.ranges) addAll(listOf(range.id.toString(), range.start, range.end))
        }
    }

internal fun registrationStateFromSavedValues(values: List<String>): RegistrationUiState? {
    if (!registrationDraftFitsSavedState(values)) return null
    var index = 0

    fun read(): String = values[index++]
    return try {
        require(read() == "1")
        val title = read()
        val author = read()
        val kind = RegistrationKind.valueOf(read())
        val titleEdited = read().toBooleanStrict()
        val authorEdited = read().toBooleanStrict()
        val nextId = read().toLong()
        val cancelled = read().toBooleanStrict()
        val itemCount = read().toInt().also { require(it >= 0 && it <= (values.size - index) / 5) }
        val ids = mutableSetOf<Long>()

        fun readId(): Long = read().toLong().also { require(it > 0 && it < nextId && ids.add(it)) }
        val items =
            List(itemCount) {
                val id = readId()
                val platform = Platform.valueOf(read())
                val rawLink = read()
                val unit = read().takeIf { it.isNotEmpty() }?.let(RegistrationUnit::valueOf)
                val rangeCount = read().toInt().also { require(it >= 0 && it <= (values.size - index) / 3) }
                val ranges = List(rangeCount) { RegistrationRange(readId(), read(), read()) }
                RegistrationItem(id, platform, rawLink, unit, ranges)
            }
        require(index == values.size && nextId > 0 && nextId < Long.MAX_VALUE - 2)
        RegistrationUiState(
            title = title,
            author = author,
            kind = kind,
            items = items,
            titleEdited = titleEdited,
            authorEdited = authorEdited,
            metadata = if (cancelled) RegistrationMetadataState.Cancelled else RegistrationMetadataState.NotRequested,
            nextId = nextId,
        )
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }
}
