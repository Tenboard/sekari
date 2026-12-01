package io.github.sekari.feature.library.registration

internal sealed interface RegistrationTextKey {
    data object Title : RegistrationTextKey

    data object Author : RegistrationTextKey

    data class Link(
        val itemId: Long,
    ) : RegistrationTextKey

    data class Start(
        val itemId: Long,
        val rangeId: Long,
    ) : RegistrationTextKey

    data class End(
        val itemId: Long,
        val rangeId: Long,
    ) : RegistrationTextKey
}

internal typealias RegistrationTextValues = Map<RegistrationTextKey, String>

internal fun RegistrationUiState.textValue(key: RegistrationTextKey): String? =
    when (key) {
        RegistrationTextKey.Title -> title
        RegistrationTextKey.Author -> author
        is RegistrationTextKey.Link -> items.firstOrNull { it.id == key.itemId }?.rawLink
        is RegistrationTextKey.Start -> range(key.itemId, key.rangeId)?.start
        is RegistrationTextKey.End -> range(key.itemId, key.rangeId)?.end
    }

private fun RegistrationUiState.range(
    itemId: Long,
    rangeId: Long,
): RegistrationRange? = items.firstOrNull { it.id == itemId }?.ranges?.firstOrNull { it.id == rangeId }

internal fun RegistrationUiState.textValues(): RegistrationTextValues =
    buildMap {
        put(RegistrationTextKey.Title, title)
        put(RegistrationTextKey.Author, author)
        for (item in items) {
            put(RegistrationTextKey.Link(item.id), item.rawLink)
            for (range in item.ranges) {
                put(RegistrationTextKey.Start(item.id, range.id), range.start)
                put(RegistrationTextKey.End(item.id, range.id), range.end)
            }
        }
    }

internal data class RegistrationFormInput(
    val draft: RegistrationTextValues,
    val values: RegistrationTextValues,
) {
    fun editsFor(state: RegistrationUiState): List<RegistrationAction> {
        if (values == draft) return emptyList()
        val current = state.textValues()
        return values.mapNotNull { (key, value) ->
            val original = draft[key] ?: return@mapNotNull null
            RegistrationFieldEdit(key, original, value).actionIfCurrent(current[key])
        }
    }
}

internal data class RegistrationFieldEdit(
    val key: RegistrationTextKey,
    val original: String,
    val value: String,
) {
    fun actionIfCurrent(current: String?): RegistrationAction? {
        // A lookup, reset or removal can supersede text that the screen still displays.
        if (value == original || current != original) return null
        return when (key) {
            RegistrationTextKey.Title -> RegistrationAction.TitleChanged(value)
            RegistrationTextKey.Author -> RegistrationAction.AuthorChanged(value)
            is RegistrationTextKey.Link -> RegistrationAction.LinkChanged(key.itemId, value)
            is RegistrationTextKey.Start -> RegistrationAction.RangeStartChanged(key.itemId, key.rangeId, value)
            is RegistrationTextKey.End -> RegistrationAction.RangeEndChanged(key.itemId, key.rangeId, value)
        }
    }
}
