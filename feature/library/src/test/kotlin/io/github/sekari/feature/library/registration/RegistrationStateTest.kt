package io.github.sekari.feature.library.registration

import io.github.sekari.data.model.Platform
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationStateTest {
    private val ridiUrl = "https://link.ridi.com/m2btumd"
    private val naverUrl = "https://naver.me/5FERtD2Z"
    private val kakaoUrl = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"

    @Test
    fun shareInputsKeepExactUrlsWithoutGuessingShortLinkPlatformsOrTitles() {
        assertEquals(RegistrationLinkInfo(), parseRegistrationLink(" \n "))
        assertNotNull(parseRegistrationLink(" ".repeat(MAX_SHARE_LENGTH + 1)).error)
        val cases =
            listOf(
                "마남 이치\n출처 : 시리즈\n$naverUrl" to naverUrl,
                ridiUrl to ridiUrl,
                "$ridiUrl\n$ridiUrl" to ridiUrl,
                "$kakaoUrl [카카오페이지] 늑대와 향신료 | ISUNA HASEKURA,KEITO KOUME" to kakaoUrl,
            )
        for ((input, url) in cases) {
            val parsed = parseRegistrationLink(input)
            assertEquals(url, parsed.url)
            assertNull(parsed.error)
            assertTrue(parsed.supported)
            val state =
                reduceRegistration(RegistrationUiState(), RegistrationAction.LinkChanged(1, input))
            assertEquals(input, state.items.single().rawLink)
            assertEquals("", state.title)
        }
        assertEquals(Platform.UNKNOWN, parseRegistrationLink(cases.first().first).detectedPlatform)
        assertEquals(Platform.RIDI, parseRegistrationLink(ridiUrl).detectedPlatform)
        assertEquals(Platform.KAKAO_PAGE, parseRegistrationLink(kakaoUrl).detectedPlatform)
        assertEquals(
            Platform.NAVER_SERIES,
            parseRegistrationLink("https://series.naver.com/comic/detail.series?productNo=123").detectedPlatform,
        )
    }

    @Test
    fun malformedAndMultipleUrlsAreRejectedAndUnlistedHostsRemainManualInputs() {
        for (input in listOf(
            "javascript:alert(1)",
            "https://",
            "https://ridi.com@evil.example/",
            "https://example.com/%GG",
            "$ridiUrl $naverUrl",
            "$ridiUrl\u0000bad",
        )) {
            assertNotNull(input, parseRegistrationLink(input).error)
        }
        val unlisted = parseRegistrationLink("https://ridibooks.com.evil.example/work?keep=1")
        assertNull(unlisted.error)
        assertFalse(unlisted.supported)
        assertEquals(Platform.UNKNOWN, unlisted.detectedPlatform)
        val manual = linkedState().copy(items = listOf(linkedState().items.single().copy(rawLink = unlisted.url!!)))
        assertTrue(manual.validation.isValid)
        assertEquals(manual, reduceRegistration(manual, RegistrationAction.MetadataStarted(1, 10)))
        val mismatch = linkedState().copy(items = listOf(linkedState().items.single().copy(rawLink = kakaoUrl)))
        assertNotNull(
            mismatch.validation.items
                .getValue(1)
                .linkError,
        )
    }

    @Test
    fun seriesSharedHintDoesNotBecomeAConfirmedPlatformOrMismatch() {
        val shared = "마남 이치\n출처 : 시리즈\n$naverUrl"
        val state = reduceRegistration(linkedState(), RegistrationAction.LinkChanged(1, shared))

        assertEquals(Platform.UNKNOWN, parseRegistrationLink(shared).detectedPlatform)
        assertEquals(naverUrl, parseRegistrationLink(shared).url)
        assertEquals(Platform.RIDI, state.items.single().platform)
        assertNull(
            state.validation.items
                .getValue(1)
                .linkError,
        )
        assertEquals(shared, state.items.single().rawLink)
    }

    @Test
    fun sharedCandidatesAndContentIdsDoNotOverwriteManualDraftValues() {
        var initial = reduceRegistration(rangeState("1", "3"), RegistrationAction.TitleChanged("직접 수정한 제목"))
        initial = reduceRegistration(initial, RegistrationAction.AuthorChanged(""))
        initial = reduceRegistration(initial, RegistrationAction.PlatformChanged(1, Platform.KAKAO_PAGE))
        val originalUrl = "$kakaoUrl&return=%2Fcontent%3Ftab%3D1#keep"
        val shared = "$originalUrl [카카오페이지] 늑대와 향신료 | ISUNA HASEKURA,KEITO KOUME"

        val changed = reduceRegistration(initial, RegistrationAction.LinkChanged(1, shared))

        assertEquals(originalUrl, parseRegistrationLink(shared).url)
        assertEquals(shared, changed.items.single().rawLink)
        assertEquals(initial.title, changed.title)
        assertEquals("", changed.author)
        assertTrue(changed.titleEdited)
        assertTrue(changed.authorEdited)
        assertEquals(initial.items.single().ranges, changed.items.single().ranges)
        assertEquals(RegistrationUnit.VOLUME, changed.items.single().unit)
        assertTrue(changed.validation.isValid)
    }

    @Test
    fun emptyRowsAreIgnoredButStartedRowsNeedUsefulContent() {
        val blank = RegistrationUiState()
        assertFalse(blank.hasInput)
        assertNotNull(blank.validation.titleError)
        assertTrue(blank.validation.items.isEmpty())
        val titled = reduceRegistration(blank, RegistrationAction.TitleChanged("수동 작품"))
        assertTrue(titled.validation.isValid)
        val extraBlank = reduceRegistration(titled, RegistrationAction.AddItem)
        assertTrue(extraBlank.validation.isValid)
        val whitespaceOnly =
            reduceRegistration(extraBlank, RegistrationAction.LinkChanged(3, " \n "))
        assertTrue(whitespaceOnly.validation.isValid)
        val started =
            reduceRegistration(extraBlank, RegistrationAction.PlatformChanged(3, Platform.RIDI))
        assertNotNull(
            started.validation.items
                .getValue(3)
                .groupError,
        )
        val removed = reduceRegistration(started, RegistrationAction.RemoveItem(3))
        assertTrue(removed.validation.isValid)
        assertEquals(titled.items, removed.items)
    }

    @Test
    fun linklessHoldingsAndLinkOnlyRegistrationAreBothSupported() {
        val holdings = rangeState("1", "3")
        assertTrue(holdings.validation.isValid)
        assertEquals("", holdings.items.single().rawLink)
        assertTrue(linkedState().validation.isValid)
        assertNull(linkedState().items.single().unit)
        val noPlatform = holdings.copy(items = holdings.items.map { it.copy(platform = Platform.UNKNOWN) })
        assertNotNull(
            noPlatform.validation.items
                .getValue(1)
                .platformError,
        )
        val noUnit = holdings.copy(items = holdings.items.map { it.copy(unit = null) })
        assertNotNull(
            noUnit.validation.items
                .getValue(1)
                .unitError,
        )
    }

    @Test
    fun rangesValidateIncompleteReversedAndNonIntegerValuesWithoutExpandingNumbers() {
        for ((start, end) in listOf(
            "1" to "",
            "" to "3",
            "4" to "3",
            "0" to "3",
            "-1" to "3",
            "1.5" to "3",
            "1e2" to "300",
            "9223372036854775808" to "9223372036854775808",
        )) {
            assertNotNull(
                "$start~$end",
                rangeState(start, end)
                    .validation.items
                    .getValue(1)
                    .ranges[2],
            )
        }
        assertTrue(rangeState("3", "3").validation.isValid)
        assertTrue(rangeState("1", Long.MAX_VALUE.toString()).validation.isValid)
        assertTrue(rangeState(" 1 ", " 3 ").validation.isValid)
        assertTrue(
            linkedState()
                .validation.items
                .getValue(1)
                .ranges
                .isEmpty(),
        )
    }

    @Test
    fun overlappingOwnershipIsRejectedOnlyWithinTheSamePlatformAndUnit() {
        val first = rangeState("1", "3").items.single()
        val second = first.copy(id = 3, ranges = listOf(RegistrationRange(4, "3", "6")))
        val overlap = RegistrationUiState(title = "작품", items = listOf(first, second), nextId = 5)
        assertNotNull(
            overlap.validation.items
                .getValue(1)
                .ranges[2],
        )
        assertNotNull(
            overlap.validation.items
                .getValue(3)
                .ranges[4],
        )
        assertTrue(overlap.copy(items = listOf(first, second.copy(platform = Platform.NAVER_SERIES))).validation.isValid)
        assertTrue(overlap.copy(items = listOf(first, second.copy(unit = RegistrationUnit.EPISODE))).validation.isValid)
        assertTrue(
            overlap
                .copy(
                    items =
                        listOf(
                            first,
                            second.copy(
                                ranges =
                                    listOf(
                                        RegistrationRange(
                                            4,
                                            "4",
                                            "6",
                                        ),
                                    ),
                            ),
                        ),
                ).validation.isValid,
        )
    }

    @Test
    fun removingRowsAndRangesNeverReusesTheirIdsOrChangesOtherEntries() {
        var state = reduceRegistration(rangeState("1", "3"), RegistrationAction.AddItem)
        val first = state.items.first()
        val removedId = state.items.last().id
        state = reduceRegistration(state, RegistrationAction.AddRange(1))
        val removedRangeId =
            state.items
                .first()
                .ranges
                .last()
                .id
        state = reduceRegistration(state, RegistrationAction.RemoveRange(1, removedRangeId))
        state = reduceRegistration(state, RegistrationAction.RemoveItem(removedId))
        state = reduceRegistration(state, RegistrationAction.AddItem)
        assertEquals(first, state.items.first())
        assertNotEquals(removedId, state.items.last().id)
        state = reduceRegistration(state, RegistrationAction.AddRange(1))
        assertNotEquals(
            removedRangeId,
            state.items
                .first()
                .ranges
                .last()
                .id,
        )
    }

    @Test
    fun metadataLoadingRejectsEveryDraftMutationButAllowsCloseAndCancel() {
        val state = reduceRegistration(linkedState(), RegistrationAction.MetadataStarted(1, 10))
        assertTrue(state.inputLocked)
        val edits =
            listOf(
                RegistrationAction.TitleChanged("변경"),
                RegistrationAction.AuthorChanged("변경"),
                RegistrationAction.KindChanged(RegistrationKind.COMIC),
                RegistrationAction.AddItem,
                RegistrationAction.RemoveItem(1),
                RegistrationAction.PlatformChanged(1, Platform.KAKAO_PAGE),
                RegistrationAction.LinkChanged(1, kakaoUrl),
                RegistrationAction.UnitChanged(1, RegistrationUnit.EPISODE),
                RegistrationAction.AddRange(1),
                RegistrationAction.RemoveRange(1, 2),
                RegistrationAction.RangeStartChanged(1, 2, "4"),
                RegistrationAction.RangeEndChanged(1, 2, "6"),
                RegistrationAction.MetadataStarted(1, 11),
            )
        for (edit in edits) assertEquals(edit.toString(), state, reduceRegistration(state, edit))
        val asked = reduceRegistration(state, RegistrationAction.RequestClose)
        assertTrue(asked.showDiscardConfirmation)
        assertEquals(state.items, asked.items)
        assertEquals(state.metadata, asked.metadata)
        assertFalse(reduceRegistration(asked, RegistrationAction.DismissClose).showDiscardConfirmation)
        val cancelled = reduceRegistration(state, RegistrationAction.CancelMetadata)
        assertFalse(cancelled.inputLocked)
        assertEquals(RegistrationMetadataState.Cancelled, cancelled.metadata)
        assertEquals(state.items, cancelled.items)
    }

    @Test
    fun cancellationLinkChangesAndNewRequestsIgnoreOlderFailures() {
        val loading = reduceRegistration(linkedState(), RegistrationAction.MetadataStarted(1, 10))
        val cancelled = reduceRegistration(loading, RegistrationAction.CancelMetadata)
        assertEquals(
            cancelled,
            reduceRegistration(cancelled, RegistrationAction.MetadataFailed(10, "늦은 실패")),
        )
        val changed =
            reduceRegistration(
                cancelled,
                RegistrationAction.LinkChanged(1, "https://ridibooks.com/books/new"),
            )
        val newer = reduceRegistration(changed, RegistrationAction.MetadataStarted(1, 11))
        assertEquals(
            newer,
            reduceRegistration(newer, RegistrationAction.MetadataFailed(10, "늦은 실패")),
        )
        val failed = reduceRegistration(newer, RegistrationAction.MetadataFailed(11, "연결하지 못했어요."))
        assertFalse(failed.inputLocked)
        assertEquals(RegistrationMetadataState.Failed(1, "연결하지 못했어요."), failed.metadata)
        assertEquals(newer.title, failed.title)
        assertEquals(newer.items, failed.items)
        val removed = reduceRegistration(cancelled, RegistrationAction.RemoveItem(1))
        assertEquals(
            removed,
            reduceRegistration(removed, RegistrationAction.MetadataFailed(10, "늦은 실패")),
        )
    }

    @Test
    fun lateFailuresAlsoCheckTheRequestUrlAndPlatform() {
        val loading = reduceRegistration(linkedState(), RegistrationAction.MetadataStarted(1, 10))
        val otherUrl = loading.copy(items = loading.items.map { it.copy(rawLink = "https://ridibooks.com/books/other") })
        assertEquals(
            otherUrl,
            reduceRegistration(otherUrl, RegistrationAction.MetadataFailed(10, "이전 링크 실패")),
        )
        val otherPlatform = loading.copy(items = loading.items.map { it.copy(platform = Platform.NAVER_SERIES) })
        assertEquals(
            otherPlatform,
            reduceRegistration(otherPlatform, RegistrationAction.MetadataFailed(10, "이전 플랫폼 실패")),
        )
    }

    @Test
    fun closingPromptsForEnteredContentAndConfirmationEndsFurtherEditing() {
        assertTrue(reduceRegistration(RegistrationUiState(), RegistrationAction.RequestClose).closeRequested)
        val state = reduceRegistration(rangeState("1", "3"), RegistrationAction.RequestClose)
        assertTrue(state.showDiscardConfirmation)
        assertFalse(state.closeRequested)
        val dismissed = reduceRegistration(state, RegistrationAction.DismissClose)
        assertFalse(dismissed.showDiscardConfirmation)
        assertEquals(state.items, dismissed.items)
        val confirmed = reduceRegistration(state, RegistrationAction.ConfirmClose)
        assertTrue(confirmed.closeRequested)
        assertFalse(confirmed.showDiscardConfirmation)
        assertEquals(
            confirmed,
            reduceRegistration(confirmed, RegistrationAction.TitleChanged("닫힌 화면")),
        )
    }

    @Test
    fun draftRoundTripPreservesRawInputsStableIdsAndExplicitlyClearedFields() {
        var state = reduceRegistration(rangeState("1", "3"), RegistrationAction.TitleChanged(""))
        state = reduceRegistration(state, RegistrationAction.AuthorChanged(""))
        state =
            reduceRegistration(
                state,
                RegistrationAction.LinkChanged(1, "$kakaoUrl\n[카카오페이지] 제목 | 작가"),
            )
        state = reduceRegistration(state, RegistrationAction.AddItem)
        state = reduceRegistration(state, RegistrationAction.AddRange(1))
        val restored = registrationStateFromSavedValues(state.toSavedValues())
        assertEquals(state, restored)
        assertTrue(restored!!.titleEdited)
        assertTrue(restored.authorEdited)
        assertEquals("", restored.title)
        assertEquals(state.items.first().rawLink, restored.items.first().rawLink)
    }

    @Test
    fun draftRestoreDoesNotResumeMetadataOrDiscardConfirmation() {
        val loading = reduceRegistration(linkedState(), RegistrationAction.MetadataStarted(1, 10)).copy(showDiscardConfirmation = true)
        val restored = registrationStateFromSavedValues(loading.toSavedValues())!!
        assertEquals(loading.items, restored.items)
        assertEquals(loading.title, restored.title)
        assertEquals(RegistrationMetadataState.Cancelled, restored.metadata)
        assertFalse(restored.inputLocked)
        assertFalse(restored.showDiscardConfirmation)
        assertFalse(restored.closeRequested)
        assertEquals(
            restored,
            reduceRegistration(restored, RegistrationAction.MetadataFailed(10, "이전 인스턴스")),
        )
    }

    @Test
    fun malformedDraftsAreRejectedInsteadOfPartiallyRestoringFields() {
        val values = linkedState().toSavedValues()
        assertNull(registrationStateFromSavedValues(emptyList()))
        assertNull(registrationStateFromSavedValues(values.dropLast(1)))
        assertNull(registrationStateFromSavedValues(values + "trailing"))
        assertNull(
            registrationStateFromSavedValues(values.toMutableList().apply { this[0] = "unknown-version" }),
        )
        assertNull(
            registrationStateFromSavedValues(values.toMutableList().apply { this[3] = "not-a-kind" }),
        )
        assertNull(
            registrationStateFromSavedValues(values.toMutableList().apply { this[8] = Int.MAX_VALUE.toString() }),
        )
        val duplicateIds =
            linkedState().copy(
                items =
                    listOf(
                        linkedState().items.single().copy(
                            ranges =
                                listOf(
                                    RegistrationRange(1),
                                ),
                        ),
                    ),
            )
        assertNull(registrationStateFromSavedValues(duplicateIds.toSavedValues()))
    }

    @Test
    fun savedStateBudgetAccountsForBothLongTextAndManyEmptyFields() {
        val current = linkedState()
        val values = current.toSavedValues()
        assertTrue(registrationDraftFitsSavedState(values))
        val longText =
            reduceRegistration(
                current,
                RegistrationAction.AuthorChanged("가".repeat(70_000)),
            ).toSavedValues()
        assertFalse(registrationDraftFitsSavedState(longText))
        assertNull(registrationStateFromSavedValues(longText))
        assertFalse(registrationDraftFitsSavedState(List(10_000) { "" }))
        assertEquals(current, registrationStateFromSavedValues(values))
        val normalShareDraft =
            current.copy(
                author = "가".repeat(16_000),
                items = current.items.map { it.copy(rawLink = "나".repeat(16_000)) },
            )
        assertTrue(registrationDraftFitsSavedState(normalShareDraft.toSavedValues()))
    }

    private fun linkedState() =
        RegistrationUiState(
            title = "수동 작품",
            items =
                listOf(
                    RegistrationItem(
                        1,
                        Platform.RIDI,
                        ridiUrl,
                        ranges = listOf(RegistrationRange(2)),
                    ),
                ),
        )

    private fun rangeState(
        start: String,
        end: String,
    ) = RegistrationUiState(
        title = "수동 작품",
        items =
            listOf(
                RegistrationItem(
                    1,
                    Platform.RIDI,
                    unit = RegistrationUnit.VOLUME,
                    ranges = listOf(RegistrationRange(2, start, end)),
                ),
            ),
    )
}
