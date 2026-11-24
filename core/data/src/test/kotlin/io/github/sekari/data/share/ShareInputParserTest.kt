package io.github.sekari.data.share

import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ShareInputError
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 사용자 제공 공유 문자열과 합성 변형만 사용하며 실제 서비스나 HTML에 접속하지 않습니다.
class ShareInputParserTest {
    private val ridiUrl = "https://link.ridi.com/m2btumd"
    private val naverUrl = "https://naver.me/5FERtD2Z"
    private val kakaoUrl = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"

    @Test
    fun naverSampleKeepsTheTextHintSeparateFromItsGenericShortHost() {
        val rawText = "마남 이치\n출처 : 시리즈\n$naverUrl"
        val parsed = parseShareInput(rawText)

        assertEquals(rawText, parsed.rawText)
        assertEquals(naverUrl, parsed.originalUrl)
        assertEquals(Platform.UNKNOWN, parsed.urlPlatform)
        assertEquals(Platform.NAVER_SERIES, parsed.sharedPlatformHint)
        assertEquals(MetadataCandidate("마남 이치", ValueSource.SHARED_TEXT), parsed.candidates.title)
        assertNull(parsed.candidates.authorDisplay)
        assertNull(parsed.candidates.contentId)
        assertNull(parsed.error)
        assertTrue(parsed.canFetchMetadata)
    }

    @Test
    fun kakaoSampleKeepsTitleAndAuthorDisplayWithoutInferringContentId() {
        val rawText = "$kakaoUrl [카카오페이지] 늑대와 향신료 | ISUNA HASEKURA,KEITO KOUME"
        val parsed = parseShareInput(rawText)

        assertEquals(rawText, parsed.rawText)
        assertEquals(kakaoUrl, parsed.originalUrl)
        assertEquals(Platform.KAKAO_PAGE, parsed.urlPlatform)
        assertEquals(Platform.KAKAO_PAGE, parsed.sharedPlatformHint)
        assertEquals(MetadataCandidate("늑대와 향신료", ValueSource.SHARED_TEXT), parsed.candidates.title)
        assertEquals(MetadataCandidate("ISUNA HASEKURA,KEITO KOUME", ValueSource.SHARED_TEXT), parsed.candidates.authorDisplay)
        assertNull(parsed.candidates.contentId)
        assertNull(parsed.candidates.coverImageUrl)
        assertNull(parsed.error)
        assertTrue(parsed.canFetchMetadata)
    }

    @Test
    fun kakaoTitleAndAuthorCanBeMissingIndependentlyAndExtraAuthorSeparatorsArePreserved() {
        val cases = listOf(
            Triple("[카카오페이지]  |  작가 A,작가 B  ", null, "작가 A,작가 B"),
            Triple("[카카오페이지]  제목만  ", "제목만", null),
            Triple("[카카오페이지] 제목 | 작가 A | 별도 표기", "제목", "작가 A | 별도 표기"),
        )
        for ((details, title, author) in cases) {
            val parsed = parseShareInput("$kakaoUrl $details")
            assertEquals(title?.let { MetadataCandidate(it, ValueSource.SHARED_TEXT) }, parsed.candidates.title)
            assertEquals(author?.let { MetadataCandidate(it, ValueSource.SHARED_TEXT) }, parsed.candidates.authorDisplay)
            assertNull(parsed.error)
        }
    }

    @Test
    fun conflictingSharedPlatformHintsRemainUnknownWithoutChangingTheUrlPlatform() {
        for ((url, platform) in listOf(naverUrl to Platform.UNKNOWN, kakaoUrl to Platform.KAKAO_PAGE)) {
            val parsed = parseShareInput("출처 : 시리즈\n$url [카카오페이지] 제목 | 작가")
            assertEquals(url, parsed.originalUrl)
            assertEquals(platform, parsed.urlPlatform)
            assertEquals(Platform.UNKNOWN, parsed.sharedPlatformHint)
            assertNull(parsed.error)
            assertTrue(parsed.canFetchMetadata)
        }
    }

