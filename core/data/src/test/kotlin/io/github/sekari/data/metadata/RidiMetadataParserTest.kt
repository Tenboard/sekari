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
class RidiMetadataParserTest {
    private val parser = RidiMetadataParser()
    private val originalUrl = "https://link.ridi.com/m2btumd?keep=a%2Fb+Z#source"
    private val detailUrl = "https://ridibooks.com/books/1019109406"
    private val finalUrl = "$detailUrl?keep=a%2Fb+Z#detail"
    private val coverUrl = "https://img.ridicdn.net/cover/1019125566/xxlarge#1"
    private val authorDisplay = "우사자키 시로 그림, 니시 오사무 글"
    private val detailSelector = ".book-detail-direct-1cjq5o0"
    private val titleSelector = "h1.book-detail-direct-yauigs"
    private val authorGroupSelector = "ul.book-detail-direct-n71l5c"
    private val authorEntrySelector = "$authorGroupSelector > li.book-detail-direct-1svggpe"
    private val authorLinkSelector = "a.book-detail-direct-1k6wwxk"

    @Test
    fun capturedDetailProvidesCandidatesWithoutConfusingCoverAndWorkIds() =
        runBlocking {
            val input = fetched(fixture().toByteArray())
            val originalBytes = input.body.copyOf()

            val result = success(parser.parse(input))

            assertEquals(originalUrl, result.originalUrl)
            assertEquals(finalUrl, result.finalUrl)
            assertEquals(Platform.RIDI, result.resolvedPlatform)
            assertEquals(candidate("마남 이치"), result.metadata.title)
            assertEquals(candidate(authorDisplay), result.metadata.authorDisplay)
            assertEquals(candidate(coverUrl), result.metadata.coverImageUrl)
            assertEquals(candidate("1019109406"), result.metadata.contentId)
            assertArrayEquals(originalBytes, input.body)
            assertEquals(originalUrl, input.originalUrl)
            assertEquals(finalUrl, input.finalUrl)
        }

    @Test
    fun supportedDetailHostsAndDefaultPortsIdentifyTheSameWork() =
        runBlocking {
            val destinations = listOf(
                detailUrl,
                detailUrl.replace("ridibooks.com", "www.ridibooks.com"),
                detailUrl.replace("ridibooks.com", "RIDIBOOKS.COM:443"),
                detailUrl.replace("https:", "http:"),
                detailUrl.replace("https://ridibooks.com", "http://www.ridibooks.com:80"),
            )
            for (destination in destinations) {
                val result = success(parser.parse(fetched(destination = destination)))
                assertEquals(destination, result.finalUrl)
                assertEquals(candidate("1019109406"), result.metadata.contentId)
            }
        }

