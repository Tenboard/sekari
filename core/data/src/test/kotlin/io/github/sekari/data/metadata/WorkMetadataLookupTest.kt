package io.github.sekari.data.metadata

import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.QueueDispatcher
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.jsoup.Jsoup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// 실제 축소 fixture 외 응답·리디렉션·DOM 변형은 합성 자료이며 모든 요청은 로컬 TLS 서버로만 보냅니다.
class WorkMetadataLookupTest {
    private val server = MockWebServer()
    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val serverCertificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    private val clientCertificates = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    private val clients = mutableListOf<OkHttpClient>()
    private val ridiSharedUrl = "https://link.ridi.com/m2btumd?keep=a%2Fb+Z#source"
    private val ridiDetailUrl = "https://ridibooks.com/books/1019109406?keep=a%2Fb+Z#detail"
    private val seriesSharedUrl = "https://naver.me/5FERtD2Z?keep=a%2Fb+Z#source"
    private val seriesDetailUrl = "https://m.series.naver.com/comic/detail.series?productNo=13278059&keep=a%2Fb+Z#detail"
    private val kakaoSharedUrl = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"
    private val kakaoDetailUrl = "https://page.kakao.com/content/52742170?keep=a%2Fb+Z&empty=#fragment"

    @Before
    fun startServer() {
        server.dispatcher = QueueDispatcher().apply { setFailFast(MockResponse.Builder().code(500).build()) }
        server.useHttps(serverCertificates.sslSocketFactory())
        server.protocols = listOf(Protocol.HTTP_1_1)
        server.start(InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1)), 0)
    }

    @After
    fun closeResources() {
        try {
            for (client in clients) {
                client.dispatcher.cancelAll()
                client.connectionPool.evictAll()
                client.dispatcher.executorService.shutdownNow()
                client.cache?.close()
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun directStaticPagesAreFetchedOnceAndParsedByTheirPlatform() =
        runBlocking {
            val lookup = lookup()
            for ((url, fixtureName, platform) in listOf(
                Triple(ridiDetailUrl, "ridi-detail.html", Platform.RIDI),
                Triple(seriesDetailUrl, "naver-series-detail.html", Platform.NAVER_SERIES),
            )) {
                val before = server.requestCount
                server.enqueue(html(fixture(fixtureName)))

                val result = success(lookup.lookup(url))

                assertEquals(url, result.originalUrl)
                assertEquals(url, result.finalUrl)
                assertEquals(platform, result.resolvedPlatform)
                assertEquals(candidate("마남 이치"), result.metadata.title)
                assertEquals(before + 1, server.requestCount)
            }
        }

    @Test
    fun ridiSharedLinkKeepsOriginalAndFinalUrlsAndReturnsHtmlCandidates() =
        runBlocking {
            server.enqueue(redirect(ridiDetailUrl))
            server.enqueue(html(fixture("ridi-detail.html")))

            val result = success(lookup().lookup(ridiSharedUrl))

            assertEquals(ridiSharedUrl, result.originalUrl)
            assertEquals(ridiDetailUrl, result.finalUrl)
            assertEquals(Platform.RIDI, result.resolvedPlatform)
            assertEquals(candidate("마남 이치"), result.metadata.title)
            assertEquals(candidate("우사자키 시로 그림, 니시 오사무 글"), result.metadata.authorDisplay)
            assertEquals(candidate("https://img.ridicdn.net/cover/1019125566/xxlarge#1"), result.metadata.coverImageUrl)
            assertEquals(candidate("1019109406"), result.metadata.contentId)
            assertEquals(2, server.requestCount)
        }

    @Test
    fun naverShortLinkFollowsTheRecordedDetailRedirectsAndUsesTheFinalProductNumber() =
        runBlocking {
            server.enqueue(redirect("https://m.series.naver.com/comic/detail.nhn?originalProductId=669235"))
            server.enqueue(redirect("https://m.series.naver.com/comic/detail.series?originalProductId=669235"))
            server.enqueue(redirect(seriesDetailUrl))
            server.enqueue(html(fixture("naver-series-detail.html")))

            val result = success(lookup().lookup(seriesSharedUrl))

            assertEquals(seriesSharedUrl, result.originalUrl)
            assertEquals(seriesDetailUrl, result.finalUrl)
            assertEquals(Platform.NAVER_SERIES, result.resolvedPlatform)
            assertEquals(candidate("마남 이치"), result.metadata.title)
            assertEquals(candidate("Osamu Nishi, Shiro Usazaki"), result.metadata.authorDisplay)
            assertEquals(
                candidate("https://comicthumb-phinf.pstatic.net/20261026_180/pocket_1793001549149OhbE1_JPEG/001.jpg"),
                result.metadata.coverImageUrl,
            )
            assertEquals(candidate("13278059"), result.metadata.contentId)
            assertEquals(4, server.requestCount)
        }

    @Test
    fun naverShortDomainDoesNotForceTheSeriesParser() =
        runBlocking {
            server.enqueue(redirect(ridiDetailUrl))
            server.enqueue(html(fixture("ridi-detail.html")))

            val result = success(lookup().lookup(seriesSharedUrl))

            assertEquals(seriesSharedUrl, result.originalUrl)
            assertEquals(ridiDetailUrl, result.finalUrl)
            assertEquals(Platform.RIDI, result.resolvedPlatform)
            assertEquals(candidate("1019109406"), result.metadata.contentId)
            assertEquals(2, server.requestCount)
        }

    @Test
    fun directKakaoPageRequiresWebViewWithoutAnHttpRequest() =
        runBlocking {
            val result = lookup().lookup(kakaoDetailUrl)

            assertEquals(
                MetadataLookupResult.RequiresWebView(KakaoPageTarget(kakaoDetailUrl, kakaoDetailUrl, "52742170")),
                result,
            )
            assertEquals(0, server.requestCount)
        }

    @Test
    fun kakaoSharedLinkFollowsOneRedirectChainWithoutRefetchingOrLoadingTheDetail() =
        runBlocking {
            val bridgeUrl = fixtureBridgeUrl()
            server.enqueue(redirect(bridgeUrl))
            server.enqueue(html(fixture("kakao-app-link-bridge.html")))

            val result = lookup().lookup(kakaoSharedUrl)

            assertTrue(result is MetadataLookupResult.RequiresWebView)
            val target = (result as MetadataLookupResult.RequiresWebView).target
            val expectedPageUrl = "https://page.kakao.com/content/52742170?utm_source=sh_more&plpu=" +
                "https%3A%2F%2Flink-page.kakao.com%2Fopen%2Fcontent%3Futm_source%3Dsh_more%26series_id%3D52742170%26alfallback%3Dstore"
            assertEquals(KakaoPageTarget(kakaoSharedUrl, expectedPageUrl, "52742170"), target)
            assertTrue(target.acceptsPage(expectedPageUrl))
            assertEquals(2, server.requestCount)
            assertEquals("/open/content?utm_source=sh_more&series_id=52742170", checkNotNull(server.takeRequest()).target)
            assertEquals(bridgeUrl.substringAfter("https://page.kakao.com"), checkNotNull(server.takeRequest()).target)
        }

    @Test
    fun invalidAndUnsupportedInitialUrlsFailBeforeMakingRequests() =
        runBlocking {
            val lookup = lookup()
            for ((url, reason) in listOf(
                "javascript:alert(1)" to HtmlFetchFailureReason.INVALID_URL,
                "https://user@ridibooks.com/books/1019109406" to HtmlFetchFailureReason.INVALID_URL,
                "https://outside.example.test/work" to HtmlFetchFailureReason.UNSUPPORTED_URL,
                "https://page.kakao.com:8443/content/52742170" to HtmlFetchFailureReason.UNSUPPORTED_URL,
            )) {
                assertEquals(MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(url, reason)), lookup.lookup(url))
            }
            assertEquals(0, server.requestCount)
        }

    @Test
    fun directHomeSearchAndUnrecognizedDetailPathsMakeNoRequests() =
        runBlocking {
            val lookup = lookup()
            for (url in listOf(
                "https://ridibooks.com",
                "https://ridibooks.com/?utm_source=share#top",
                "https://ridibooks.com/search?q=title",
                "https://ridibooks.com/books/123/chapters",
                "https://series.naver.com/",
                "https://m.series.naver.com/comic/list.series",
                "https://m.series.naver.com/comic/detail.series?productNo=1&productNo=2",
                "https://naver.me/",
                "https://link.ridi.com/",
            )) {
                assertEquals(
                    MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(url, HtmlFetchFailureReason.UNSUPPORTED_URL)),
                    lookup.lookup(url),
                )
            }
            assertEquals(0, server.requestCount)
        }

    @Test
    fun unsupportedKakaoPathsKeepTheResolverFailureWithoutFetching() =
        runBlocking {
            val lookup = lookup()
            for (url in listOf("https://page.kakao.com/", "$kakaoSharedUrl&series_id=999")) {
                assertEquals(
                    MetadataLookupResult.Failure.Resolve(KakaoPageResolveFailureReason.UNSUPPORTED_LINK),
                    lookup.lookup(url),
                )
            }
            assertEquals(0, server.requestCount)
        }

    @Test
    fun bothStaticAndKakaoHttpFailuresKeepTheOriginalReasonAndStatus() =
        runBlocking {
            val lookup = lookup()
            for ((url, status, reason) in listOf(
                Triple(ridiDetailUrl, 403, HtmlFetchFailureReason.ACCESS_DENIED),
                Triple(kakaoSharedUrl, 429, HtmlFetchFailureReason.RATE_LIMITED),
            )) {
                server.enqueue(MockResponse.Builder().code(status).build())
                assertEquals(MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(url, reason, status)), lookup.lookup(url))
            }
            assertEquals(2, server.requestCount)
        }

    @Test
    fun unsupportedRedirectsStopBeforeRequestingTheirDestination() =
        runBlocking {
            val lookup = lookup()
            for ((url, destination) in listOf(
                seriesSharedUrl to "https://outside.example.test/work",
                kakaoSharedUrl to "https://outside.example.test/work",
                seriesSharedUrl to "https://series.naver.com/?utm_source=share",
                ridiSharedUrl to "https://ridibooks.com/search?q=title",
                seriesSharedUrl to "https://m.series.naver.com/comic/detail.nhn?originalProductId=wrong",
                seriesSharedUrl to "https://m.series.naver.com/comic/detail.series?originalProductId=1&originalProductId=2",
                kakaoSharedUrl to "https://page.kakao.com/",
            )) {
                val before = server.requestCount
                server.enqueue(redirect(destination))

                assertEquals(
                    MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(url, HtmlFetchFailureReason.UNSUPPORTED_URL, 302)),
                    lookup.lookup(url),
                )
                assertEquals(destination, before + 1, server.requestCount)
            }
        }

    @Test
    fun staticParserFailuresKeepTheirReasonInsteadOfBecomingSuccessfulEmptyMetadata() =
        runBlocking {
            val lookup = lookup()
            for ((url, body, reason) in listOf(
                Triple(ridiDetailUrl, "<title>로그인</title>", MetadataParseFailureReason.BLOCKED_PAGE),
                Triple(seriesDetailUrl, "<title>홈</title><h1>추천 작품</h1>", MetadataParseFailureReason.INVALID_PAGE),
                Triple(
                    ridiDetailUrl,
                    "<link rel='canonical' href='https://ridibooks.com/books/1019109406'>",
                    MetadataParseFailureReason.METADATA_UNAVAILABLE,
                ),
            )) {
                val before = server.requestCount
                server.enqueue(html(body))

                assertEquals(MetadataLookupResult.Failure.Parse(reason), lookup.lookup(url))
                assertEquals(before + 1, server.requestCount)
            }
        }

    @Test
    fun partialStaticMetadataKeepsMissingFieldsNull() =
        runBlocking {
            val document = Jsoup.parse(fixture("ridi-detail.html"))
            document.select("meta[property=og:image], ul.book-detail-direct-n71l5c").remove()
            server.enqueue(html(document.outerHtml()))

            val result = success(lookup().lookup(ridiDetailUrl))

            assertEquals(candidate("마남 이치"), result.metadata.title)
            assertEquals(candidate("1019109406"), result.metadata.contentId)
            assertNull(result.metadata.authorDisplay)
            assertNull(result.metadata.coverImageUrl)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun kakaoSharedLinkKeepsTheBlockedPageReasonForARecognizedBridge() =
        runBlocking {
            server.enqueue(redirect(fixtureBridgeUrl()))
            server.enqueue(html("<title>카카오계정 로그인</title>"))
            assertEquals(MetadataLookupResult.Failure.Resolve(KakaoPageResolveFailureReason.BLOCKED_PAGE), lookup().lookup(kakaoSharedUrl))
            assertEquals(2, server.requestCount)
        }

    @Test
    fun naverRedirectToKakaoStopsBeforeFetchingTheDestinationOrStartingAWebView() =
        runBlocking {
            server.enqueue(redirect(kakaoDetailUrl))

            assertEquals(
                MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(seriesSharedUrl, HtmlFetchFailureReason.UNSUPPORTED_URL, 302)),
                lookup().lookup(seriesSharedUrl),
            )
            assertEquals(1, server.requestCount)
        }

    @Test
    fun unresolvedShortLinkCannotUseAnUnrelatedDetailFixtureAsMetadata() =
        runBlocking {
            server.enqueue(html(fixture("naver-series-detail.html")))

            assertEquals(
                MetadataLookupResult.Failure.Parse(MetadataParseFailureReason.INVALID_PAGE),
                lookup().lookup(seriesSharedUrl),
            )
            assertEquals(1, server.requestCount)
        }

    @Test
    fun fetchTimeoutIsPreservedWithoutRetrying() =
        runBlocking {
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())

            assertEquals(
                MetadataLookupResult.Failure.Fetch(HtmlFetchResult.Failure(ridiDetailUrl, HtmlFetchFailureReason.TIMEOUT)),
                lookup(timeoutMillis = 300).lookup(ridiDetailUrl),
            )
            assertTrue(server.requestCount <= 1)
        }

    @Test
    fun callerCancellationCancelsHttpWithoutDeliveringEitherKindOfResult() =
        runBlocking {
            for (url in listOf(ridiDetailUrl, kakaoSharedUrl)) {
                val before = server.requestCount
                val cancelled = CountDownLatch(1)
                val lookup = lookup(cancelled = cancelled)
                server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
                var delivered = false
                val pending = async(start = CoroutineStart.UNDISPATCHED) {
                    lookup.lookup(url).also { delivered = true }
                }
                try {
                    assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                    pending.cancelAndJoin()

                    assertTrue(pending.isCancelled)
                    assertTrue(cancelled.await(3, TimeUnit.SECONDS))
                    assertFalse(delivered)
                    assertEquals(before + 1, server.requestCount)
                } finally {
                    pending.cancelAndJoin()
                }
            }
        }

    @Test
    fun alreadyCancelledCallerReceivesNeitherMetadataNorDirectWebViewTarget() =
        runBlocking {
            val lookup = lookup()
            for (url in listOf(ridiDetailUrl, kakaoDetailUrl)) {
                val pending = async(start = CoroutineStart.UNDISPATCHED) {
                    currentCoroutineContext().cancel()
                    lookup.lookup(url)
                }

                assertTrue(runCatching { pending.await() }.exceptionOrNull() is CancellationException)
            }
            assertEquals(0, server.requestCount)
        }

    private fun lookup(
        timeoutMillis: Long = HTML_FETCH_TIMEOUT_MILLIS,
        cancelled: CountDownLatch? = null,
    ): WorkMetadataLookup {
        val destination = server.url("/")
        val client = createMetadataHttpClient()
            .newBuilder()
            .proxy(Proxy.NO_PROXY)
            .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
            .dns { host ->
                if (host != destination.host) throw UnknownHostException("External DNS is forbidden in this test: $host")
                listOf(server.socketAddress.address)
            }.addInterceptor { chain ->
                val request = chain.request()
                val routedUrl = request.url
                    .newBuilder()
                    .scheme(destination.scheme)
                    .host(destination.host)
                    .port(destination.port)
                    .build()
                chain
                    .proceed(request.newBuilder().url(routedUrl).build())
                    .newBuilder()
                    .request(request)
                    .build()
            }.eventListener(object : EventListener() {
                override fun canceled(call: Call) {
                    cancelled?.countDown()
                }
            })
            .build()
            .also(clients::add)
        val fetcher = HtmlFetcher(client, timeoutMillis)
        return WorkMetadataLookup(fetcher, RidiMetadataParser(), SeriesMetadataParser(), KakaoPageResolver(fetcher))
    }

    private fun html(body: String): MockResponse =
        MockResponse
            .Builder()
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .body(body)
            .build()

    private fun redirect(destination: String): MockResponse =
        MockResponse
            .Builder()
            .code(302)
            .addHeader("Location", destination)
            .build()

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/metadata/public/2026-11-18/$name"))
            .bufferedReader()
            .use { it.readText() }

    private fun fixtureBridgeUrl(): String = fixture("kakao-bridge-final-url.txt").lineSequence().single { it.startsWith("https://") }

    private fun candidate(value: String): MetadataCandidate = MetadataCandidate(value, ValueSource.HTML)

    private fun success(result: MetadataLookupResult): WorkMetadataResult {
        assertTrue("Expected parsed metadata, received $result", result is MetadataLookupResult.Success)
        return (result as MetadataLookupResult.Success).result
    }
}