    @Test
    fun urlOnlyInputsAreValidWithoutTitleOrAuthor() {
        val cases = listOf(ridiUrl to Platform.RIDI, naverUrl to Platform.UNKNOWN, kakaoUrl to Platform.KAKAO_PAGE)
        for ((url, platform) in cases) {
            val parsed = parseShareInput(url)
            assertEquals(url, parsed.rawText)
            assertEquals(url, parsed.originalUrl)
            assertEquals(platform, parsed.urlPlatform)
            assertEquals(Platform.UNKNOWN, parsed.sharedPlatformHint)
            assertNull(parsed.candidates.title)
            assertNull(parsed.candidates.authorDisplay)
            assertNull(parsed.candidates.contentId)
            assertNull(parsed.error)
            assertTrue(parsed.canFetchMetadata)
        }
        val emptyDetails = parseShareInput("$kakaoUrl [카카오페이지]  |  ")
        assertNull(emptyDetails.candidates.title)
        assertNull(emptyDetails.candidates.authorDisplay)
        assertNull(emptyDetails.error)
    }

    @Test
    fun originalUrlKeepsCaseQueryEncodingFragmentAndRawShareWhitespace() {
        val url = "HTTPs://LiNk.RiDi.CoM/m2bTuMd?utm_source=Share&token=A%2fb+Z&empty=#Part"
        val rawText = "\t$url\n"
        val parsed = parseShareInput(rawText)

        assertEquals(rawText, parsed.rawText)
        assertEquals(url, parsed.originalUrl)
        assertEquals(Platform.RIDI, parsed.urlPlatform)
        assertNull(parsed.error)
        assertTrue(parsed.canFetchMetadata)
    }

    @Test
    fun platformHomeLinksKeepTheirOriginalUrlForManualRegistration() {
        val cases = mapOf(
            "https://ridibooks.com" to Platform.RIDI,
            "https://ridibooks.com/" to Platform.RIDI,
            "https://ridibooks.com/?utm_source=share#top" to Platform.RIDI,
            "https://www.ridibooks.com/" to Platform.RIDI,
            "https://series.naver.com/" to Platform.NAVER_SERIES,
            "https://m.series.naver.com/" to Platform.NAVER_SERIES,
            "https://page.kakao.com/" to Platform.KAKAO_PAGE,
        )
        for ((url, platform) in cases) {
            val parsed = parseShareInput(url)
            assertEquals(platform, parsed.urlPlatform)
            assertEquals(url, parsed.originalUrl)
            assertEquals(WorkMetadata(), parsed.candidates)
            assertNull(parsed.error)
            assertTrue(url, parsed.isPlatformHome)
            assertFalse(url, parsed.canFetchMetadata)
        }
    }

    @Test
    fun unsupportedPathsKeepSharedCandidatesAndStayAvailableForManualInput() {
        for (url in listOf(
            "https://ridibooks.com/search?q=title",
            "https://series.naver.com/comic/detail.series?categoryNo=2",
            "https://page.kakao.com/content/123/chapters",
            "https://link.ridi.com/",
            "https://naver.me/",
            "https://example.com/",
        )) {
            val raw = "공유 제목\n$url"
            val parsed = parseShareInput(raw)
            assertEquals(raw, parsed.rawText)
            assertEquals(url, parsed.originalUrl)
            assertEquals("공유 제목", parsed.candidates.title?.value)
            assertNull(parsed.error)
            assertFalse(url, parsed.isPlatformHome)
            assertFalse(url, parsed.canFetchMetadata)
        }
    }

