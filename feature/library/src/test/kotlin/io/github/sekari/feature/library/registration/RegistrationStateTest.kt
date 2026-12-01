package io.github.sekari.feature.library.registration

import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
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
    fun pendingInputPreservesAnUpdatedTitleAndIgnoresRemovedPlatformFields() {
        val displayed = linkedState()
        val draft = displayed.textValues()
        val input = RegistrationFormInput(
            draft = draft,
            values = draft + mapOf(
                RegistrationTextKey.Title to "이전 화면의 제목",
                RegistrationTextKey.Author to "방금 입력한 작가",
                RegistrationTextKey.Link(displayed.items.single().id) to naverUrl,
            ),
        )
        val current = displayed.copy(title = "조회한 제목", titleEdited = false, items = emptyList())
        val edited = input.editsFor(current).fold(current, ::reduceRegistration)
        assertEquals(current.copy(author = "방금 입력한 작가"), edited)
        assertTrue(input.editsFor(edited).isEmpty())
    }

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
        assertTrue(reduceRegistration(mismatch, RegistrationAction.MetadataStarted(1, 10)).inputLocked)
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
        assertEquals(
            RegistrationMetadataState.Loading(10, 1, naverUrl, Platform.RIDI),
            reduceRegistration(state, RegistrationAction.MetadataStarted(1, 10)).metadata,
        )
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
        val untyped = reduceRegistration(blank, RegistrationAction.TitleChanged("수동 작품"))
        assertFalse(untyped.validation.isValid)
        assertEquals("작품 종류를 선택해 주세요.", untyped.validation.kindError)
        val titled = reduceRegistration(untyped, RegistrationAction.KindChanged(RegistrationKind.COMIC))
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
    fun duplicateOriginalLinksAreFlaggedOnBothItemsWithinTheSameEdition() {
        val first = RegistrationItem(1, Platform.RIDI, "$ridiUrl?from=share")
        val second = first.copy(id = 2, rawLink = "공유 제목\n${first.rawLink}")
        val state = RegistrationUiState(title = "작품", kind = RegistrationKind.COMIC, items = listOf(first, second))

        val errors = state.validation.items
        assertNotNull(errors.getValue(first.id).groupError)
        assertEquals(errors.getValue(first.id).groupError, errors.getValue(second.id).groupError)
        assertFalse(state.validation.isValid)
        assertTrue(state.copy(items = listOf(first, second.copy(rawLink = "$ridiUrl?from=other"))).validation.isValid)
        val volume = first.copy(unit = RegistrationUnit.VOLUME, ranges = listOf(RegistrationRange(3, "1", "3")))
        val other = second.copy(unit = RegistrationUnit.VOLUME, ranges = listOf(RegistrationRange(4, "7", "9")))
        assertFalse(state.copy(items = listOf(volume, other)).validation.isValid)
        assertTrue(state.copy(items = listOf(volume, other.copy(unit = RegistrationUnit.EPISODE))).validation.isValid)
        assertTrue(state.copy(items = listOf(volume.copy(rawLink = ""), other.copy(rawLink = ""))).validation.isValid)

        val conflicting = second.copy(platform = Platform.KAKAO_PAGE)
        val conflict = state
            .copy(items = listOf(first, conflicting))
            .validation.items
            .getValue(conflicting.id)
        assertNotNull(conflict.linkError)
        assertNotNull(conflict.groupError)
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
        val overlap = RegistrationUiState(title = "작품", kind = RegistrationKind.COMIC, items = listOf(first, second), nextId = 5)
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
    fun platformSummaryCountsOverlappingAndSeparateRangesByPlatformAndUnit() {
        val volumes = rangeState("3", "5").items.single()
        val items =
            listOf(
                RegistrationItem(3, Platform.NAVER_SERIES, naverUrl),
                RegistrationItem(4, Platform.RIDI, unit = RegistrationUnit.EPISODE, ranges = listOf(RegistrationRange(5, "1", "2"))),
                volumes,
                volumes.copy(id = 6, ranges = listOf(RegistrationRange(7, " 1 ", "3"), RegistrationRange(8, "7", "7"))),
            )

        assertEquals(listOf("네이버 시리즈", "리디 6권, 2화"), registrationPlatformSummaries(items))
    }

    @Test
    fun platformSummaryOmitsUnknownPlatformsAndUncountableRanges() {
        val unknown = rangeState("1", "3").items.single().copy(platform = Platform.UNKNOWN)
        val ridi =
            RegistrationItem(
                3,
                Platform.RIDI,
                unit = RegistrationUnit.VOLUME,
                ranges = listOf(RegistrationRange(4, "1", ""), RegistrationRange(5, "4", "3"), RegistrationRange(6, "+1", "3")),
            )
        val incomplete = listOf(RegistrationItem(7), unknown)

        assertEquals(emptyList<String>(), registrationPlatformSummaries(incomplete))
        assertEquals(listOf("리디"), registrationPlatformSummaries(incomplete + ridi))
    }

    @Test
    fun platformSummaryCountsTheLargestInclusiveRangeWithoutOverflow() {
        val last = Long.MAX_VALUE.toString()
        val volumes = rangeState("1", last).items.single()
        val duplicate = volumes.copy(id = 3, ranges = listOf(RegistrationRange(4, last, last)))

        assertEquals(listOf("리디 ${Long.MAX_VALUE}권"), registrationPlatformSummaries(listOf(volumes, duplicate)))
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
                RegistrationAction.LinkChanged(1, "https://ridibooks.com/books/42"),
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
        val otherUrl = loading.copy(items = loading.items.map { it.copy(rawLink = "https://ridibooks.com/books/42") })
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
    fun metadataRequestsAcceptSupportedLinksWithoutOtherRegistrationFields() {
        val item = RegistrationItem(1, rawLink = kakaoUrl)
        for (link in listOf(
            item,
            item.copy(platform = Platform.KAKAO_PAGE),
            item.copy(platform = Platform.RIDI),
            item.copy(rawLink = "https://page.kakao.com/content/52742170"),
            item.copy(rawLink = ridiUrl),
            item.copy(rawLink = naverUrl),
            item.copy(rawLink = "https://series.naver.com/comic/detail.series?productNo=123"),
        )) {
            assertTrue(link.toString(), parseRegistrationLink(link.rawLink).canLookupMetadata)
        }
        for (invalid in listOf(
            item.copy(rawLink = ""),
            item.copy(rawLink = "https://"),
            item.copy(rawLink = "$kakaoUrl $ridiUrl"),
            item.copy(rawLink = "https://page.kakao.com.evil.example/content/52742170"),
        )) {
            assertFalse(invalid.toString(), parseRegistrationLink(invalid.rawLink).canLookupMetadata)
        }
        val state = RegistrationUiState(items = listOf(item))
        assertEquals(state, reduceRegistration(state, RegistrationAction.FetchMetadata(item.id)))
        assertTrue(reduceRegistration(state, RegistrationAction.MetadataStarted(item.id, 10)).inputLocked)
    }

    @Test
    fun staticResultsSetTheVerifiedPlatformForEveryInitialSelection() {
        val metadata = WorkMetadata(title = MetadataCandidate("마남 이치", ValueSource.HTML))
        for ((resolvedPlatform, detailUrl) in listOf(
            Platform.RIDI to "https://ridibooks.com/books/1019109406",
            Platform.NAVER_SERIES to "https://series.naver.com/comic/detail.series?productNo=13278059",
        )) {
            for (originalUrl in listOf(naverUrl, detailUrl)) {
                val result = WorkMetadataResult(originalUrl, detailUrl, resolvedPlatform, metadata)
                for (selection in Platform.entries) {
                    val item = RegistrationItem(1, platform = selection, rawLink = originalUrl)
                    val initial = RegistrationUiState(items = listOf(item))
                    val loading = reduceRegistration(initial, RegistrationAction.MetadataStarted(1, 10))
                    val succeeded = reduceRegistration(loading, RegistrationAction.MetadataSucceeded(10, result))

                    assertEquals(RegistrationMetadataState.Succeeded(1), succeeded.metadata)
                    assertEquals("마남 이치", succeeded.title)
                    assertEquals(item.copy(platform = resolvedPlatform, metadataResult = result), succeeded.items.single())
                    val restored = requireNotNull(registrationStateFromSavedValues(succeeded.toSavedValues()))
                    val expected = if (originalUrl == naverUrl) mapOf(naverUrl to resolvedPlatform) else emptyMap()
                    assertEquals(expected, restored.resolvedShortLinkPlatforms)
                }
            }
        }
    }

    @Test
    fun verifiedShortLinkCorrectsTheSelectedPlatformPreservingItsHoldingsAndOriginalUrl() {
        val state = reduceRegistration(rangeState("4", "6"), RegistrationAction.LinkChanged(1, naverUrl))
        val loading = reduceRegistration(state, RegistrationAction.MetadataStarted(1, 10))
        val seriesResult = WorkMetadataResult(
            originalUrl = naverUrl,
            finalUrl = "https://series.naver.com/comic/detail.series?productNo=13278059",
            resolvedPlatform = Platform.NAVER_SERIES,
            metadata = WorkMetadata(authorDisplay = MetadataCandidate("HTML 작가", ValueSource.HTML)),
        )
        val success = RegistrationAction.MetadataSucceeded(10, seriesResult)
        for (invalid in listOf(
            success.copy(requestId = 9),
            success.copy(result = seriesResult.copy(originalUrl = ridiUrl)),
            success.copy(result = seriesResult.copy(resolvedPlatform = Platform.UNKNOWN)),
        )) {
            assertEquals(loading, reduceRegistration(loading, invalid))
        }
        val cancelled = reduceRegistration(loading, RegistrationAction.CancelMetadata)
        assertEquals(cancelled, reduceRegistration(cancelled, success))

        val succeeded = reduceRegistration(loading, success)
        assertEquals(RegistrationMetadataState.Succeeded(1), succeeded.metadata)
        val item = state.items.single()
        assertEquals(item.copy(platform = Platform.NAVER_SERIES, metadataResult = seriesResult), succeeded.items.single())
        assertEquals(state.title, succeeded.title)
        assertEquals("HTML 작가", succeeded.author)
        val restored = requireNotNull(registrationStateFromSavedValues(succeeded.toSavedValues()))
        assertEquals(mapOf(naverUrl to Platform.NAVER_SERIES), restored.resolvedShortLinkPlatforms)
        val saved = restored.toNewWorkRequest().items.single()
        assertEquals(Platform.NAVER_SERIES, saved.platform)
        assertEquals(naverUrl, saved.rawInput)
        assertEquals(listOf(4L..6L), saved.ranges)
    }

    @Test
    fun aPlatformCorrectionFitsAndRestoresAtTheDraftSizeLimit() {
        val padding = "x".repeat(13_000)
        val draft = RegistrationUiState(
            title = "직접 입력한 제목",
            kind = RegistrationKind.COMIC,
            items = listOf(RegistrationItem(1, Platform.RIDI, naverUrl)) + (2L..5L).map { id ->
                RegistrationItem(id, Platform.RIDI, "https://ridibooks.com/books/$id?padding=$padding")
            },
            nextId = 6,
        )
        var minimum = 0
        var maximum = MAX_SHARE_LENGTH
        while (minimum < maximum) {
            val length = (minimum + maximum + 1) / 2
            val fits = registrationDraftFitsSavedState(draft.copy(author = "가".repeat(length)).toSavedValues())
            if (fits) minimum = length else maximum = length - 1
        }
        assertTrue(minimum in 1 until MAX_SHARE_LENGTH)
        val boundary = draft.copy(author = "가".repeat(minimum))
        assertFalse(registrationDraftFitsSavedState(boundary.copy(author = boundary.author + "가").toSavedValues()))
        val loading = reduceRegistration(boundary, RegistrationAction.MetadataStarted(1, 10))
        assertTrue(registrationDraftFitsSavedState(loading.toSavedValues()))
        val result =
            WorkMetadataResult(naverUrl, "https://series.naver.com/comic/detail.series?productNo=17", Platform.NAVER_SERIES, WorkMetadata())
        val succeeded = reduceRegistration(loading, RegistrationAction.MetadataSucceeded(10, result))
        val restored = requireNotNull(registrationStateFromSavedValues(succeeded.toSavedValues()))

        assertEquals(boundary.author, restored.author)
        assertEquals(Platform.NAVER_SERIES, restored.items.first().platform)
        assertTrue(restored.validation.isValid)
    }

    @Test
    fun metadataSuccessFillsUneditedEmptyFieldsAndInfersPlatformWithoutChangingOwnership() {
        val initial =
            RegistrationUiState(
                kind = RegistrationKind.COMIC,
                items =
                    listOf(
                        RegistrationItem(
                            1,
                            rawLink = "$kakaoUrl [카카오페이지] 공유 제목 | 공유 작가",
                            unit = RegistrationUnit.EPISODE,
                            ranges = listOf(RegistrationRange(2, "4", "6")),
                        ),
                        RegistrationItem(3, Platform.RIDI, ridiUrl),
                    ),
                nextId = 4,
            )
        val loading = reduceRegistration(initial, RegistrationAction.MetadataStarted(1, 10))
        val result = kakaoResult()
        val succeeded = reduceRegistration(loading, RegistrationAction.MetadataSucceeded(10, result))

        assertEquals(result.metadata.title!!.value, succeeded.title)
        assertEquals(result.metadata.authorDisplay!!.value, succeeded.author)
        assertFalse(succeeded.titleEdited)
        assertFalse(succeeded.inputLocked)
        assertEquals(RegistrationMetadataState.Succeeded(1), succeeded.metadata)
        assertEquals(initial.kind, succeeded.kind)
        assertEquals(initial.nextId, succeeded.nextId)
        assertEquals(initial.items.first().copy(platform = Platform.KAKAO_PAGE, metadataResult = result), succeeded.items.first())
        assertEquals(initial.items.last(), succeeded.items.last())
    }

    @Test
    fun metadataSuccessOverwritesExistingAndExplicitlyClearedFields() {
        for (initial in listOf(
            kakaoState().copy(title = "기존 제목", author = "기존 작가"),
            kakaoState().copy(title = "직접 제목", author = "직접 작가", titleEdited = true),
            kakaoState().copy(titleEdited = true),
        )) {
            val loading = reduceRegistration(initial, RegistrationAction.MetadataStarted(1, 10))
            val succeeded = reduceRegistration(loading, RegistrationAction.MetadataSucceeded(10, kakaoResult()))
            assertEquals(kakaoResult().metadata.title!!.value, succeeded.title)
            assertEquals(kakaoResult().metadata.authorDisplay!!.value, succeeded.author)
            assertFalse(succeeded.titleEdited)
            assertNotNull(succeeded.items.single().metadataResult)
            assertFalse(succeeded.inputLocked)
        }
    }

    @Test
    fun missingAndOversizedCandidatesDoNotEnterTheForm() {
        val initial = kakaoState().copy(title = "기존 제목", author = "기존 작가", titleEdited = true)
        val loading = reduceRegistration(initial, RegistrationAction.MetadataStarted(1, 10))
        for (metadata in listOf(
            WorkMetadata(),
            WorkMetadata(
                title = MetadataCandidate("제".repeat(501), ValueSource.HTML),
                authorDisplay = MetadataCandidate("작".repeat(MAX_SHARE_LENGTH + 1), ValueSource.HTML),
            ),
        )) {
            val succeeded =
                reduceRegistration(loading, RegistrationAction.MetadataSucceeded(10, kakaoResult().copy(metadata = metadata)))
            assertEquals(initial.title, succeeded.title)
            assertEquals(initial.author, succeeded.author)
            assertTrue(succeeded.titleEdited)
            assertFalse(succeeded.inputLocked)
        }
        val limits =
            kakaoResult().copy(
                metadata =
                    WorkMetadata(
                        title = MetadataCandidate("제".repeat(500), ValueSource.HTML),
                        authorDisplay = MetadataCandidate("작".repeat(MAX_SHARE_LENGTH), ValueSource.HTML),
                    ),
            )
        val succeeded = reduceRegistration(loading, RegistrationAction.MetadataSucceeded(10, limits))
        assertEquals(500, succeeded.title.length)
        assertEquals(MAX_SHARE_LENGTH, succeeded.author.length)
    }

    @Test
    fun metadataSuccessIgnoresStaleCancelledAndMismatchedResults() {
        val loading = reduceRegistration(kakaoState(), RegistrationAction.MetadataStarted(1, 10))
        val success = RegistrationAction.MetadataSucceeded(10, kakaoResult())
        for (stale in listOf(
            reduceRegistration(loading, RegistrationAction.CancelMetadata),
            reduceRegistration(loading, RegistrationAction.ConfirmClose),
            loading.copy(items = emptyList()),
            loading.copy(items = loading.items.map { it.copy(rawLink = "https://page.kakao.com/content/12345") }),
            loading.copy(items = loading.items.map { it.copy(platform = Platform.RIDI) }),
            loading.copy(metadata = RegistrationMetadataState.Loading(11, 1, kakaoUrl, Platform.UNKNOWN)),
        )) {
            assertEquals(stale, reduceRegistration(stale, success))
        }
        for (mismatched in listOf(
            success.copy(requestId = 9),
            success.copy(result = kakaoResult().copy(originalUrl = "https://page.kakao.com/content/12345")),
            success.copy(result = kakaoResult().copy(resolvedPlatform = Platform.RIDI)),
        )) {
            assertEquals(loading, reduceRegistration(loading, mismatched))
        }
        val ridiLoading = reduceRegistration(linkedState(), RegistrationAction.MetadataStarted(1, 10))
        assertEquals(
            ridiLoading,
            reduceRegistration(ridiLoading, success.copy(result = kakaoResult().copy(originalUrl = ridiUrl))),
        )
    }

    @Test
    fun changingAPlatformOrLinkClearsOnlyThatItemsMetadataCandidate() {
        val result = kakaoResult()
        val initial =
            kakaoState().copy(
                title = "수정한 제목",
                author = "수정한 작가",
                items =
                    listOf(
                        kakaoState().items.single().copy(metadataResult = result),
                        RegistrationItem(3, Platform.KAKAO_PAGE, kakaoUrl, metadataResult = result),
                    ),
                metadata = RegistrationMetadataState.Succeeded(1),
                nextId = 4,
            )
        for (action in listOf(
            RegistrationAction.LinkChanged(1, "https://page.kakao.com/content/12345"),
            RegistrationAction.PlatformChanged(1, Platform.RIDI),
        )) {
            val changed = reduceRegistration(initial, action)
            assertNull(changed.items.first().metadataResult)
            assertEquals(initial.items.last(), changed.items.last())
            assertEquals(initial.title, changed.title)
            assertEquals(initial.author, changed.author)
            assertEquals(initial.items.first().ranges, changed.items.first().ranges)
            assertEquals(RegistrationMetadataState.NotRequested, changed.metadata)
        }
    }

    @Test
    fun editingTextAroundASharedUrlKeepsItsSourceButClearingAndRetypingItDoesNot() {
        val shared = RegistrationUiState(items = listOf(RegistrationItem(1, rawLink = ridiUrl, urlSource = ValueSource.SHARED_TEXT)))
        val withCaption = reduceRegistration(shared, RegistrationAction.LinkChanged(1, "제목 정정\n$ridiUrl"))
        assertEquals(ValueSource.SHARED_TEXT, withCaption.items.single().urlSource)

        val cleared = reduceRegistration(withCaption, RegistrationAction.LinkChanged(1, ""))
        val retyped = reduceRegistration(cleared, RegistrationAction.LinkChanged(1, ridiUrl))
        assertEquals(ValueSource.USER, retyped.items.single().urlSource)
    }

    @Test
    fun restoringSuccessfulDraftKeepsFieldsButDropsTransientMetadataAndStatuses() {
        val loading = reduceRegistration(kakaoState(), RegistrationAction.MetadataStarted(1, 10))
        val succeeded = reduceRegistration(loading, RegistrationAction.MetadataSucceeded(10, kakaoResult()))
        val saved = succeeded.toSavedValues()
        val restored = registrationStateFromSavedValues(saved)!!

        assertEquals(succeeded.title, restored.title)
        assertEquals(succeeded.author, restored.author)
        assertEquals(succeeded.items.single().copy(metadataResult = null), restored.items.single())
        assertEquals(RegistrationMetadataState.NotRequested, restored.metadata)
        assertFalse(restored.inputLocked)
        val retrying = reduceRegistration(succeeded, RegistrationAction.MetadataStarted(1, 11))
        val restoredRetry = registrationStateFromSavedValues(retrying.toSavedValues())!!
        assertNull(restoredRetry.items.single().metadataResult)
        assertEquals(RegistrationMetadataState.Cancelled, restoredRetry.metadata)
        assertEquals(restoredRetry, reduceRegistration(restoredRetry, RegistrationAction.MetadataSucceeded(11, kakaoResult())))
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
        val malformedEditedFlag = values.toMutableList().apply { this[4] = "2" }
        assertNull(registrationStateFromSavedValues(malformedEditedFlag))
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
            registrationStateFromSavedValues(values.toMutableList().apply { this[7] = Int.MAX_VALUE.toString() }),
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

    private fun kakaoState() =
        RegistrationUiState(items = listOf(RegistrationItem(1, rawLink = kakaoUrl, ranges = listOf(RegistrationRange(2)))))

    private fun kakaoResult() =
        WorkMetadataResult(
            originalUrl = kakaoUrl,
            finalUrl = "https://page.kakao.com/content/52742170",
            resolvedPlatform = Platform.KAKAO_PAGE,
            metadata =
                WorkMetadata(
                    title = MetadataCandidate("늑대와 향신료", ValueSource.HTML),
                    authorDisplay = MetadataCandidate("ISUNA HASEKURA,KEITO KOUME", ValueSource.HTML),
                    coverImageUrl = MetadataCandidate("https://example.com/cover.jpg", ValueSource.HTML),
                ),
        )

    private fun linkedState() =
        RegistrationUiState(
            title = "수동 작품",
            kind = RegistrationKind.COMIC,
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
        kind = RegistrationKind.COMIC,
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
