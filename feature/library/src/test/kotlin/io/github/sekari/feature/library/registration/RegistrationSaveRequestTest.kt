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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RegistrationSaveRequestTest {
    private val bookA = ridiBook(101, "작품 A", "작가 A")
    private val bookB = ridiBook(202, "작품 B", "작가 B")

    @Test
    fun replacingALinkSavesTheNewBooksTitleAuthorAndLink() {
        val first = RegistrationUiState().loadLink(1, 10, bookA)
        val sameUrl = reduceRegistration(first, RegistrationAction.LinkChanged(1, "공유한 작품\n${bookA.originalUrl}"))
        assertEquals("작품 A", sameUrl.title)
        assertEquals("작가 A", sameUrl.author)

        val request = sameUrl.loadLink(1, 11, bookB).toNewWorkRequest()

        assertEquals("작품 B", request.title)
        assertEquals("작가 B", request.authorDisplay)
        assertEquals(bookB.originalUrl, request.items.single().rawInput)
        assertEquals(bookB, request.items.single().metadata)

        val withoutAuthor = bookB.copy(metadata = bookB.metadata.copy(authorDisplay = null))
        assertNull(first.loadLink(1, 11, withoutAuthor).toNewWorkRequest().authorDisplay)
    }

    @Test
    fun replacingALinkPreservesEachManuallyEditedFieldIncludingAnExplicitlyClearedValue() {
        val first = RegistrationUiState().loadLink(1, 10, bookA)
        val editedTitle = reduceRegistration(first, RegistrationAction.TitleChanged("내 제목"))
        val withTitle = editedTitle.loadLink(1, 11, bookB).toNewWorkRequest()
        assertEquals("내 제목", withTitle.title)
        assertNull(withTitle.authorDisplay)

        for (author in listOf("내 작가", "")) {
            val editedAuthor = reduceRegistration(first, RegistrationAction.AuthorChanged(author))
            val withAuthor = editedAuthor.loadLink(1, 11, bookB).toNewWorkRequest()
            assertEquals("작품 B", withAuthor.title)
            assertEquals(author.ifEmpty { null }, withAuthor.authorDisplay)
        }

        val clearedTitle = reduceRegistration(first, RegistrationAction.TitleChanged(""))
        val afterLookup = clearedTitle.loadLink(1, 11, bookB)
        assertEquals("", afterLookup.title)
        assertThrows(IllegalArgumentException::class.java) { afterLookup.toNewWorkRequest() }
    }

    @Test
    fun conflictingAuthorsStayInTheirOwnRowsUntilOneIsChosen() {
        val titled = reduceRegistration(RegistrationUiState(), RegistrationAction.TitleChanged("내 작품"))
        val first = titled.loadLink(1, 10, bookA)
        val added = reduceRegistration(first, RegistrationAction.AddItem)
        val otherId = added.items.last().id
        val both = added.loadLink(otherId, 11, bookB)
        assertNull(both.toNewWorkRequest().authorDisplay)
        assertEquals(listOf(bookA, bookB), both.items.map { it.metadataResult })

        val chooseB = RegistrationAction.ApplyAuthorCandidate(otherId, bookB.originalUrl)
        assertEquals(both, reduceRegistration(both, chooseB.copy(itemId = 1)))
        val edited = reduceRegistration(both, RegistrationAction.AuthorChanged("직접 입력한 작가"))
        val selected = reduceRegistration(edited, chooseB)
        assertEquals("내 작품", selected.title)
        assertEquals("작가 B", selected.toNewWorkRequest().authorDisplay)

        val changed = reduceRegistration(selected, RegistrationAction.LinkChanged(otherId, ""))
        assertEquals("작가 B", changed.author)
        assertEquals(changed, reduceRegistration(changed, chooseB))
    }

    @Test
    fun matchingTitleWithOuterWhitespaceStillFillsTheAuthor() {
        val initial = reduceRegistration(RegistrationUiState(), RegistrationAction.TitleChanged("  작품 A "))
        val request = initial.loadLink(1, 10, bookA).toNewWorkRequest()
        assertEquals("  작품 A ", request.title)
        assertEquals("작가 A", request.authorDisplay)
    }

    @Test
    fun replacingOneRowsLinkPreservesAFieldFilledByAnotherRow() {
        val titleOnly = bookA.copy(metadata = bookA.metadata.copy(authorDisplay = null))
        val first = RegistrationUiState().loadLink(1, 10, titleOnly)
        val withSecondRow = reduceRegistration(first, RegistrationAction.AddItem)
        val otherId = withSecondRow.items.last().id
        val second = withSecondRow.loadLink(otherId, 11, ridiBook(102, "작품 A", "작가 A"))

        val changed = reduceRegistration(second, RegistrationAction.LinkChanged(otherId, bookB.originalUrl))

        assertEquals("작품 A", changed.title)
        assertNull(changed.toNewWorkRequest().authorDisplay)
        assertEquals(titleOnly, changed.items.first().metadataResult)

        val removed = reduceRegistration(second, RegistrationAction.RemoveItem(otherId))
        assertEquals("작품 A", removed.title)
        assertNull(removed.toNewWorkRequest().authorDisplay)
    }

    @Test
    fun replacingALinkAfterDraftRestoreRefreshesOnlyAutoFilledFields() {
        val first = RegistrationUiState().loadLink(1, 10, bookA)
        val restored = requireNotNull(registrationStateFromSavedValues(first.toSavedValues()))
        val request = restored.loadLink(1, 11, bookB).toNewWorkRequest()
        assertEquals("작품 B", request.title)
        assertEquals("작가 B", request.authorDisplay)

        val edited = reduceRegistration(first, RegistrationAction.AuthorChanged(""))
        val restoredEdit = requireNotNull(registrationStateFromSavedValues(edited.toSavedValues()))
        val withEdit = restoredEdit.loadLink(1, 11, bookB).toNewWorkRequest()
        assertEquals("작품 B", withEdit.title)
        assertNull(withEdit.authorDisplay)
    }

    @Test
    fun replacingALinkInALegacyDraftPreservesFieldsWithUnknownOrigin() {
        val legacy = listOf("1", "기존 제목", "", "UNKNOWN", "false", "true", "2", "false", "1", "1", "RIDI", bookA.originalUrl, "", "0")
        val restored = requireNotNull(registrationStateFromSavedValues(legacy))
        val request = restored.loadLink(1, 11, bookB).toNewWorkRequest()
        assertEquals("기존 제목", request.title)
        assertNull(request.authorDisplay)
    }

    @Test
    fun versionTwoDraftRestoresFieldOriginsAndLeavesAnUncheckedShortLinkUsable() {
        val url = "https://naver.me/legacy"
        val legacy = listOf("2", "기존 제목", "내 작가", "UNKNOWN", "1", "true", "2", "false", "1", "1", "RIDI", url, "", "0")

        val restored = requireNotNull(registrationStateFromSavedValues(legacy))

        assertEquals(1L, restored.titleSourceItemId)
        assertEquals(emptyMap<String, Platform>(), restored.resolvedShortLinkPlatforms)
        assertEquals(
            Platform.RIDI,
            restored
                .toNewWorkRequest()
                .items
                .single()
                .platform,
        )
        val replaced = restored.loadLink(1, 11, bookB).toNewWorkRequest()
        assertEquals("작품 B", replaced.title)
        assertEquals("내 작가", replaced.authorDisplay)
    }

    @Test
    fun titleAloneIgnoresBlankPlatformRowsAndDoesNotRequireMetadata() {
        val state = RegistrationUiState(title = "직접 입력", metadata = RegistrationMetadataState.Failed(1, "조회 실패"))

        assertEquals(NewWorkRequest(title = "직접 입력", kind = "UNKNOWN"), state.toNewWorkRequest())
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
        val state = RegistrationUiState(title = "수동 제목", items = listOf(item))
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
        assertEquals(listOf(Platform.NAVER_SERIES, Platform.NAVER_SERIES), corrected.toNewWorkRequest().items.map { it.platform })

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
        val state = RegistrationUiState(title = "작품", items = listOf(holdings))

        assertThrows(IllegalArgumentException::class.java) { state.toNewWorkRequest() }
    }

    @Test
    fun lookupOrClosingLocksAnOtherwiseValidRequest() {
        val state = RegistrationUiState(title = "직접 입력")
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
