package io.github.sekari.domain.usecase

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ShareInputError
import io.github.sekari.data.model.ValueSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseShareUseCaseTest {
    private val parse = ParseShareUseCase()

    @Test
    fun multipleUrlsAreRejectedWithoutChoosingTheFirst() {
        val input = "https://link.ridi.com/m2btumd https://naver.me/5FERtD2Z"

        val result = parse(input)

        assertEquals(input, result.rawText)
        assertEquals(ShareInputError.MULTIPLE_URLS, result.error)
        assertNull(result.originalUrl)
        assertFalse(result.canFetchMetadata)
    }

    @Test
    fun seriesShareKeepsTheTextHintSeparateFromTheUnresolvedUrl() {
        val url = "https://naver.me/5FERtD2Z"
        val input = "마남 이치\n출처 : 시리즈\n$url"

        val result = parse(input)

        assertEquals(input, result.rawText)
        assertEquals(url, result.originalUrl)
        assertEquals(Platform.UNKNOWN, result.urlPlatform)
        assertEquals(Platform.NAVER_SERIES, result.sharedPlatformHint)
        assertEquals("마남 이치", result.candidates.title?.value)
        assertEquals(ValueSource.SHARED_TEXT, result.candidates.title?.source)
        assertNull(result.candidates.contentId)
        assertNull(result.error)
        assertTrue(result.canFetchMetadata)
    }

    @Test
    fun kakaoShareKeepsOriginalUrlAndEachCandidatesSource() {
        val url = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"
        val input = "$url [카카오페이지] 늑대와 향신료 | ISUNA HASEKURA,KEITO KOUME"

        val result = parse(input)

        assertEquals(input, result.rawText)
        assertEquals(url, result.originalUrl)
        assertEquals(Platform.KAKAO_PAGE, result.urlPlatform)
        assertEquals("늑대와 향신료", result.candidates.title?.value)
        assertEquals(ValueSource.SHARED_TEXT, result.candidates.title?.source)
        assertEquals("ISUNA HASEKURA,KEITO KOUME", result.candidates.authorDisplay?.value)
        assertEquals(ValueSource.SHARED_TEXT, result.candidates.authorDisplay?.source)
        assertNull(result.candidates.contentId)
        assertNull(result.candidates.coverImageUrl)
        assertNull(result.error)
    }
}
