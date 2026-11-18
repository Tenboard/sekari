package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

// 실제 축소 fixture 외 DOM·URL·인코딩 변형은 합성 자료입니다.
class SeriesMetadataParserTest {
    private val parser = SeriesMetadataParser()
    private val originalUrl = "https://naver.me/5FERtD2Z?keep=a%2Fb+Z#source"
    private val detailUrl = "https://m.series.naver.com/comic/detail.series?productNo=13278059"
    private val finalUrl = "$detailUrl&keep=a%2Fb+Z#detail"
    private val coverUrl = "https://comicthumb-phinf.pstatic.net/20261026_180/" +
        "pocket_1793001549149OhbE1_JPEG/001.jpg"

    @Test
    fun capturedDetailProvidesHtmlCandidatesAndPreservesInput() =
        runBlocking {
            val input = fetched(fixture().toByteArray())
            val originalBytes = input.body.copyOf()

            val result = success(parser.parse(input))

            assertEquals(originalUrl, result.originalUrl)
            assertEquals(finalUrl, result.finalUrl)
            assertEquals(Platform.NAVER_SERIES, result.resolvedPlatform)
            assertEquals(candidate("마남 이치"), result.metadata.title)
            assertEquals(candidate("Osamu Nishi, Shiro Usazaki"), result.metadata.authorDisplay)
            assertEquals(candidate(coverUrl), result.metadata.coverImageUrl)
            assertEquals(candidate("13278059"), result.metadata.contentId)
            assertArrayEquals(originalBytes, input.body)
            assertEquals(originalUrl, input.originalUrl)
            assertEquals(finalUrl, input.finalUrl)
        }

    @Test
    fun desktopMobileAndEncodedQueryKeysIdentifyTheSameWork() =
        runBlocking {
            val destinations = listOf(
                detailUrl,
                detailUrl.replace("m.series.naver.com", "series.naver.com"),
                detailUrl.replace("m.series.naver.com", "M.SERIES.NAVER.COM:443"),
                detailUrl.replace("https:", "http:"),
                detailUrl.replace("productNo", "%70roductNo"),
            )
            for (destination in destinations) {
                val result = success(parser.parse(fetched(fixture().toByteArray(), destination = destination)))

                assertEquals(destination, result.finalUrl)
                assertEquals(candidate("13278059"), result.metadata.contentId)
            }
        }

