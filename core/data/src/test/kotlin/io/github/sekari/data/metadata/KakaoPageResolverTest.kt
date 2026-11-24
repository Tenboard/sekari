package io.github.sekari.data.metadata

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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.Proxy
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// URL fixture 외 응답·변형 URL은 합성 자료이며 모든 HTTP 요청은 로컬 TLS 서버로만 보냅니다.
class KakaoPageResolverTest {
    private val server = MockWebServer()
    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val serverCertificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    private val clientCertificates = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    private val clients = mutableListOf<OkHttpClient>()
    private val sharedUrl = "https://link-page.kakao.com/open/content?utm_source=sh_more&series_id=52742170"
    private val detailUrl = "https://page.kakao.com/content/52742170?keep=a%2Fb+Z&empty=#fragment"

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
    fun directDetailUrlKeepsOriginalQueryAndFragmentWithoutAnHttpRequest() =
        runBlocking {
            val result = success(resolver().resolve(detailUrl))

            assertEquals(KakaoPageTarget(detailUrl, detailUrl, "52742170"), result)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun unsupportedAndAmbiguousInputDoesNotStartAnHttpRequest() =
        runBlocking {
            val resolver = resolver()
            val urls = listOf(
                "https://naver.me/example",
                "https://ridibooks.com/books/52742170",
                "http://link-page.kakao.com/open/content?series_id=52742170",
                "https://link-page.kakao.com.evil.test/open/content?series_id=52742170",
                "https://link-page.kakao.com:8443/open/content?series_id=52742170",
                "https://user@link-page.kakao.com/open/content?series_id=52742170",
                "https://link-page.kakao.com/open/content",
                "$sharedUrl&series_id=999",
                "https://link-page.kakao.com/open/content?series_id=abc",
                "https://page.kakao.com/bridge/applink?prurl=${encode(detailUrl)}",
                "https://page.kakao.com/content/52742170/chapters",
            )

            for (url in urls) failure(resolver.resolve(url), KakaoPageResolveFailureReason.UNSUPPORTED_LINK)

            assertEquals(0, server.requestCount)
        }

    @Test
    fun capturedBridgeUrlResolvesItsExactPageUrlWithoutFetchingTheDetailAgain() =
        runBlocking {
            val bridgeUrl = fixtureBridgeUrl()
            server.enqueue(redirect(bridgeUrl))
            server.enqueue(html())

            val target = success(resolver().resolve(sharedUrl))

            val expected = "https://page.kakao.com/content/52742170?utm_source=sh_more&plpu=" +
                "https%3A%2F%2Flink-page.kakao.com%2Fopen%2Fcontent%3Futm_source%3Dsh_more%26series_id%3D52742170%26alfallback%3Dstore"
            assertEquals(sharedUrl, target.originalUrl)
            assertEquals(expected, target.pageUrl)
            assertEquals("52742170", target.contentId)
            assertTrue(target.acceptsPage(expected))
            assertEquals(2, server.requestCount)
            assertEquals("/open/content?utm_source=sh_more&series_id=52742170", checkNotNull(server.takeRequest()).target)
            assertEquals(bridgeUrl.substringAfter("https://page.kakao.com"), checkNotNull(server.takeRequest()).target)
        }

    @Test
    fun directRedirectToTheSameDetailIsAcceptedAndRetainsTheOriginalShareUrl() =
        runBlocking {
            server.enqueue(redirect(detailUrl))
            server.enqueue(html())

            val target = success(resolver().resolve(sharedUrl))

            assertEquals(sharedUrl, target.originalUrl)
            assertEquals(detailUrl, target.pageUrl)
            assertEquals("52742170", target.contentId)
            assertEquals(2, server.requestCount)
        }

    @Test
    fun malformedOrDifferentWorkRedirectTargetsAreRejectedBeforeFetchingThem() =
        runBlocking {
            val badPages = listOf(
                "https://page.kakao.com/content/99999999",
                "http://page.kakao.com/content/52742170",
                "https://page.kakao.com.evil.test/content/52742170",
                "https://page.kakao.com:8443/content/52742170",
                "https://user@page.kakao.com/content/52742170",
                "https://page.kakao.com/login",
                "kakaopage://open/content?series_id=52742170",
                encode(detailUrl),
            )
            val badDestinations = badPages.map { "https://page.kakao.com/bridge/applink?prurl=${encode(it)}" } + listOf(
                "https://page.kakao.com/bridge/applink",
                "https://page.kakao.com/bridge/applink?prurl=${encode(detailUrl)}&prurl=${encode(detailUrl)}",
                "https://page.kakao.com/bridge/applink?prurl=%25GG",
                "https://page.kakao.com/bridge/applink?prurl=",
                "https://page.kakao.com/content/99999999",
                "https://page.kakao.com/login?prurl=${encode(detailUrl)}",
                "https://page.kakao.com/error?prurl=${encode(detailUrl)}",
                "https://page.kakao.com/?prurl=${encode(detailUrl)}",
            )
            val resolver = resolver()

            for (destination in badDestinations) {
                val before = server.requestCount
                server.enqueue(redirect(destination))

                val rejected = failure(resolver.resolve(sharedUrl), KakaoPageResolveFailureReason.FETCH_FAILED)

                assertEquals(
                    destination,
                    HtmlFetchResult.Failure(sharedUrl, HtmlFetchFailureReason.UNSUPPORTED_URL, 302),
                    rejected.fetchFailure,
                )
                assertEquals("Unexpected follow-up request for $destination", before + 1, server.requestCount)
            }
        }

    @Test
    fun unchangedShareResponseDoesNotInventADetailUrlFromTheSeriesId() =
        runBlocking {
            server.enqueue(html("<a href='$detailUrl'>다른 링크</a>"))

            failure(resolver().resolve(sharedUrl), KakaoPageResolveFailureReason.UNVERIFIED_TARGET)

            assertEquals(1, server.requestCount)
        }

    @Test
    fun successfulBridgeResponseWithALoginOrBlockTitleDoesNotProduceATarget() =
        runBlocking {
            val resolver = resolver()
            for (title in listOf("로그인", "카카오계정 로그인", "접근 제한 | 카카오페이지", "접근 차단", "CAPTCHA verification", "Access Denied")) {
                val before = server.requestCount
                server.enqueue(redirect(fixtureBridgeUrl()))
                server.enqueue(html("<title>$title</title>"))

                failure(resolver.resolve(sharedUrl), KakaoPageResolveFailureReason.BLOCKED_PAGE)

                assertEquals(before + 2, server.requestCount)
            }
        }

    @Test
    fun successfulBridgeResponseWithAnErrorTitleOrUnreadableEncodingDoesNotProduceATarget() =
        runBlocking {
            val resolver = resolver()
            for (title in listOf("오류", "페이지를 찾을 수 없습니다 | 카카오페이지", "404 Not Found", "500 Internal Server Error")) {
                server.enqueue(redirect(fixtureBridgeUrl()))
                server.enqueue(html("<title>$title</title>"))

                failure(resolver.resolve(sharedUrl), KakaoPageResolveFailureReason.UNVERIFIED_TARGET)
            }
            server.enqueue(redirect(fixtureBridgeUrl()))
            server.enqueue(
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html; charset=unsupported-charset")
                    .body("<html></html>")
                    .build(),
            )

            failure(resolver.resolve(sharedUrl), KakaoPageResolveFailureReason.UNVERIFIED_TARGET)

            assertEquals(10, server.requestCount)
        }

    @Test
    fun ordinaryWorkTitlesAndLoginTextInTheBodyAreNotMistakenForABlockedPage() =
        runBlocking {
            server.enqueue(redirect(detailUrl))
            server.enqueue(html("<title>게임에 로그인한 용사</title><button>로그인</button>"))

            assertEquals(detailUrl, success(resolver().resolve(sharedUrl)).pageUrl)

            assertEquals(2, server.requestCount)
        }

    @Test
    fun httpFailuresRetainTheirOriginalReasonAndStatus() =
        runBlocking {
            val resolver = resolver()
            for ((status, reason) in listOf(
                401 to HtmlFetchFailureReason.AUTHENTICATION_REQUIRED,
                403 to HtmlFetchFailureReason.ACCESS_DENIED,
                429 to HtmlFetchFailureReason.RATE_LIMITED,
            )) {
                server.enqueue(MockResponse.Builder().code(status).build())

                val failure = failure(resolver.resolve(sharedUrl), KakaoPageResolveFailureReason.FETCH_FAILED)

                assertEquals(HtmlFetchResult.Failure(sharedUrl, reason, status), failure.fetchFailure)
            }
            assertEquals(3, server.requestCount)
        }

    @Test
    fun failedAndUnsupportedRedirectsStopWithoutFollowingTheirDestination() =
        runBlocking {
            val resolver = resolver()
            server.enqueue(MockResponse.Builder().code(302).build())
            val missing = failure(resolver.resolve(sharedUrl), KakaoPageResolveFailureReason.FETCH_FAILED)
            assertEquals(HtmlFetchFailureReason.REDIRECT_FAILED, missing.fetchFailure?.reason)
            assertEquals(1, server.requestCount)

            server.enqueue(redirect("https://outside.example.test/content/52742170"))
            val unsupported = failure(resolver.resolve(sharedUrl), KakaoPageResolveFailureReason.FETCH_FAILED)
            assertEquals(HtmlFetchFailureReason.UNSUPPORTED_URL, unsupported.fetchFailure?.reason)
            assertEquals(2, server.requestCount)
        }

    @Test
    fun fetchTimeoutRemainsATimeoutAndDoesNotRetry() =
        runBlocking {
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())

            val result = failure(resolver(timeoutMillis = 200).resolve(sharedUrl), KakaoPageResolveFailureReason.FETCH_FAILED)

            assertEquals(HtmlFetchFailureReason.TIMEOUT, result.fetchFailure?.reason)
            assertTrue(server.requestCount <= 1)
        }

