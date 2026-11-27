package io.github.sekari.feature.library.registration

import io.github.sekari.data.EditionUnit
import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RegistrationSaveRequestTest {
    private val bookA = ridiBook(101, "작품 A", "작가 A")
    private val bookB = ridiBook(202, "작품 B", "작가 B")

    @Test
    fun changingOnlyTheSharedTextKeepsTheSameVerifiedLinkForSaving() {
        val first = RegistrationUiState(kind = RegistrationKind.COMIC).loadLink(1, 10, bookA)
        val raw = "공유한 작품\n${bookA.originalUrl}"
        val changed = reduceRegistration(first, RegistrationAction.LinkChanged(1, raw))
        val saved = changed.toNewWorkRequest()

        assertEquals("작품 A", saved.title)
        assertEquals("작가 A", saved.authorDisplay)
        assertEquals(bookA, saved.items.single().metadata)
        assertEquals(raw, saved.items.single().rawInput)
    }

    @Test
    fun theLastFetchedRowsFieldsAreSavedAndOtherRowsKeepTheirLinks() {
        val first = RegistrationUiState(kind = RegistrationKind.COMIC).loadLink(1, 10, bookA)
        val added = reduceRegistration(first, RegistrationAction.AddItem)
        val otherId = added.items.last().id
        val both = added.loadLink(otherId, 11, bookB)
        val latest = both.toNewWorkRequest()

        assertEquals("작품 B", latest.title)
        assertEquals("작가 B", latest.authorDisplay)
        assertEquals(listOf(bookA, bookB), latest.items.map { it.metadata })

        val edited = reduceRegistration(both, RegistrationAction.AuthorChanged("직접 수정"))
        assertEquals("직접 수정", edited.toNewWorkRequest().authorDisplay)
        val refreshed = edited.loadLink(1, 12, bookA).toNewWorkRequest()
        assertEquals("작품 A", refreshed.title)
        assertEquals("작가 A", refreshed.authorDisplay)
        assertEquals(listOf(bookA, bookB), refreshed.items.map { it.metadata })
    }

    @Test
    fun commonValuesStayUntilAnotherLookupSucceedsAndMissingFieldsArePreserved() {
        val first = RegistrationUiState(kind = RegistrationKind.COMIC).loadLink(1, 10, bookA)
        val changed = reduceRegistration(first, RegistrationAction.LinkChanged(1, bookB.originalUrl))
        assertNull(changed.items.single().metadataResult)
        assertEquals("작품 A", changed.title)
        assertEquals("작가 A", changed.author)

        val loading = reduceRegistration(changed, RegistrationAction.MetadataStarted(1, 11))
        val failed = reduceRegistration(loading, RegistrationAction.MetadataFailed(11, "조회 실패"))
        assertEquals("작품 A", failed.toNewWorkRequest().title)
        assertEquals("작가 A", failed.toNewWorkRequest().authorDisplay)

        val withoutAuthor = bookB.copy(metadata = bookB.metadata.copy(authorDisplay = null))
        val updated = failed.loadLink(1, 12, withoutAuthor)
        assertEquals("작품 B", updated.toNewWorkRequest().title)
        assertEquals("작가 A", updated.toNewWorkRequest().authorDisplay)
        val removed = reduceRegistration(updated, RegistrationAction.RemoveItem(1))
        assertEquals("작품 B", removed.toNewWorkRequest().title)
        assertEquals("작가 A", removed.toNewWorkRequest().authorDisplay)
    }

    @Test
    fun legacyDraftsKeepExistingValuesUntilTheUserFetchesAgain() {
        val url = "https://naver.me/legacy"
        for (draft in listOf(
            listOf("1", "기존 제목", "내 작가", "UNKNOWN", "false", "true", "2", "false", "1", "1", "RIDI", url, "", "0"),
            listOf("2", "기존 제목", "내 작가", "UNKNOWN", "1", "true", "2", "false", "1", "1", "RIDI", url, "", "0"),
            listOf("3", "기존 제목", "내 작가", "UNKNOWN", "1", "true", "2", "0", "1", "1", "RS", url, "", "0"),
            listOf("4", "기존 제목", "내 작가", "UNKNOWN", "1", "2", "0", "1", "1", "RS", url, "", "0"),
        )) {
            val restored = requireNotNull(registrationStateFromSavedValues(draft))
            assertEquals(RegistrationKind.UNKNOWN, restored.kind)
            assertThrows(IllegalArgumentException::class.java) { restored.toNewWorkRequest() }
            val classified = reduceRegistration(restored, RegistrationAction.KindChanged(RegistrationKind.COMIC))
            assertEquals("기존 제목", restored.title)
            assertEquals("내 작가", restored.author)
            assertEquals(Platform.RIDI, restored.items.single().platform)
            assertNull(restored.items.single().urlSource)
            if (draft.first() in listOf("3", "4")) {
                assertEquals(Platform.NAVER_SERIES, restored.resolvedShortLinkPlatforms[url])
                assertThrows(IllegalArgumentException::class.java) { classified.toNewWorkRequest() }
            } else {
                assertEquals(
                    Platform.RIDI,
                    classified
                        .toNewWorkRequest()
                        .items
                        .single()
                        .platform,
                )
            }

            val replaced = classified.loadLink(1, 11, bookB).toNewWorkRequest()
            assertEquals("작품 B", replaced.title)
            assertEquals("작가 B", replaced.authorDisplay)
        }
    }

    @Test
    fun restoringAnOlderShortLinkKeepsItsConfirmedPlatformWithoutFetchingAgain() {
        val url = "https://naver.me/legacy/work"
        val values = listOf("4", "기존 제목", "기존 작가", "COMIC", "0", "2", "0", "1", "1", "SS", url, "", "0")
        val restored = requireNotNull(registrationStateFromSavedValues(values))

        assertFalse(parseRegistrationLink(url).canLookupMetadata)
        val request = restored.toNewWorkRequest()
        assertEquals("기존 제목", request.title)
        assertEquals("기존 작가", request.authorDisplay)
        assertEquals(url, request.items.single().rawInput)
        assertEquals(Platform.NAVER_SERIES, request.resolvedShortLinkPlatforms[url])
        val mismatched = reduceRegistration(restored, RegistrationAction.PlatformChanged(1, Platform.RIDI))
        assertThrows(IllegalArgumentException::class.java) { mismatched.toNewWorkRequest() }
    }

    @Test
    fun aTitleWithUnspecifiedKindCannotBecomeANewWorkRequest() {
        val initial = RegistrationUiState(title = "종류를 고르지 않은 작품")
        assertFalse(initial.validation.isValid)
        assertThrows(IllegalArgumentException::class.java) { initial.toNewWorkRequest() }

        val classified = reduceRegistration(initial, RegistrationAction.KindChanged(RegistrationKind.COMIC))
        assertEquals("COMIC", classified.toNewWorkRequest().kind)
    }

    @Test
    fun titleAloneIgnoresBlankPlatformRowsAndDoesNotRequireMetadata() {
        val state =
            RegistrationUiState(title = "직접 입력", kind = RegistrationKind.COMIC, metadata = RegistrationMetadataState.Failed(1, "조회 실패"))

        assertEquals(NewWorkRequest(title = "직접 입력", kind = "COMIC"), state.toNewWorkRequest())
    }

    @Test
    fun usesCurrentWorkFieldsAndKeepsRawInputMetadataAndSeparateEditionRanges() {
        val url = "https://naver.me/example?from=share#detail"
        val rawInput = "공유 제목\n출처 : 시리즈\n$url"
        val metadata = WorkMetadataResult(
            originalUrl = url,
            finalUrl = "https://series.naver.com/comic/detail.series?productNo=17",
            resolvedPlatform = Platform.NAVER_SERIES,
            metadata = WorkMetadata(
                title = MetadataCandidate("페이지 제목", ValueSource.HTML),
                authorDisplay = MetadataCandidate("페이지 작가", ValueSource.HTML),
            ),
        )
        val state = RegistrationUiState(
            title = "직접 수정한 제목",
            author = "직접 수정한 작가",
            kind = RegistrationKind.LIGHT_NOVEL,
            items = listOf(
                RegistrationItem(id = 3, platform = Platform.NAVER_SERIES, rawLink = rawInput, metadataResult = metadata),
                RegistrationItem(
                    id = 4,
                    platform = Platform.RIDI,
                    unit = RegistrationUnit.VOLUME,
                    ranges = listOf(RegistrationRange(8, " 1", "3 "), RegistrationRange(9), RegistrationRange(10, "7", "7")),
                ),
                RegistrationItem(
                    id = 5,
                    platform = Platform.RIDI,
                    unit = RegistrationUnit.EPISODE,
                    ranges = listOf(RegistrationRange(11, "1", "3")),
                ),
            ),
        )

        assertEquals(
            NewWorkRequest(
                title = state.title,
                kind = "LIGHT_NOVEL",
                authorDisplay = state.author,
                items = listOf(
                    NewWorkItem(platform = Platform.NAVER_SERIES, rawInput = rawInput, metadata = metadata),
                    NewWorkItem(platform = Platform.RIDI, unit = EditionUnit.VOLUME, ranges = listOf(1L..3L, 7L..7L)),
                    NewWorkItem(platform = Platform.RIDI, unit = EditionUnit.EPISODE, ranges = listOf(1L..3L)),
                ),
            ),
            state.toNewWorkRequest(),
        )
    }

    @Test
    fun checkedShortLinkMustMatchTheSelectedPlatformButTheCacheDoesNotReapplyMetadata() {
        val original = "https://naver.me/old"
        val metadata = WorkMetadataResult(
            originalUrl = original,
            finalUrl = "https://series.naver.com/comic/detail.series?productNo=1",
            resolvedPlatform = Platform.NAVER_SERIES,
            metadata = WorkMetadata(),
        )
        val item = RegistrationItem(id = 1, platform = Platform.RIDI, rawLink = original)
        val state = RegistrationUiState(title = "수동 제목", kind = RegistrationKind.COMIC, items = listOf(item))
        val cache = mapOf(original to metadata)

        assertNull(
            state
                .toNewWorkRequest()
                .items
                .single()
                .metadata,
        )
        assertThrows(IllegalArgumentException::class.java) { state.toNewWorkRequest(cache) }
        val appliedMismatch = state.copy(items = listOf(item.copy(metadataResult = metadata)))
        assertThrows(IllegalArgumentException::class.java) { appliedMismatch.toNewWorkRequest() }

        val corrected = state.copy(items = listOf(item.copy(platform = Platform.NAVER_SERIES))).toNewWorkRequest(cache)
        assertEquals(Platform.NAVER_SERIES, corrected.items.single().platform)
        assertEquals("수동 제목", corrected.title)
        assertNull(corrected.items.single().metadata)

        val changed = item.copy(rawLink = "https://naver.me/new", metadataResult = metadata)
        val newLink = state.copy(items = listOf(changed)).toNewWorkRequest(cache)
        assertEquals(changed.rawLink, newLink.items.single().rawInput)
        assertNull(newLink.items.single().metadata)
    }

    @Test
    fun restoredResolutionValidatesEveryRowWithThatUrlAndDoesNotApplyToAReplacementUrl() {
        val original = "https://naver.me/book?source=1"
        val draft = RegistrationUiState(
            kind = RegistrationKind.COMIC,
            title = "작품",
            items = listOf(
                RegistrationItem(1, Platform.NAVER_SERIES, original, RegistrationUnit.VOLUME),
                RegistrationItem(2, Platform.RIDI, "공유한 작품\n$original", RegistrationUnit.EPISODE),
            ),
            resolvedShortLinkPlatforms = mapOf(original to Platform.NAVER_SERIES),
            nextId = 3,
        )
        val restored = requireNotNull(registrationStateFromSavedValues(draft.toSavedValues()))

        assertNull(
            restored.validation.items
                .getValue(1)
                .linkError,
        )
        assertThrows(IllegalArgumentException::class.java) { restored.toNewWorkRequest() }
        val corrected = reduceRegistration(restored, RegistrationAction.PlatformChanged(2, Platform.NAVER_SERIES))
        val request = corrected.toNewWorkRequest()
        assertEquals(listOf(Platform.NAVER_SERIES, Platform.NAVER_SERIES), request.items.map { it.platform })
        assertEquals(mapOf(original to Platform.NAVER_SERIES), request.resolvedShortLinkPlatforms)
        assertNull(request.items.first().metadata)

        val newUrl = "https://naver.me/book?source=2"
        val replaced = reduceRegistration(restored, RegistrationAction.LinkChanged(2, newUrl))
        val item = replaced.toNewWorkRequest().items.last()
        assertEquals(Platform.RIDI, item.platform)
        assertEquals(newUrl, item.rawInput)
    }

    @Test
    fun invalidPartialRangeRejectsTheEntireRequest() {
        val holdings = RegistrationItem(
            id = 1,
            platform = Platform.RIDI,
            unit = RegistrationUnit.VOLUME,
            ranges = listOf(RegistrationRange(2, "1", "3"), RegistrationRange(3, "5", "")),
        )
        val state = RegistrationUiState(title = "작품", kind = RegistrationKind.COMIC, items = listOf(holdings))

        assertThrows(IllegalArgumentException::class.java) { state.toNewWorkRequest() }
    }

    @Test
    fun lookupOrClosingLocksAnOtherwiseValidRequest() {
        val state = RegistrationUiState(title = "직접 입력", kind = RegistrationKind.COMIC)
        val loading = RegistrationMetadataState.Loading(1, 1, "https://naver.me/example", Platform.NAVER_SERIES)

        assertThrows(IllegalStateException::class.java) { state.copy(metadata = loading).toNewWorkRequest() }
        assertThrows(IllegalStateException::class.java) { state.copy(closeRequested = true).toNewWorkRequest() }
    }

    private fun ridiBook(
        id: Int,
        title: String,
        author: String,
    ): WorkMetadataResult {
        val url = "https://ridibooks.com/books/$id"
        return WorkMetadataResult(
            originalUrl = url,
            finalUrl = url,
            resolvedPlatform = Platform.RIDI,
            metadata = WorkMetadata(
                title = MetadataCandidate(title, ValueSource.HTML),
                authorDisplay = MetadataCandidate(author, ValueSource.HTML),
            ),
        )
    }

    private fun RegistrationUiState.loadLink(
        itemId: Long,
        requestId: Long,
        result: WorkMetadataResult,
    ): RegistrationUiState {
        val linked = reduceRegistration(this, RegistrationAction.LinkChanged(itemId, result.originalUrl))
        val loading = reduceRegistration(linked, RegistrationAction.MetadataStarted(itemId, requestId))
        return reduceRegistration(loading, RegistrationAction.MetadataSucceeded(requestId, result))
    }
}