    @Test
    fun unsupportedOrAmbiguousFinalUrlsDoNotProduceCandidates() =
        runBlocking {
            val destinations = listOf(
                "https://naver.me/5FERtD2Z",
                "https://m.series.naver.com/",
                detailUrl.replace("/comic/", "/novel/"),
                detailUrl.replace("13278059", "not-an-id"),
                detailUrl.replace("13278059", ""),
                "$detailUrl&productNo=13278059",
                "$detailUrl&%70roductNo=999",
                detailUrl.replace("m.series.naver.com", "m.series.naver.com.evil.test"),
                detailUrl.replace("m.series.naver.com", "user@m.series.naver.com"),
                detailUrl.replace("m.series.naver.com", "m.series.naver.com:444"),
                detailUrl.replace("https:", "javascript:"),
            )
            for (destination in destinations) {
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parser.parse(fetched(destination = destination)))
            }
        }

    @Test
    fun originalUrlMustBeSupportedAndCannotPointToAnotherDetail() =
        runBlocking {
            val sources = listOf(
                "https://evil.test/share",
                "https://naver.me:444/share",
                "javascript:alert(1)",
                detailUrl.replace("13278059", "999"),
            )
            for (source in sources) {
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parser.parse(fetched(source = source)))
            }
            assertEquals(detailUrl, success(parser.parse(fetched(source = detailUrl))).originalUrl)
        }

    @Test
    fun eitherHtmlIdentityCanVerifyThePageButBothMissingCannot() =
        runBlocking {
            for (selector in listOf("meta[property=og:url]", "link[rel=canonical]")) {
                val html = changedFixture { it.select(selector).remove() }

                assertEquals(candidate("13278059"), success(parse(html)).metadata.contentId)
            }
            val missing = changedFixture { it.select("meta[property=og:url], link[rel=canonical]").remove() }

            assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(missing))
        }

    @Test
    fun everyPresentHtmlIdentityMustMatchTheFinalDetail() =
        runBlocking {
            val identities = listOf(
                "",
                " ",
                "https://series.naver.com/",
                detailUrl.replace("13278059", "999"),
                detailUrl.replace("/comic/", "/novel/"),
                "$detailUrl&productNo=13278059",
                detailUrl.replace("m.series.naver.com", "evil.test"),
                detailUrl.replace("m.series.naver.com", "m.series.naver.com:444"),
            )
            for ((selector, attribute) in listOf("link[rel=canonical]" to "href", "meta[property=og:url]" to "content")) {
                for (identity in identities) {
                    val html = changedFixture { it.select(selector).attr(attribute, identity) }

                    assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(html))
                }
            }
            val duplicate = changedFixture {
                it
                    .head()
                    .appendElement("meta")
                    .attr("property", "og:url")
                    .attr("content", detailUrl.replace("13278059", "999"))
            }
            assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(duplicate))
        }

    @Test
    fun missingOgMetadataUsesOnlyTheVerifiedDetailFields() =
        runBlocking {
            val html = changedFixture { it.select("meta[property]").remove() }
            val result = success(parse(html))

            assertEquals(candidate("마남 이치"), result.metadata.title)
            assertEquals(candidate("Osamu Nishi, Shiro Usazaki"), result.metadata.authorDisplay)
            assertEquals(candidate(coverUrl), result.metadata.coverImageUrl)
        }

    @Test
    fun changedDetailDomKeepsOgCandidatesWithoutUsingUnrelatedAuthorOrImages() =
        runBlocking {
            val html = changedFixture { document ->
                document.select(".nstore_content").attr("class", "changed-layout")
                document.body().append("<h1>추천 작품</h1><dl><dt>작가</dt><dd>다른 작가</dd></dl><img src='https://example.com/other.jpg'>")
            }
            val result = success(parse(html))

            assertEquals(candidate("마남 이치"), result.metadata.title)
            assertNull(result.metadata.authorDisplay)
            assertEquals(candidate("$coverUrl?type=m600x314"), result.metadata.coverImageUrl)
        }

    @Test
    fun serviceHeadingsArticleAuthorAndDocumentTitleAreNotWorkMetadata() =
        runBlocking {
            val html = changedFixture {
                it.select("meta[property=og:title], meta[property=og:image], #ct").remove()
            }

            assertEquals(failure(MetadataParseFailureReason.METADATA_UNAVAILABLE), parse(html))
        }

    @Test
    fun conflictingTitlesStayUnknownAndIdenticalDuplicatesAreHarmless() =
        runBlocking {
            val conflictingBody = changedFixture { it.select(".content_text > strong").forEach { node -> node.text("다른 작품") } }
            assertNull(success(parse(conflictingBody)).metadata.title)

            for (extraTitle in listOf("마남 이치", "다른 작품")) {
                val html = changedFixture {
                    it
                        .head()
                        .appendElement("meta")
                        .attr("property", "og:title")
                        .attr("content", extraTitle)
                }
                val expected = if (extraTitle == "마남 이치") candidate("마남 이치") else null
                assertEquals(expected, success(parse(html)).metadata.title)
            }
        }

    @Test
    fun ambiguousAuthorGroupsDoNotMixPublisherOrUnrelatedNames() =
        runBlocking {
            val cases = listOf(
                changedFixture { it.select("dl.area_dlist > dt").forEach { node -> node.text("출판사") } },
                changedFixture { it.select("dl.area_dlist").append("<dt>출판사</dt><dd>다른 회사</dd>") },
                changedFixture { document ->
                    val group = checkNotNull(document.selectFirst("dl.area_dlist"))
                    group.after(group.outerHtml().replace("Osamu Nishi", "다른 작가"))
                },
            )
            for (html in cases) assertNull(success(parse(html)).metadata.authorDisplay)

            val unrelated = listOf(
                changedFixture { it.body().append("<dl><dt>작가</dt><dd>추천 작품 작가</dd></dl>") },
                changedFixture { it.select("dl.area_dlist").prepend("<dd>작가 라벨보다 앞선 다른 정보</dd>") },
            )
            for (html in unrelated) {
                assertEquals(candidate("Osamu Nishi, Shiro Usazaki"), success(parse(html)).metadata.authorDisplay)
            }
        }

    @Test
    fun multipleDetailContainersDoNotChooseTheFirstAuthorsOrBodyCover() =
        runBlocking {
            val html = changedFixture { document ->
                val detail = checkNotNull(document.selectFirst(".nstore_content"))
                detail.after(detail.outerHtml().replace("Osamu Nishi", "다른 작가"))
            }
            val result = success(parse(html))

            assertNull(result.metadata.authorDisplay)
            assertEquals(candidate("$coverUrl?type=m600x314"), result.metadata.coverImageUrl)
        }

    @Test
    fun coverFallbackDoesNotHideInvalidOrConflictingBodyUrls() =
        runBlocking {
            val absent = changedFixture { it.select(".content_thum img").remove() }
            assertEquals(candidate("$coverUrl?type=m600x314"), success(parse(absent)).metadata.coverImageUrl)

            for (invalid in listOf("http://example.com/cover.jpg", "https://example.com:444/cover.jpg", "javascript:alert(1)")) {
                val html = changedFixture { it.select(".content_thum img").attr("src", invalid) }
                assertNull(success(parse(html)).metadata.coverImageUrl)
            }
            val conflicting = changedFixture {
                it.select(".content_thum a.thum_img").append("<img src='https://example.com/other.jpg'>")
            }
            assertNull(success(parse(conflicting)).metadata.coverImageUrl)
        }

    @Test
    fun eachAvailableFieldCanRemainWhenTheOthersAreAbsent() =
        runBlocking {
            val cases = listOf(
                "dl.area_dlist, .content_thum, meta[property=og:image]" to WorkMetadata(title = candidate("마남 이치")),
                ".content_text > strong, meta[property=og:title], .content_thum, meta[property=og:image]" to
                    WorkMetadata(authorDisplay = candidate("Osamu Nishi, Shiro Usazaki")),
                ".content_text > strong, meta[property=og:title], dl.area_dlist" to WorkMetadata(coverImageUrl = candidate(coverUrl)),
            )
            for ((selector, expected) in cases) {
                val html = changedFixture { it.select(selector).remove() }
                assertEquals(expected.copy(contentId = candidate("13278059")), success(parse(html)).metadata)
            }
        }

    @Test
    fun corruptedOrServiceTextIsNotReturnedAsTitleOrAuthor() =
        runBlocking {
            for (invalid in listOf("잘못된\uFFFD문자", "시리즈", "네이버 시리즈", " \n ")) {
                val html = changedFixture {
                    it.select("meta[property=og:title]").attr("content", invalid)
                    it.select(".content_text > strong, dl.area_dlist > dd").forEach { node -> node.text(invalid) }
                }
                val result = success(parse(html))
                assertNull(result.metadata.title)
                assertNull(result.metadata.authorDisplay)
                assertEquals(candidate(coverUrl), result.metadata.coverImageUrl)
            }
        }

    @Test
    fun loginAndErrorPagesFailWithoutTreatingWordsInsideWorkTitlesAsErrors() =
        runBlocking {
            for (title in listOf("로그인", "시리즈 | CAPTCHA", "Access Denied")) {
                val html = changedFixture { it.title(title) }
                assertEquals(failure(MetadataParseFailureReason.BLOCKED_PAGE), parse(html))
            }
            for (title in listOf("오류", "404 Not Found", "시리즈 | 페이지를 찾을 수 없습니다")) {
                val html = changedFixture { it.select("meta[property=og:title]").attr("content", title) }
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(html))
            }
            val workTitle = "로그인한 악당"
            val ordinary = changedFixture {
                it.title(workTitle)
                it.select("meta[property=og:title]").attr("content", workTitle)
                it.select(".content_text > strong").forEach { node -> node.text(workTitle) }
            }
            assertEquals(candidate(workTitle), success(parse(ordinary)).metadata.title)
        }

    @Test
    fun documentDecodingAndResponseSizeBoundariesArePreserved() =
        runBlocking {
            val encoded = fixture().replace("charset=\"utf-8\"", "charset=\"EUC-KR\"").toByteArray(Charset.forName("EUC-KR"))
            val decoded = success(parser.parse(fetched(encoded, charsetName = "EUC-KR")))
            assertEquals(candidate("마남 이치"), decoded.metadata.title)
            assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parser.parse(fetched(charsetName = "unsupported-charset")))

            val boundary = fixture().toByteArray().let { it + ByteArray(MAX_HTML_BYTES - it.size) { ' '.code.toByte() } }
            assertEquals(candidate("마남 이치"), success(parser.parse(fetched(boundary))).metadata.title)
            assertEquals(failure(MetadataParseFailureReason.CONTENT_TOO_LARGE), parser.parse(fetched(boundary + ' '.code.toByte())))
        }

    @Test
    fun cancellationPropagatesWithoutReturningCandidatesOrFailure() =
        runBlocking {
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                currentCoroutineContext().cancel()
                parse(fixture())
            }
            val error = runCatching { pending.await() }.exceptionOrNull()

            assertTrue("Expected caller cancellation, received $error", error is CancellationException)
            assertTrue(pending.isCancelled)
        }

    private suspend fun parse(html: String): MetadataParseResult = parser.parse(fetched(html.toByteArray()))

    private fun fetched(
        body: ByteArray = fixture().toByteArray(),
        destination: String = finalUrl,
        source: String = originalUrl,
        charsetName: String? = null,
    ): HtmlFetchResult.Success = HtmlFetchResult.Success(source, destination, body, charsetName)

    private fun fixture(): String =
        checkNotNull(javaClass.getResourceAsStream("/metadata/public/2026-11-18/naver-series-detail.html"))
            .bufferedReader()
            .use { it.readText() }

    private fun changedFixture(change: (Document) -> Unit): String = Jsoup.parse(fixture()).apply(change).outerHtml()

    private fun candidate(value: String): MetadataCandidate = MetadataCandidate(value, ValueSource.HTML)

    private fun failure(reason: MetadataParseFailureReason): MetadataParseResult.Failure = MetadataParseResult.Failure(reason)

    private fun success(result: MetadataParseResult): WorkMetadataResult {
        assertTrue("Expected metadata candidates, received $result", result is MetadataParseResult.Success)
        return (result as MetadataParseResult.Success).result
    }
}
