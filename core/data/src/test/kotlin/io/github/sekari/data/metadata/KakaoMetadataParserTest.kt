package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 실제 캡처 fixture 외 HTML 조합·변형과 URL 경계 사례는 합성 자료입니다.
class KakaoMetadataParserTest {
    private val parser = KakaoMetadataParser()
    private val originalUrl = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"
    private val pageUrl = "https://page.kakao.com/content/52742170?keep=a%2Fb+Z&empty="
    private val finalUrl = "https://page.kakao.com/content/52742170/?keep=a%2Fb+Z&empty="
    private val target = KakaoPageTarget(originalUrl, pageUrl, "52742170")
    private val ogUrl = "https://page.kakao.com/home/%EB%8A%91%EB%8C%80%EC%99%80-%ED%96%A5%EC%8B%A0%EB%A3%8C/52742170"
    private val coverUrl = "https://dn-img-page.kakao.com/download/resource?kid=iuonV/hyVkK7uiFG/b1qXYLJOvWJtnek9CiNm00&filename=o1"

    @Test
    fun capturedRenderedHeadProvidesHtmlCandidatesAndKeepsBothUrls() =
        runBlocking {
            val html = fixture("rendered/2026-11-18/kakao-content-head.html")
            val input = RenderedMetadataHtml(target, finalUrl, html)

            val result = success(parser.parse(input))

            assertEquals(originalUrl, result.originalUrl)
            assertEquals(finalUrl, result.finalUrl)
            assertEquals(Platform.KAKAO_PAGE, result.resolvedPlatform)
            assertEquals(MetadataCandidate("늑대와 향신료", ValueSource.HTML), result.metadata.title)
            assertEquals(MetadataCandidate("ISUNA HASEKURA,KEITO KOUME", ValueSource.HTML), result.metadata.authorDisplay)
            assertEquals(MetadataCandidate(coverUrl, ValueSource.HTML), result.metadata.coverImageUrl)
            assertEquals(MetadataCandidate("52742170", ValueSource.HTML), result.metadata.contentId)
            assertEquals(html, input.headHtml)
            assertEquals(pageUrl, input.target.pageUrl)
        }

    @Test
    fun eachAvailableFieldCanBeReturnedWithoutTheOtherFields() =
        runBlocking {
            val cases = listOf(
                head(title = "늑대와 향신료") to WorkMetadata(title = candidate("늑대와 향신료")),
                head(author = "ISUNA HASEKURA,KEITO KOUME") to WorkMetadata(authorDisplay = candidate("ISUNA HASEKURA,KEITO KOUME")),
                head(cover = coverUrl) to WorkMetadata(coverImageUrl = candidate(coverUrl)),
            )
            for ((html, expected) in cases) {
                val result = success(parse(html))

                assertEquals(expected.copy(contentId = candidate("52742170")), result.metadata)
            }
        }

    @Test
    fun missingMetadataDoesNotUseDocumentTitleHeadingOrArticleAuthor() =
        runBlocking {
            val html = head() +
                "<title>임의 화면 제목</title><h1>추천 작품</h1><meta property='article:author' content='카카오페이지'>"

            assertEquals(failure(MetadataParseFailureReason.METADATA_UNAVAILABLE), parse(html))
            assertEquals(failure(MetadataParseFailureReason.METADATA_UNAVAILABLE), parse("<title>임의 화면 제목</title><h1>늑대와 향신료</h1>"))
        }

    @Test
    fun rawHttpShellAndAppLinkBridgeDoNotBecomeWorkCandidates() =
        runBlocking {
            for (name in listOf("kakao-content-shell.html", "kakao-app-link-bridge.html")) {
                assertEquals(failure(MetadataParseFailureReason.METADATA_UNAVAILABLE), parse(fixture("public/2026-11-18/$name")))
            }
        }