    @Test
    fun unsupportedFinalUrlsCannotBeRepairedByMatchingHtml() =
        runBlocking {
            val destinations = listOf(
                originalUrl,
                "https://ridibooks.com/",
                detailUrl.replace("ridibooks.com", "link.ridi.com"),
                detailUrl.replace("1019109406", "not-an-id"),
                detailUrl.replace("1019109406", ""),
                "$detailUrl/",
                "$detailUrl/preview",
                detailUrl.replace("/books/", "/book/"),
                detailUrl.replace("1019109406", "%31%30%31%39%31%30%39%34%30%36"),
                detailUrl.replace("ridibooks.com", "ridibooks.com.evil.test"),
                detailUrl.replace("ridibooks.com", "user@ridibooks.com"),
                detailUrl.replace("ridibooks.com", "ridibooks.com:444"),
                detailUrl.replace("https:", "javascript:"),
            )
            for (destination in destinations) {
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parser.parse(fetched(destination = destination)))
            }
        }

    @Test
    fun originalDetailIdentityMustMatchButShortLinkTextIsNotAnId() =
        runBlocking {
            val sources = listOf(
                "https://evil.test/share",
                "https://link.ridi.com:444/share",
                "javascript:alert(1)",
                detailUrl.replace("1019109406", "999"),
                detailUrl.replace("ridibooks.com", "www.ridibooks.com").replace("1019109406", "999"),
            )
            for (source in sources) {
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parser.parse(fetched(source = source)))
            }
            for (source in listOf(detailUrl, "https://link.ridi.com/99999999")) {
                assertEquals(source, success(parser.parse(fetched(source = source))).originalUrl)
            }
        }

    @Test
    fun eitherHtmlIdentityCanVerifyThePageButBothMissingCannot() =
        runBlocking {
            for (selector in listOf("meta[property=og:url]", "link[rel=canonical]")) {
                val html = changedFixture { it.select(selector).remove() }
                assertEquals(candidate("1019109406"), success(parse(html)).metadata.contentId)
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
                "https://ridibooks.com/",
                detailUrl.replace("1019109406", "1019125566"),
                detailUrl.replace("ridibooks.com", "link.ridi.com"),
                detailUrl.replace("ridibooks.com", "evil.test"),
                detailUrl.replace("ridibooks.com", "ridibooks.com:444"),
            )
            for ((selector, attribute) in listOf("link[rel=canonical]" to "href", "meta[property=og:url]" to "content")) {
                for (identity in identities) {
                    val html = changedFixture { it.select(selector).attr(attribute, identity) }
                    assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(html))
                }
            }
            val conflicting = changedFixture {
                it
                    .head()
                    .appendElement("meta")
                    .attr("property", "og:url")
                    .attr("content", detailUrl.replace("1019109406", "999"))
            }
            assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(conflicting))
            val wwwIdentity = changedFixture {
                it.select("link[rel=canonical]").attr("href", detailUrl.replace("ridibooks.com", "www.ridibooks.com"))
            }
            assertEquals(candidate("1019109406"), success(parse(wwwIdentity)).metadata.contentId)
        }

    @Test
    fun missingOgMetadataUsesOnlyTheVerifiedTitleAndAuthors() =
        runBlocking {
            val html = changedFixture { it.select("meta[property]").remove() }
            val result = success(parse(html))

            assertEquals(candidate("마남 이치"), result.metadata.title)
            assertEquals(candidate(authorDisplay), result.metadata.authorDisplay)
            assertNull(result.metadata.coverImageUrl)
        }

    @Test
    fun changedOrMultipleDetailContainersKeepOgWithoutGuessingAuthors() =
        runBlocking {
            val cases = listOf(
                changedFixture { it.select(detailSelector).attr("class", "changed-layout") },
                changedFixture { it.select(authorGroupSelector).attr("class", "changed-author-list") },
                changedFixture { document ->
                    val detail = checkNotNull(document.selectFirst(detailSelector))
                    detail.after(detail.outerHtml().replace("우사자키 시로", "다른 작가"))
                },
            )
            for (html in cases) {
                val result = success(parse(html))
                assertEquals(candidate("마남 이치"), result.metadata.title)
                assertNull(result.metadata.authorDisplay)
                assertEquals(candidate(coverUrl), result.metadata.coverImageUrl)
            }
        }

    @Test
    fun conflictingTitlesStayUnknownAndIdenticalDuplicatesAreHarmless() =
        runBlocking {
            val conflictingBody = changedFixture { it.select(titleSelector).forEach { node -> node.text("다른 작품") } }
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
    fun authorDisplayPreservesOrderAndOnlyRolesActuallyPresent() =
        runBlocking {
            val namesOnly = changedFixture { document ->
                document.select("$authorEntrySelector > div").forEach { display ->
                    val link = checkNotNull(display.selectFirst(authorLinkSelector)).outerHtml()
                    display.html(link)
                }
            }
            assertEquals(candidate("우사자키 시로, 니시 오사무"), success(parse(namesOnly)).metadata.authorDisplay)

            val reversed = changedFixture { document ->
                val group = checkNotNull(document.selectFirst(authorGroupSelector))
                group.html(group.children().reversed().joinToString("") { it.outerHtml() })
            }
            assertEquals(candidate("니시 오사무 글, 우사자키 시로 그림"), success(parse(reversed)).metadata.authorDisplay)
        }

    @Test
    fun authorListIgnoresStyleElements() =
        runBlocking {
            val html = changedFixture { document ->
                document.select(authorGroupSelector).prepend("<style data-emotion='book-detail-direct'>.credit{display:block}</style>")
            }

            assertEquals(candidate(authorDisplay), success(parse(html)).metadata.authorDisplay)
        }

    @Test
    fun multipleAuthorsInOneEntryPreserveOrderSeparatorAndSharedRole() =
        runBlocking {
            val html = changedFixture { document ->
                val link = checkNotNull(document.selectFirst(authorLinkSelector))
                val coAuthor = link.clone().attr("href", "/author/123").text("공동 작가")
                link.after(", ${coAuthor.outerHtml()}")
            }

            assertEquals(candidate("우사자키 시로, 공동 작가 그림, 니시 오사무 글"), success(parse(html)).metadata.authorDisplay)
        }

    @Test
    fun malformedAuthorEntriesDoNotReturnPartialOrUnrelatedNames() =
        runBlocking {
            val cases = listOf(
                changedFixture { it.select(authorEntrySelector).first()?.attr("class", "changed-author-item") },
                changedFixture { it.select(authorEntrySelector).first()?.append("<div>다른 정보</div>") },
                changedFixture { it.select(authorLinkSelector).first()?.remove() },
                changedFixture { it.select(authorLinkSelector).forEach { link -> link.text("") } },
                changedFixture { it.select(authorLinkSelector).first()?.attr("href", "/books/999") },
                changedFixture { it.select(authorLinkSelector).first()?.attr("href", "https://evil.test/author/1") },
                changedFixture { document ->
                    val link = checkNotNull(document.selectFirst(authorLinkSelector))
                    val invalidLink = link.clone().attr("href", "/books/999")
                    link.after(", ${invalidLink.outerHtml()}")
                },
                changedFixture { it.select(authorGroupSelector).append("<li>총 107화</li>") },
                changedFixture { document ->
                    val group = checkNotNull(document.selectFirst(authorGroupSelector))
                    group.after(group.outerHtml())
                },
            )
            for (html in cases) assertNull(success(parse(html)).metadata.authorDisplay)
        }

    @Test
    fun documentTitleTotalEpisodesAndUnrelatedNodesAreNotWorkMetadata() =
        runBlocking {
            val html = changedFixture {
                it.select("meta[property=og:title], meta[property=og:image], $titleSelector, $authorGroupSelector").remove()
                it.body().append("<h1>추천 작품</h1><a href='/author/999'>다른 작가</a><img src='https://example.com/cover.jpg'>")
            }

            assertEquals(failure(MetadataParseFailureReason.METADATA_UNAVAILABLE), parse(html))
        }

    @Test
    fun eachAvailableFieldCanRemainWhenTheOthersAreAbsent() =
        runBlocking {
            val cases = listOf(
                "$authorGroupSelector, meta[property=og:image]" to WorkMetadata(title = candidate("마남 이치")),
                "$titleSelector, meta[property=og:title], meta[property=og:image]" to
                    WorkMetadata(authorDisplay = candidate(authorDisplay)),
                "$titleSelector, meta[property=og:title], $authorGroupSelector" to WorkMetadata(coverImageUrl = candidate(coverUrl)),
            )
            for ((selector, expected) in cases) {
                val html = changedFixture { it.select(selector).remove() }
                assertEquals(expected.copy(contentId = candidate("1019109406")), success(parse(html)).metadata)
            }
        }

    @Test
    fun corruptedOrServiceTextDoesNotBecomeTitleOrAuthorCandidates() =
        runBlocking {
            for (invalid in listOf("잘못된\uFFFD문자", "리디", "리디북스", "만화는 리디", " \n ")) {
                val html = changedFixture { document ->
                    document.select("meta[property=og:title]").attr("content", invalid)
                    document.select(titleSelector).forEach { it.text(invalid) }
                    document.select("$authorEntrySelector > div").forEach { display ->
                        val link = checkNotNull(display.selectFirst(authorLinkSelector))
                        link.text(invalid)
                        display.html(link.outerHtml())
                    }
                }
                val result = success(parse(html))
                assertNull(result.metadata.title)
                assertNull(result.metadata.authorDisplay)
                assertEquals(candidate(coverUrl), result.metadata.coverImageUrl)
            }
        }

    @Test
    fun invalidOrConflictingCoverUrlsStayUnknown() =
        runBlocking {
            val invalidUrls = listOf(
                "http://example.com/cover.jpg",
                "https://example.com:444/cover.jpg",
                "https://user@example.com/cover.jpg",
                "javascript:alert(1)",
                "https://example.com/\uFFFD.jpg",
                "",
            )
            for (invalid in invalidUrls) {
                val html = changedFixture { it.select("meta[property=og:image]").attr("content", invalid) }
                assertNull(success(parse(html)).metadata.coverImageUrl)
            }
            for (extraCover in listOf(coverUrl, "https://example.com/another.jpg")) {
                val html = changedFixture {
                    it
                        .head()
                        .appendElement("meta")
                        .attr("property", "og:image")
                        .attr("content", extraCover)
                }
                val expected = if (extraCover == coverUrl) candidate(coverUrl) else null
                assertEquals(expected, success(parse(html)).metadata.coverImageUrl)
            }
        }

    @Test
    fun loginAndErrorPagesFailWithoutRejectingWordsInsideWorkTitles() =
        runBlocking {
            for (title in listOf("로그인", "리디 | CAPTCHA", "Access Denied")) {
                val html = changedFixture { it.title(title) }
                assertEquals(failure(MetadataParseFailureReason.BLOCKED_PAGE), parse(html))
            }
            for (title in listOf("오류", "404 Not Found", "리디 | 페이지를 찾을 수 없습니다")) {
                val html = changedFixture { it.select("meta[property=og:title]").attr("content", title) }
                assertEquals(failure(MetadataParseFailureReason.INVALID_PAGE), parse(html))
            }
            val workTitle = "로그인한 악당"
            val ordinary = changedFixture {
                it.title(workTitle)
                it.select("meta[property=og:title]").attr("content", workTitle)
                it.select(titleSelector).forEach { node -> node.text(workTitle) }
            }
            assertEquals(candidate(workTitle), success(parse(ordinary)).metadata.title)
        }

    @Test
    fun documentDecodingAndResponseSizeBoundariesArePreserved() =
        runBlocking {
            val encoded = fixture().toByteArray(Charset.forName("EUC-KR"))
            val decoded = success(parser.parse(fetched(encoded, charsetName = "EUC-KR")))
            assertEquals(candidate("마남 이치"), decoded.metadata.title)
            assertEquals(candidate(authorDisplay), decoded.metadata.authorDisplay)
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
        checkNotNull(javaClass.getResourceAsStream("/metadata/public/2026-11-18/ridi-detail.html"))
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
