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
}
