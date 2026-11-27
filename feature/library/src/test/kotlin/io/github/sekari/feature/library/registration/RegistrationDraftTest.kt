package io.github.sekari.feature.library.registration

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationDraftTest {
    private val url = "https://ridibooks.com/books/123"
    private val source = RegistrationWorkInfoOverride(1, url, Platform.RIDI, RegistrationKind.LIGHT_NOVEL)
    private val item = RegistrationItem(
        1,
        Platform.RIDI,
        url,
        RegistrationUnit.VOLUME,
        listOf(RegistrationRange(2, "1", "3")),
        urlSource = ValueSource.SHARED_TEXT,
    )
    private val draft = RegistrationUiState(
        title = "작품",
        author = "작가",
        kind = RegistrationKind.COMIC,
        titleEdited = true,
        items = listOf(item),
    )

    // Historical fixtures must not use the current writer: changing it must not change old test data.
    private val legacyDrafts = mapOf(
        1 to "1|작품|작가|COMIC|true|false|3|true|1|1|RIDI|$url|VOLUME|1|2|1|3".split('|'),
        2 to "2|작품|작가|COMIC|true|false|3|true|1|1|RIDI|$url|VOLUME|1|2|1|3".split('|'),
        3 to "3|작품|작가|COMIC|true|false|3|1|1|1|R-|$url|VOLUME|1|2|1|3".split('|'),
        4 to "4|작품|작가|COMIC|1|3|1|1|1|R-|$url|VOLUME|1|2|1|3".split('|'),
        5 to "5|작품|작가|COMIC|1|3|1|1|1|R-S|$url|VOLUME|1|2|1|3".split('|'),
        6 to "6|작품|작가|COMIC|1|3|1|1|1|R-S|$url|VOLUME|1|2|1|3|1|LIGHT_NOVEL".split('|'),
    )

    @Test
    fun ordinaryAndDatabaseDraftsAlwaysUseTheCurrentFormat() {
        for (state in listOf(draft, draft.copy(workInfoOverride = source))) {
            val values = state.toSavedValues()
            assertEquals("7", values.first())
            assertEquals(state, registrationStateFromSavedValues(values))
        }
    }

    @Test
    fun everyLegacyDraftRestoresAndIsRewrittenInTheCurrentFormat() {
        for ((version, values) in legacyDrafts) {
            val restored = requireNotNull(registrationStateFromSavedValues(values))
            val expected = draft.copy(
                items = listOf(item.copy(urlSource = if (version >= 5) ValueSource.SHARED_TEXT else null)),
                metadata = RegistrationMetadataState.Cancelled,
                workInfoOverride = if (version == 6) source else null,
            )
            assertEquals("v$version", expected, restored)
            val rewritten = restored.toSavedValues()
            assertEquals("7", rewritten.first())
            assertEquals(expected, registrationStateFromSavedValues(rewritten))
        }
    }

    @Test
    fun interruptedStateAndOptionalWorkInfoHaveIndependentFlags() {
        for (flags in 0..3) {
            val hasWorkInfo = flags >= 2
            val interrupted = flags % 2 == 1
            val values = legacyDrafts.getValue(5).toMutableList().apply {
                this[0] = "7"
                this[6] = flags.toString()
                if (hasWorkInfo) addAll(listOf("1", "LIGHT_NOVEL"))
            }
            val expected = draft.copy(
                metadata = if (interrupted) RegistrationMetadataState.Cancelled else RegistrationMetadataState.NotRequested,
                workInfoOverride = if (hasWorkInfo) source else null,
            )
            assertEquals(expected, registrationStateFromSavedValues(values))
            assertEquals(values, expected.toSavedValues())
        }
    }

    @Test
    fun truncatedOrUnexpectedWorkInfoExtensionsAreRejected() {
        val legacy = legacyDrafts.getValue(6)
        val current = legacy.toMutableList().apply {
            this[0] = "7"
            this[6] = "3"
        }
        for (values in listOf(legacy, current)) {
            assertNull(registrationStateFromSavedValues(values.dropLast(1)))
            assertNull(registrationStateFromSavedValues(values.dropLast(2)))
            assertNull(registrationStateFromSavedValues(values + "trailing"))
            assertNull(registrationStateFromSavedValues(values.toMutableList().apply { this[lastIndex] = "INVALID" }))
            assertNull(registrationStateFromSavedValues(values.toMutableList().apply { this[lastIndex - 1] = "999" }))
        }
        val ordinary = legacyDrafts.getValue(5).toMutableList().apply { this[0] = "7" }
        assertNull(registrationStateFromSavedValues(ordinary + listOf("1", "LIGHT_NOVEL")))
    }

    @Test
    fun unsupportedVersionsAndStatusCodesAreRejected() {
        val current = legacyDrafts.getValue(5).toMutableList().apply { this[0] = "7" }
        for (version in listOf("0", "8", "unknown-version")) {
            assertNull(registrationStateFromSavedValues(current.toMutableList().apply { this[0] = version }))
        }
        for (flags in listOf("-1", "4", "01", "true", "")) {
            assertNull(registrationStateFromSavedValues(current.toMutableList().apply { this[6] = flags }))
        }
        for ((version, values) in legacyDrafts.filterKeys { it >= 3 }) {
            val statusIndex = if (version == 3) 7 else 6
            assertNull(registrationStateFromSavedValues(values.toMutableList().apply { this[statusIndex] = "2" }))
        }
    }

    @Test
    fun legacyDraftsAtTheSavedLimitCanBeRewrittenWithoutGrowing() {
        for (hasWorkInfo in listOf(false, true)) {
            val legacy = legacyDraftAtSavedLimit(hasWorkInfo)
            assertTrue(registrationDraftFitsSavedState(legacy))
            assertFalse(registrationDraftFitsSavedState(legacy.toMutableList().apply { this[2] += "가" }))

            val restored = requireNotNull(registrationStateFromSavedValues(legacy))
            val rewritten = restored.toSavedValues()
            assertEquals("7", rewritten.first())
            assertEquals(estimatedBytes(legacy), estimatedBytes(rewritten))
            assertTrue(registrationDraftFitsSavedState(rewritten))
            assertEquals(restored, registrationStateFromSavedValues(rewritten))
        }
    }

    @Test
    fun legacyShortLinkPlatformsAndSourcesSurviveTheUpgrade() {
        val shortUrl = "https://naver.me/example"
        for (values in legacyDrafts.filterKeys { it >= 3 }.values) {
            val changed = values.map {
                when (it) {
                    url -> shortUrl
                    "R-" -> "SS"
                    "R-S" -> "SSS"
                    else -> it
                }
            }
            val restored = requireNotNull(registrationStateFromSavedValues(changed))
            assertEquals(Platform.NAVER_SERIES, restored.items.single().platform)
            assertEquals(mapOf(shortUrl to Platform.NAVER_SERIES), restored.resolvedShortLinkPlatforms)
            assertEquals(restored, registrationStateFromSavedValues(restored.toSavedValues()))
        }
    }

    private fun legacyDraftAtSavedLimit(hasWorkInfo: Boolean): List<String> {
        val values = arrayListOf(if (hasWorkInfo) "6" else "5", "작품", "", "COMIC", "1", "9", "0", "4")
        for (id in listOf(1, 3, 5, 7)) {
            values.addAll(listOf(id.toString(), "R-S", "$url?padding=${"a".repeat(15_000)}", "VOLUME", "1", (id + 1).toString(), "1", "3"))
        }
        if (hasWorkInfo) values.addAll(listOf("1", "LIGHT_NOVEL"))
        val authorLength = (128 * 1024 - estimatedBytes(values)) / 2
        require(authorLength in 1..MAX_SHARE_LENGTH)
        values[2] = "가".repeat(authorLength)
        return values
    }

    private fun estimatedBytes(values: List<String>): Int = values.sumOf { it.length * 2 + 16 }
}