    @Test
    fun validNonDefaultPortLinksKeepTheirOriginalUrlAndPlatformForManualInput() {
        val cases = listOf(
            "https://LiNk.RiDi.CoM:8443/m2btumd?keep=a%2Fb+Z#Part" to Platform.RIDI,
            "http://series.naver.com:443/book" to Platform.NAVER_SERIES,
            "https://page.kakao.com:80/content?series_id=52742170" to Platform.KAKAO_PAGE,
            "https://NAVER.ME:8080/5FERtD2Z" to Platform.UNKNOWN,
        )
        for ((url, platform) in cases) {
            val parsed = parseShareInput(url)
            assertEquals(url, parsed.rawText)
            assertEquals(url, parsed.originalUrl)
            assertEquals(platform, parsed.urlPlatform)
            assertEquals(WorkMetadata(), parsed.candidates)
            assertNull(parsed.error)
            assertFalse(parsed.canFetchMetadata)
        }
    }

    @Test
    fun unsupportedHostsRemainManualLinksEvenWhenTheTextClaimsASupportedPlatform() {
        val urls = listOf(
            "https://example.com/book?series_id=52742170#keep",
            "https://link.ridi.com.example.com/m2btumd",
            "https://series.naver.com.example.com/book",
            "https://page.kakao.com.example.com/content/52742170",
        )
        for (url in urls) {
            val rawText = "출처 : 시리즈\n$url"
            val parsed = parseShareInput(rawText)
            assertEquals(rawText, parsed.rawText)
            assertEquals(url, parsed.originalUrl)
            assertEquals(Platform.UNKNOWN, parsed.urlPlatform)
            assertEquals(Platform.NAVER_SERIES, parsed.sharedPlatformHint)
            assertNull(parsed.candidates.contentId)
            assertNull(parsed.error)
            assertFalse(parsed.canFetchMetadata)
        }
    }

    @Test
    fun mismatchedKakaoLabelDoesNotOverrideTheUrlPlatformOrSupplyCandidates() {
        val parsed = parseShareInput("$ridiUrl [카카오페이지] 제목 | 작가")

        assertEquals(Platform.RIDI, parsed.urlPlatform)
        assertEquals(Platform.KAKAO_PAGE, parsed.sharedPlatformHint)
        assertEquals(WorkMetadata(), parsed.candidates)
    }

    @Test
    fun shortUrlTokensAreNeverUsedAsWorkOrVolumeIdentifiers() {
        for (url in listOf(ridiUrl, naverUrl, "https://link.ridi.com/1234567", "https://naver.me/1234567")) {
            val parsed = parseShareInput(url)
            assertNull(parsed.candidates.contentId)
            assertNull(parsed.error)
        }
    }

    @Test
    fun identicalUrlsAreOneLinkWhileKeepingTheOriginalInput() {
        val urls = listOf(ridiUrl, naverUrl, kakaoUrl, "HTTPs://LiNk.RiDi.CoM/m2bTuMd?token=A%2fb+Z#Part")
        for (url in urls) {
            val rawText = "$url\n$url\t$url"
            val parsed = parseShareInput(rawText)

            assertEquals(rawText, parsed.rawText)
            assertEquals(url, parsed.originalUrl)
            assertEquals(WorkMetadata(), parsed.candidates)
            assertNull(parsed.error)
            assertTrue(parsed.canFetchMetadata)
        }
    }

    @Test
    fun duplicateUrlsDoNotRemainInTitleOrAuthorCandidates() {
        val cases = listOf(
            "$naverUrl\n마남 이치\n출처 : 시리즈\n$naverUrl" to
                WorkMetadata(title = MetadataCandidate("마남 이치", ValueSource.SHARED_TEXT)),
            "$kakaoUrl [카카오페이지] 늑대와 향신료 | ISUNA HASEKURA,KEITO KOUME\n$kakaoUrl" to
                WorkMetadata(
                    title = MetadataCandidate("늑대와 향신료", ValueSource.SHARED_TEXT),
                    authorDisplay = MetadataCandidate("ISUNA HASEKURA,KEITO KOUME", ValueSource.SHARED_TEXT),
                ),
        )
        for ((rawText, candidates) in cases) {
            val parsed = parseShareInput(rawText)

            assertEquals(rawText, parsed.rawText)
            assertEquals(candidates, parsed.candidates)
            assertNull(parsed.error)
        }
    }

