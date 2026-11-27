package io.github.sekari.feature.library.registration

import io.github.sekari.data.Work
import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationWorkInfoStateTest {
    private val url = "https://series.naver.com/comic/detail.series?productNo=123"
    private val work = Work(id = 7, title = "저장한 제목", kind = "COMIC", authorDisplay = "만화 작가", coverFileName = "cover.png")

    @Test
    fun applyingWorkInfoPreservesEveryPlatformItemAndTheOriginalKind() {
        val initial = linkedState().copy(kind = RegistrationKind.LIGHT_NOVEL)
        val applied = reduceRegistration(initial, RegistrationAction.ApplyWorkInfo(1, url, work))

        assertEquals(work.title, applied.title)
        assertEquals(work.authorDisplay, applied.author)
        assertEquals(RegistrationKind.COMIC, applied.kind)
        assertEquals(initial.items, applied.items)
        assertEquals(initial.metadata, applied.metadata)
        assertEquals(initial.resolvedShortLinkPlatforms, applied.resolvedShortLinkPlatforms)
        assertEquals(RegistrationKind.LIGHT_NOVEL, applied.workInfoOverride?.previousKind)
        val another = reduceRegistration(applied, RegistrationAction.ApplyWorkInfo(1, url, work.copy(id = 8, kind = "LIGHT_NOVEL")))
        assertEquals(applied.workInfoOverride, another.workInfoOverride)
        assertEquals("LIGHT_NOVEL", another.toNewWorkRequest().kind)
    }

    @Test
    fun linkInfoClearsMissingFieldsAndRestoresUnspecifiedKind() {
        val initial = linkedState(WorkMetadata())
        val applied = reduceRegistration(initial, RegistrationAction.ApplyWorkInfo(1, url, work))
        assertTrue(applied.validation.isValid)

        val restored = reduceRegistration(applied, RegistrationAction.UseLinkInfo(requireNotNull(applied.workInfoOverride)))

        assertEquals("", restored.title)
        assertEquals("", restored.author)
        assertEquals(RegistrationKind.UNKNOWN, restored.kind)
        assertEquals(initial.items, restored.items)
        assertNull(restored.workInfoOverride)
        assertFalse(restored.validation.isValid)
        assertEquals("작품 종류를 선택해 주세요.", restored.validation.kindError)
        assertThrows(IllegalArgumentException::class.java) { restored.toNewWorkRequest() }
    }

    @Test
    fun linkInfoUsesOnlyItsOwnValuesThenAllowsAnExplicitKindSelection() {
        val initial = linkedState(WorkMetadata(title = MetadataCandidate("링크 제목", ValueSource.HTML)))
        val applied = reduceRegistration(initial, RegistrationAction.ApplyWorkInfo(1, url, work))
        val restored = reduceRegistration(applied, RegistrationAction.UseLinkInfo(requireNotNull(applied.workInfoOverride)))
        val classified = reduceRegistration(restored, RegistrationAction.KindChanged(RegistrationKind.LIGHT_NOVEL))
        val request = classified.toNewWorkRequest()

        assertEquals("링크 제목", request.title)
        assertNull(request.authorDisplay)
        assertEquals("LIGHT_NOVEL", request.kind)
        assertEquals(
            url,
            request.items
                .first()
                .metadata
                ?.originalUrl,
        )
        assertEquals(listOf(1L..3L), request.items.first().ranges)
        assertEquals(initial.items, classified.items)
    }

    @Test
    fun changingTheSourceLinkPlatformOrRemovingTheItemInvalidatesTheOverride() {
        val applied = reduceRegistration(linkedState(), RegistrationAction.ApplyWorkInfo(1, url, work))
        val source = requireNotNull(applied.workInfoOverride)
        for (action in listOf(
            RegistrationAction.LinkChanged(1, "https://series.naver.com/comic/detail.series?productNo=456"),
            RegistrationAction.PlatformChanged(1, Platform.RIDI),
            RegistrationAction.RemoveItem(1),
            RegistrationAction.Reset,
        )) {
            val changed = reduceRegistration(applied, action)
            assertNull(changed.workInfoOverride)
            assertEquals(changed, reduceRegistration(changed, RegistrationAction.UseLinkInfo(source)))
        }
        val changed = reduceRegistration(applied, RegistrationAction.LinkChanged(1, "https://naver.me/new"))
        assertEquals(changed, reduceRegistration(changed, RegistrationAction.ApplyWorkInfo(1, url, work)))
    }

    @Test
    fun unrelatedItemEditsKeepTheSourceWhileAnotherSourceCannotUseItsAction() {
        val applied = reduceRegistration(linkedState(), RegistrationAction.ApplyWorkInfo(1, url, work))
        val source = requireNotNull(applied.workInfoOverride)
        val changed = reduceRegistration(applied, RegistrationAction.LinkChanged(3, "https://ridibooks.com/books/456"))

        assertEquals(source, changed.workInfoOverride)
        assertEquals(changed, reduceRegistration(changed, RegistrationAction.UseLinkInfo(source.copy(itemId = 3))))
    }

    @Test
    fun lookupAndClosePreventCommonInfoActions() {
        val applied = reduceRegistration(linkedState(), RegistrationAction.ApplyWorkInfo(1, url, work))
        val source = requireNotNull(applied.workInfoOverride)
        val loading = reduceRegistration(applied, RegistrationAction.MetadataStarted(1, 10))
        val closed = reduceRegistration(applied, RegistrationAction.ConfirmClose)
        val confirmation = reduceRegistration(applied, RegistrationAction.RequestClose)
        for (state in listOf(loading, closed, confirmation)) {
            assertEquals(state, reduceRegistration(state, RegistrationAction.ApplyWorkInfo(1, url, work)))
            assertEquals(state, reduceRegistration(state, RegistrationAction.UseLinkInfo(source)))
        }
    }

    @Test
    fun aVerifiedPlatformCorrectionKeepsTheKindFromBeforeApplyingWorkInfo() {
        val shortUrl = "https://naver.me/confirmed"
        val item = RegistrationItem(1, rawLink = shortUrl, ranges = listOf(RegistrationRange(2)))
        val initial = RegistrationUiState(items = listOf(item))
        val applied = reduceRegistration(initial, RegistrationAction.ApplyWorkInfo(1, shortUrl, work))
        val loading = reduceRegistration(applied, RegistrationAction.MetadataStarted(1, 10))
        val result = WorkMetadataResult(shortUrl, url, Platform.NAVER_SERIES, WorkMetadata())
        val corrected = reduceRegistration(loading, RegistrationAction.MetadataSucceeded(10, result))
        val refreshed = reduceRegistration(corrected, RegistrationAction.ApplyWorkInfo(1, shortUrl, work))
        val restored = reduceRegistration(refreshed, RegistrationAction.UseLinkInfo(requireNotNull(refreshed.workInfoOverride)))

        assertEquals(Platform.NAVER_SERIES, corrected.workInfoOverride?.platform)
        assertEquals(RegistrationKind.UNKNOWN, restored.kind)
        assertEquals(Platform.NAVER_SERIES, restored.items.single().platform)
    }

    @Test
    fun draftRestoreKeepsTheOriginalKindWithoutRestoringMetadataOrMessages() {
        val applied = reduceRegistration(linkedState(), RegistrationAction.ApplyWorkInfo(1, url, work))
        val values = applied.toSavedValues()
        assertEquals("6", values.first())
        val restored = requireNotNull(registrationStateFromSavedValues(values))

        assertEquals(applied.workInfoOverride, restored.workInfoOverride)
        assertEquals(applied.title, restored.title)
        assertEquals(applied.author, restored.author)
        assertEquals(applied.kind, restored.kind)
        assertNull(restored.items.first().metadataResult)
        assertEquals(RegistrationMetadataState.NotRequested, restored.metadata)
        val fromShare = reduceRegistration(restored, RegistrationAction.UseLinkInfo(requireNotNull(restored.workInfoOverride)))
        assertEquals("공유 제목", fromShare.title)
        assertEquals("", fromShare.author)
        assertEquals(RegistrationKind.UNKNOWN, fromShare.kind)
    }

    @Test
    fun candidateLookupDoesNotResumeOrKeepTheFormLockedAfterRestoration() {
        val loading = linkedState().copy(workInfoLoading = true)
        assertTrue(loading.inputLocked)
        val restored = requireNotNull(registrationStateFromSavedValues(loading.toSavedValues()))
        assertFalse(restored.workInfoLoading)
        assertFalse(restored.inputLocked)
        assertEquals(RegistrationMetadataState.Cancelled, restored.metadata)
        assertEquals(loading.title, restored.title)
        assertEquals(loading.items.map { it.copy(metadataResult = null) }, restored.items)
    }

    @Test
    fun malformedSourceDraftsAreRejectedAndVersionFiveDraftsStillRestore() {
        val applied = reduceRegistration(linkedState(), RegistrationAction.ApplyWorkInfo(1, url, work))
        val values = applied.toSavedValues()
        assertNull(registrationStateFromSavedValues(values.toMutableList().apply { this[lastIndex] = "INVALID" }))
        assertNull(registrationStateFromSavedValues(values.toMutableList().apply { this[lastIndex - 1] = "999" }))

        val ordinary = linkedState().toSavedValues()
        assertEquals("5", ordinary.first())
        val restored = requireNotNull(registrationStateFromSavedValues(ordinary))
        assertEquals(RegistrationKind.UNKNOWN, restored.kind)
        assertNull(restored.workInfoOverride)
        assertEquals(ordinary, restored.toSavedValues())
    }

    private fun linkedState(metadata: WorkMetadata = WorkMetadata(title = MetadataCandidate("링크 제목", ValueSource.HTML))) =
        RegistrationUiState(
            title = "공유 제목",
            items = listOf(
                RegistrationItem(
                    id = 1,
                    platform = Platform.NAVER_SERIES,
                    rawLink = "공유 제목\n$url",
                    unit = RegistrationUnit.VOLUME,
                    ranges = listOf(RegistrationRange(2, "1", "3")),
                    metadataResult = WorkMetadataResult(url, url, Platform.NAVER_SERIES, metadata),
                    urlSource = ValueSource.SHARED_TEXT,
                ),
                RegistrationItem(3),
            ),
            nextId = 4,
        )
}