    @Test
    fun callerCancellationCancelsTheHttpCallWithoutDeliveringATarget() =
        runBlocking {
            val cancelled = CountDownLatch(1)
            val resolver = resolver(cancelled = cancelled)
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
            var delivered = false
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                resolver.resolve(sharedUrl).also { delivered = true }
            }
            try {
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                pending.cancelAndJoin()

                assertTrue(pending.isCancelled)
                assertTrue(cancelled.await(3, TimeUnit.SECONDS))
                assertFalse(delivered)
                assertEquals(1, server.requestCount)
            } finally {
                pending.cancelAndJoin()
            }
        }

    @Test
    fun alreadyCancelledCallerDoesNotReceiveEvenADirectTarget() =
        runBlocking {
            val resolver = resolver()
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                currentCoroutineContext().cancel()
                resolver.resolve(detailUrl)
            }

            assertTrue(runCatching { pending.await() }.exceptionOrNull() is CancellationException)
            assertEquals(0, server.requestCount)
        }

    private fun resolver(
        timeoutMillis: Long = HTML_FETCH_TIMEOUT_MILLIS,
        cancelled: CountDownLatch? = null,
    ): KakaoPageResolver {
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
        return KakaoPageResolver(HtmlFetcher(client, timeoutMillis))
    }

    private fun html(body: String = "<html></html>"): MockResponse =
        MockResponse
            .Builder()
            .addHeader("Content-Type", "text/html")
            .body(body)
            .build()

    private fun redirect(destination: String): MockResponse =
        MockResponse
            .Builder()
            .code(302)
            .addHeader("Location", destination)
            .build()

    private fun fixtureBridgeUrl(): String =
        checkNotNull(javaClass.getResourceAsStream("/metadata/public/2026-11-18/kakao-bridge-final-url.txt"))
            .bufferedReader()
            .use { input -> input.lineSequence().single { it.startsWith("https://") } }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun success(result: KakaoPageResolveResult): KakaoPageTarget {
        assertTrue("Expected a verified target, received $result", result is KakaoPageResolveResult.Success)
        return (result as KakaoPageResolveResult.Success).target
    }

    private fun failure(
        result: KakaoPageResolveResult,
        reason: KakaoPageResolveFailureReason,
    ): KakaoPageResolveResult.Failure {
        assertTrue("Expected $reason, received $result", result is KakaoPageResolveResult.Failure)
        return (result as KakaoPageResolveResult.Failure).also { assertEquals(reason, it.reason) }
    }
}