    @Test
    fun multipleUrlsRejectTheWholeInputInsteadOfChoosingTheFirst() {
        for (rawText in listOf(
            "$ridiUrl\n$naverUrl",
            "$ridiUrl $ridiUrl $naverUrl",
            "$ridiUrl $naverUrl $ridiUrl",
            "https:///bad $ridiUrl",
            "https://example.com/book $ridiUrl",
            "$ridiUrl?keep=1 $ridiUrl?keep=2",
            "$ridiUrl#one $ridiUrl#two",
            "$ridiUrl HTTPS://link.ridi.com/m2btumd",
        )) {
            assertRejected(rawText, ShareInputError.MULTIPLE_URLS)
        }
    }

    @Test
    fun invalidUrisCredentialsAndControlCharactersCannotBecomeLookupUrls() {
        for (rawText in listOf(
            "https:///missing-host",
            "https:///missing-host https:///missing-host",
            "https://link.ridi.com/%GG",
            "https://link.ridi.com:0/path",
            "https://link.ridi.com:65536/path",
            "https://user:password@link.ridi.com/book",
            "https://link.ridi.com@evil.example/book",
            "https://link.ridi.com\\@evil.example/book",
            "$ridiUrl\u0000suffix",
            "$ridiUrl\u001Fsuffix",
            "$ridiUrl\u007Fsuffix",
        )) {
            assertRejected(rawText, ShareInputError.INVALID_URL)
        }
    }

    @Test
    fun blankInputIsAnEmptyDraftButNonblankTextWithoutAWebUrlHasAnInputError() {
        for (rawText in listOf("", " \n\t ")) {
            val parsed = parseShareInput(rawText)
            assertEquals(rawText, parsed.rawText)
            assertNull(parsed.originalUrl)
            assertNull(parsed.error)
            assertFalse(parsed.canFetchMetadata)
            assertEquals(WorkMetadata(), parsed.candidates)
        }
        for (rawText in listOf("마남 이치", "naver.me/5FERtD2Z", "intent://page.kakao.com/content/52742170")) {
            assertRejected(rawText, ShareInputError.MISSING_URL)
        }
    }

    @Test
    fun inputLengthLimitAlsoAppliesToWhitespace() {
        assertNull(parseShareInput(" ".repeat(MAX_SHARE_LENGTH)).error)
        for (rawText in listOf(" ".repeat(MAX_SHARE_LENGTH + 1), ridiUrl + "a".repeat(MAX_SHARE_LENGTH))) {
            assertRejected(rawText, ShareInputError.INPUT_TOO_LONG)
        }
    }

    @Test
    fun kakaoQueryParametersStayUntouchedWithoutProducingContentIdCandidates() {
        val queries = mapOf(
            "utm_source=sh_more&series_id=52742170" to true,
            "series_id=abc" to false,
            "series_id=52742170&series_id=12345" to false,
            "series%5Fid=%35%32%37%34%32%31%37%30&token=a%2Fb+Z" to true,
        )
        for ((query, canFetch) in queries) {
            val url = "https://link-page.kakao.com/open/content?$query#keep%2FPart"
            val parsed = parseShareInput(url)
            assertEquals(url, parsed.rawText)
            assertEquals(url, parsed.originalUrl)
            assertNull(query, parsed.candidates.contentId)
            assertNull(parsed.error)
            assertEquals(query, canFetch, parsed.canFetchMetadata)
        }
    }

    private fun assertRejected(
        rawText: String,
        error: ShareInputError,
    ) {
        val parsed = parseShareInput(rawText)
        assertEquals(rawText, parsed.rawText)
        assertEquals(rawText, error, parsed.error)
        assertNull(parsed.originalUrl)
        assertFalse(parsed.canFetchMetadata)
        assertEquals(WorkMetadata(), parsed.candidates)
    }
}