    @Test
    fun mismatchedOrUnsupportedOgIdentityIsRejectedBeforeUsingAnyFields() =
        runBlocking {
            val identities = listOf(
                "https://page.kakao.com/content/99999999",
                "https://page.kakao.com/home/other/99999999",
                "https://page.kakao.com/login/52742170",
                "https://page.kakao.com:444/content/52742170",
                "http://page.kakao.com/content/52742170",
                "https://page.kakao.com.evil.test/content/52742170",
                "https://page.kakao.com@evil.test/content/52742170",
                "https://page.kakao.com:444/",
                "http://page.kakao.com/",
                "https://page.kakao.com/?other=1",
                "javascript:alert(52742170)",
            )
            for (identity in identities) {
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(head(title = "늑대와 향신료", identity = identity)))
            }
        }

    @Test
    fun missingBlankAndCommonOgIdentityCanWaitForRendering() =
        runBlocking {
            val heads = listOf(
                "",
                "<meta property='og:url'>",
                head(title = "카카오페이지", identity = ""),
                head(title = "카카오페이지", identity = " \n ") + meta("property", "og:url", ""),
                head(title = "카카오페이지", identity = "https://page.kakao.com"),
                head(title = "카카오페이지", identity = "https://page.kakao.com/"),
            )
            for (html in heads) {
                assertEquals(failure(MetadataParseFailureReason.METADATA_UNAVAILABLE), parse(html))
            }
        }

    @Test
    fun conflictingOgUrlsAreRejectedEvenIfOneMatches() =
        runBlocking {
            for (other in listOf("https://page.kakao.com/content/99999999", "https://page.kakao.com/", "")) {
                val html = head(title = "늑대와 향신료") + meta("property", "og:url", other)

                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(html))
            }
        }

    @Test
    fun duplicateIdenticalMetaValuesAreSafeButConflictingFieldsStayUnknown() =
        runBlocking {
            val duplicate = head(title = "늑대와 향신료", author = "작가 A", cover = coverUrl)
            val repeated = success(parse(duplicate + duplicate))
            assertEquals(candidate("늑대와 향신료"), repeated.metadata.title)
            assertEquals(candidate("작가 A"), repeated.metadata.authorDisplay)
            assertEquals(candidate(coverUrl), repeated.metadata.coverImageUrl)

            val conflicted = duplicate + meta("property", "og:title", "다른 제목") + meta("name", "author", "작가 B")
            val result = success(parse(conflicted))
            assertNull(result.metadata.title)
            assertNull(result.metadata.authorDisplay)
            assertEquals(candidate(coverUrl), result.metadata.coverImageUrl)

            val allConflicted = conflicted + meta("property", "og:image", "https://dn-img-page.kakao.com/another.jpg")
            assertEquals(failure(MetadataParseFailureReason.METADATA_UNAVAILABLE), parse(allConflicted))
        }

    @Test
    fun commonServiceValuesAndLogoDoNotCountAsWorkFields() =
        runBlocking {
            for (title in listOf("카카오페이지", "콘텐츠홈", " \n ")) {
                val html = head(title = title, author = "카카오페이지", cover = "https://page.kakaocdn.net/pageweb/shared/ogImage.png")

                assertEquals(failure(MetadataParseFailureReason.METADATA_UNAVAILABLE), parse(html))
            }
        }

    @Test
    fun invalidDecodedTextDoesNotOverwriteOtherUsableCandidates() =
        runBlocking {
            for (invalid in listOf("잘못된\uFFFD문자", " \t ")) {
                val result = success(parse(head(title = invalid, author = invalid, cover = coverUrl)))

                assertNull(result.metadata.title)
                assertNull(result.metadata.authorDisplay)
                assertEquals(candidate(coverUrl), result.metadata.coverImageUrl)
            }
        }

    @Test
    fun relativeUnsafeAndCommonCoverUrlsAreNotCandidates() =
        runBlocking {
            val covers = listOf(
                "/cover.jpg",
                "//dn-img-page.kakao.com/cover.jpg",
                "http://dn-img-page.kakao.com/cover.jpg",
                "https://user:password@dn-img-page.kakao.com/cover.jpg",
                "https://dn-img-page.kakao.com:444/cover.jpg",
                "javascript:alert(1)",
                "file:///cover.jpg",
                "https://dn-img-page.kakao.com/cover \uFFFD.jpg",
                "https://page.kakaocdn.net/pageweb/shared/ogImage.png?tracking=1",
            )
            for (cover in covers) {
                val result = success(parse("<base href='https://dn-img-page.kakao.com/'>" + head(title = "늑대와 향신료", cover = cover)))

                assertNull(result.metadata.coverImageUrl)
                assertEquals(finalUrl, result.finalUrl)
                assertEquals(candidate("늑대와 향신료"), result.metadata.title)
            }
        }

    @Test
    fun loginAndErrorOgTitlesStopTheResultEvenWithAnImage() =
        runBlocking {
            for (title in listOf("로그인", "접근 차단", "Access Denied", "CAPTCHA", "카카오페이지 | 로그인", "카카오페이지 · Sign In")) {
                assertEquals(failure(MetadataParseFailureReason.BLOCKED_PAGE), parse(head(title = title, cover = coverUrl)))
            }
            for (title in listOf("Not Found", "페이지를 찾을 수 없습니다", "카카오페이지 | 오류", "404 Not Found")) {
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(head(title = title, cover = coverUrl)))
            }
        }

    @Test
    fun documentTitleIdentifiesLoginAndErrorsBeforeOgMetadataExists() =
        runBlocking {
            for (title in listOf("로그인", "카카오계정 로그인 | 카카오페이지", "CAPTCHA", "카카오페이지 · Access Denied")) {
                assertEquals(failure(MetadataParseFailureReason.BLOCKED_PAGE), parse("<title>$title</title>"))
            }
            for (title in listOf("오류", "페이지를 찾을 수 없습니다 | 카카오페이지", "500 Internal Server Error")) {
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse("<title>$title</title>"))
            }
        }

    @Test
    fun wordsInsideWorkTitlesDoNotImplyLoginOrErrorPages() =
        runBlocking {
            for (title in listOf("로그인한 악당", "Access Denied라는 작품", "CAPTCHA를 푸는 탐정", "에러가 난 마법사")) {
                val result = success(parse("<title>$title | 카카오페이지</title>" + head(title = title)))

                assertEquals(candidate(title), result.metadata.title)
            }
        }

    @Test
    fun finalUrlMustStillBeTheRequestedDetailPage() =
        runBlocking {
            val destinations = listOf(
                "https://page.kakao.com/",
                "https://page.kakao.com/bridge/applink",
                "https://page.kakao.com/content/99999999",
                "https://page.kakao.com:444/content/52742170",
                "https://evil.test/content/52742170",
            )
            for (url in destinations) {
                val input = RenderedMetadataHtml(target, url, head(title = "늑대와 향신료"))

                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parser.parse(input))
            }
        }

    @Test
    fun invalidTargetCannotBeRepairedByMatchingHtml() =
        runBlocking {
            val targets = listOf(
                target.copy(pageUrl = "https://page.kakao.com/content/99999999"),
                target.copy(originalUrl = "https://link-page.kakao.com/open/content?series_id=99999999"),
                target.copy(contentId = ""),
                target.copy(contentId = "52742170/other"),
            )
            for (invalid in targets) {
                val input = RenderedMetadataHtml(invalid, finalUrl, head(title = "늑대와 향신료"))

                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parser.parse(input))
            }
        }

    @Test
    fun renderedHeadHasItsOwnSizeLimit() =
        runBlocking {
            val html = head(title = "늑대와 향신료").padEnd(8192, ' ')

            assertEquals(candidate("늑대와 향신료"), success(parse(html)).metadata.title)
            assertEquals(failure(MetadataParseFailureReason.CONTENT_TOO_LARGE), parse("$html "))
        }

    @Test
    fun cancellationPropagatesWithoutReturningCandidatesOrFailure() =
        runBlocking {
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                currentCoroutineContext().cancel()
                parse(head(title = "늑대와 향신료"))
            }

            val error = runCatching { pending.await() }.exceptionOrNull()

            assertTrue("Expected caller cancellation, received $error", error is CancellationException)
            assertTrue(pending.isCancelled)
        }

    private suspend fun parse(html: String): MetadataParseResult = parser.parse(RenderedMetadataHtml(target, finalUrl, html))

    private fun head(
        title: String? = null,
        author: String? = null,
        cover: String? = null,
        identity: String = ogUrl,
    ): String =
        buildString {
            append(meta("property", "og:url", identity))
            title?.let { append(meta("property", "og:title", it)) }
            author?.let { append(meta("name", "author", it)) }
            cover?.let { append(meta("property", "og:image", it)) }
        }

    private fun meta(
        attribute: String,
        name: String,
        value: String,
    ): String = "<meta $attribute='$name' content='${value.replace("&", "&amp;").replace("'", "&#39;")}'>"

    private fun fixture(path: String): String =
        checkNotNull(javaClass.getResourceAsStream("/metadata/$path")).bufferedReader().use {
            it.readText()
        }

    private fun candidate(value: String) = MetadataCandidate(value, ValueSource.HTML)

    private fun failure(reason: MetadataParseFailureReason) = MetadataParseResult.Failure(reason)

    private fun success(result: MetadataParseResult): WorkMetadataResult {
        assertTrue("Expected metadata candidates, received $result", result is MetadataParseResult.Success)
        return (result as MetadataParseResult.Success).result
    }
}
