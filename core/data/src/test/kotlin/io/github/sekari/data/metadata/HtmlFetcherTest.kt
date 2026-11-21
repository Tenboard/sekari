package io.github.sekari.data.metadata

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import javax.net.ssl.SSLHandshakeException

// 응답은 합성 자료이며 모든 HTTP 요청은 로컬 MockWebServer로만 전달합니다.
class HtmlFetcherTest {
    private val server = MockWebServer()
    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val serverCertificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    private val clientCertificates = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    private val clients = mutableListOf<OkHttpClient>()
    private val originalUrl = "https://ridibooks.com/books/1?keep=a%2Fb+Z&empty=#fragment"

    @Before
    fun startServer() {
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
    fun htmlSuccessKeepsUndecodedBytesDeclaredCharsetAndOriginalUrl() =
        runBlocking {
            val sharedUrl = "HTTPS://RiDiBooks.com:443/a/../books/1?keep=a%2Fb+Z&empty=#fragment"
            val probe = CallProbe()
            val client = client(probe)
            val bytes = "<html><p>café</p></html>".toByteArray(Charsets.ISO_8859_1)
            server.enqueue(
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html; charset=ISO-8859-1")
                    .body(Buffer().write(bytes))
                    .build(),
            )

            val result = success(HtmlFetcher(client).fetch(sharedUrl))

            assertArrayEquals(bytes, result.body)
            assertEquals("ISO-8859-1", result.charsetName)
            assertEquals(sharedUrl, result.originalUrl)
            assertEquals(originalUrl, result.finalUrl)
            val document = (HtmlDocumentParser().parse(result) as HtmlDocumentResult.Success).document
            assertEquals("café", document.body().text())
            assertEquals(originalUrl, document.location())
            assertArrayEquals(bytes, result.body)
            val request = checkNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            assertEquals("GET", request.method)
            assertEquals("/books/1?keep=a%2Fb+Z&empty=", request.target)
            assertEquals("text/html, application/xhtml+xml", request.headers["Accept"])
            assertEquals(5_000, client.connectTimeoutMillis)
            assertEquals(10_000, client.readTimeoutMillis)
            assertEquals(15_000, client.callTimeoutMillis)
            assertFalse(client.followRedirects)
            assertFalse(client.followSslRedirects)
            assertFalse(client.retryOnConnectionFailure)
            assertSettled(client, probe)
        }

    @Test
    fun xhtmlWithoutADeclaredCharsetDoesNotInventOne() =
        runBlocking {
            for (status in listOf(200, 201)) {
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(status)
                        .addHeader("Content-Type", "application/xhtml+xml")
                        .body("<html/>")
                        .build(),
                )

                val result = success(HtmlFetcher(client()).fetch(originalUrl))

                assertArrayEquals("<html/>".toByteArray(), result.body)
                assertNull(result.charsetName)
            }
        }

    @Test
    fun rejectedUrlsNeverCreateAnHttpCall() =
        runBlocking {
            val probe = CallProbe()
            val fetcher = HtmlFetcher(client(probe), timeoutMillis = 1_000)
            val cases = listOf(
                "https://user@ridibooks.com/books/1" to HtmlFetchFailureReason.INVALID_URL,
                "https://example.com/book" to HtmlFetchFailureReason.UNSUPPORTED_URL,
                "https://ridibooks.com:8443/books/1" to HtmlFetchFailureReason.UNSUPPORTED_URL,
            )
            for ((url, reason) in cases) {
                val result = failure(fetcher.fetch(url), reason)
                assertEquals(url, result.originalUrl)
                assertNull(result.httpStatusCode)
            }
            assertNull(probe.call)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun dnsFailureEndsWithoutAnHttpStatusOrRetry() =
        runBlocking {
            val probe = CallProbe()
            val lookups = AtomicInteger()
            val client = client(probe) {
                dns {
                    lookups.incrementAndGet()
                    throw UnknownHostException("Synthetic DNS failure")
                }
            }

            val result = failure(HtmlFetcher(client).fetch(originalUrl), HtmlFetchFailureReason.NETWORK_ERROR)

            assertEquals(originalUrl, result.originalUrl)
            assertNull(result.httpStatusCode)
            assertCallFinished(client, probe)
            assertTrue(probe.failure is UnknownHostException)
            assertEquals(1, lookups.get())
            assertEquals(0, server.requestCount)
        }

    @Test
    fun untrustedServerCertificateEndsWithoutAnHttpStatusOrRetry() =
        runBlocking {
            val probe = CallProbe()
            val unrelatedTrust = HandshakeCertificates
                .Builder()
                .addTrustedCertificate(HeldCertificate.Builder().build().certificate)
                .build()
            val client = client(probe) {
                sslSocketFactory(unrelatedTrust.sslSocketFactory(), unrelatedTrust.trustManager)
            }

            val result = failure(HtmlFetcher(client).fetch(originalUrl), HtmlFetchFailureReason.NETWORK_ERROR)

            assertEquals(originalUrl, result.originalUrl)
            assertNull(result.httpStatusCode)
            assertCallFinished(client, probe)
            assertTrue("Expected a certificate handshake failure, received ${probe.failure}", probe.failure is SSLHandshakeException)
            assertEquals(1, probe.secureConnectStarts.get())
            assertEquals(0, server.requestCount)
        }

    @Test
    fun httpFailuresStopAfterOneRequestIncludingRetryAfterZero() =
        runBlocking {
            val cases = listOf(
                300 to HtmlFetchFailureReason.HTTP_ERROR,
                304 to HtmlFetchFailureReason.HTTP_ERROR,
                305 to HtmlFetchFailureReason.HTTP_ERROR,
                401 to HtmlFetchFailureReason.AUTHENTICATION_REQUIRED,
                403 to HtmlFetchFailureReason.ACCESS_DENIED,
                429 to HtmlFetchFailureReason.RATE_LIMITED,
                404 to HtmlFetchFailureReason.HTTP_ERROR,
                500 to HtmlFetchFailureReason.SERVER_ERROR,
                502 to HtmlFetchFailureReason.SERVER_ERROR,
                503 to HtmlFetchFailureReason.SERVER_ERROR,
                504 to HtmlFetchFailureReason.SERVER_ERROR,
                421 to HtmlFetchFailureReason.HTTP_ERROR,
                408 to HtmlFetchFailureReason.HTTP_ERROR,
            )
            for ((index, case) in cases.withIndex()) {
                val (status, reason) = case
                val probe = CallProbe()
                val client = client(probe)
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(status)
                        .addHeader("Content-Type", "text/html")
                        .addHeader("Location", server.url("/must-not-follow"))
                        .addHeader("Retry-After", "0")
                        .body(if (status == 304) "" else "<html>unavailable</html>")
                        .build(),
                )

                val result = failure(HtmlFetcher(client, timeoutMillis = 2_000).fetch(originalUrl), reason)

                assertEquals(originalUrl, result.originalUrl)
                assertEquals(status, result.httpStatusCode)
                assertSettled(client, probe)
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                assertEquals("HTTP $status must not trigger another request", index + 1, server.requestCount)
            }
        }

    @Test
    fun missingOrNonHtmlTypesCloseTheResponse() =
        runBlocking {
            val responses = listOf(
                MockResponse.Builder().body("<html/>").build(),
                htmlResponse("{}", "application/json"),
                htmlResponse("<html/>", "text/plain"),
            )
            for ((index, response) in responses.withIndex()) {
                val probe = CallProbe()
                val client = client(probe)
                server.enqueue(response)

                val actual = HtmlFetcher(client).fetch(originalUrl)
                assertTrue("Expected rejection for headers ${response.headers}", actual is HtmlFetchResult.Failure)
                val result = failure(actual, HtmlFetchFailureReason.NON_HTML_RESPONSE)

                assertEquals(originalUrl, result.originalUrl)
                assertEquals(200, result.httpStatusCode)
                assertSettled(client, probe)
                assertEquals(index + 1, server.requestCount)
            }
        }

    @Test
    fun unsupportedAndCombinedContentEncodingsAreRejectedBeforeTransparentGzipCanHideThem() =
        runBlocking {
            val cases = listOf(
                listOf("br"),
                listOf("br", "identity"),
                listOf("br", "gzip"),
                listOf("gzip", "gzip"),
                listOf("gzip", "identity"),
                listOf("identity", "identity"),
                listOf("br, gzip"),
                listOf("gzip, gzip"),
            )
            val compressed = gzip("<html>synthetic</html>".toByteArray())
            for ((index, encodings) in cases.withIndex()) {
                val probe = CallProbe()
                val client = client(probe)
                val response = MockResponse.Builder().addHeader("Content-Type", "text/html")
                for (encoding in encodings) response.addHeader("Content-Encoding", encoding)
                server.enqueue(response.body(Buffer().write(compressed)).build())

                val result = failure(
                    HtmlFetcher(client).fetch(originalUrl),
                    HtmlFetchFailureReason.UNSUPPORTED_CONTENT_ENCODING,
                    context = "Content-Encoding headers: $encodings",
                )

                assertEquals(originalUrl, result.originalUrl)
                assertEquals(200, result.httpStatusCode)
                assertSettled(client, probe)
                assertEquals(encodings.toString(), index + 1, server.requestCount)
            }
        }

    @Test
    fun partialAndEmptyResponsesHaveDistinctFailuresAndReleaseTheirConnections() =
        runBlocking {
            val cases = listOf(
                MockResponse
                    .Builder()
                    .code(206)
                    .addHeader("Content-Type", "text/html")
                    .addHeader("Content-Range", "bytes 0-5/100")
                    .body("<html>")
                    .build() to HtmlFetchFailureReason.HTTP_ERROR,
                MockResponse.Builder().code(204).build() to HtmlFetchFailureReason.EMPTY_RESPONSE,
                MockResponse.Builder().code(205).build() to HtmlFetchFailureReason.EMPTY_RESPONSE,
                htmlResponse("") to HtmlFetchFailureReason.EMPTY_RESPONSE,
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html")
                    .chunkedBody(Buffer(), maxChunkSize = 8_192)
                    .build() to HtmlFetchFailureReason.EMPTY_RESPONSE,
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html")
                    .addHeader("Content-Encoding", "gzip")
                    .body(Buffer().write(gzip(byteArrayOf())))
                    .build() to HtmlFetchFailureReason.EMPTY_RESPONSE,
                MockResponse
                    .Builder()
                    .code(201)
                    .addHeader("Content-Type", "text/html")
                    .body("")
                    .build() to HtmlFetchFailureReason.EMPTY_RESPONSE,
            )
            for ((index, case) in cases.withIndex()) {
                val (response, reason) = case
                val probe = CallProbe()
                val client = client(probe)
                server.enqueue(response)

                val result = failure(
                    HtmlFetcher(client).fetch(originalUrl),
                    reason,
                    context = "Response $index: HTTP ${response.code}, ${response.headers}",
                )

                assertEquals(originalUrl, result.originalUrl)
                assertEquals(response.code, result.httpStatusCode)
                assertSettled(client, probe)
                assertEquals(index + 1, server.requestCount)
            }
        }

    @Test
    fun redirectAndErrorStatusesTakePriorityOverTheirUnsupportedOrMalformedEncodedBodies() =
        runBlocking {
            val cases = listOf(
                401 to HtmlFetchFailureReason.AUTHENTICATION_REQUIRED,
                403 to HtmlFetchFailureReason.ACCESS_DENIED,
                429 to HtmlFetchFailureReason.RATE_LIMITED,
                500 to HtmlFetchFailureReason.SERVER_ERROR,
                502 to HtmlFetchFailureReason.SERVER_ERROR,
                503 to HtmlFetchFailureReason.SERVER_ERROR,
                504 to HtmlFetchFailureReason.SERVER_ERROR,
            )
            var expectedRequests = 0
            for ((status, reason) in cases) {
                for (encoding in listOf("gzip", "br")) {
                    val probes = CopyOnWriteArrayList<CallProbe>()
                    val client = client { eventListenerFactory { CallProbe().also(probes::add) } }
                    server.enqueue(
                        MockResponse
                            .Builder()
                            .code(302)
                            .addHeader("Location", "https://series.naver.com/comic/detail.series?productNo=1")
                            .addHeader("Content-Encoding", encoding)
                            .body("not a valid encoded body")
                            .build(),
                    )
                    server.enqueue(
                        MockResponse
                            .Builder()
                            .code(status)
                            .addHeader("Content-Type", "text/html")
                            .addHeader("Content-Encoding", encoding)
                            .addHeader("Retry-After", "0")
                            .body("not a valid encoded body")
                            .build(),
                    )

                    val result = failure(
                        HtmlFetcher(client).fetch(originalUrl),
                        reason,
                        context = "HTTP $status with Content-Encoding: $encoding",
                    )

                    assertEquals(originalUrl, result.originalUrl)
                    assertEquals(status, result.httpStatusCode)
                    assertEquals(2, probes.size)
                    for (probe in probes) {
                        assertTrue(probe.finished.await(3, TimeUnit.SECONDS))
                        assertTrue(probe.released.await(3, TimeUnit.SECONDS))
                    }
                    repeat(2) { assertNotNull(server.takeRequest(3, TimeUnit.SECONDS)) }
                    expectedRequests += 2
                    assertEquals("HTTP $status with $encoding must not retry", expectedRequests, server.requestCount)
                }
            }
        }

    @Test
    fun successfulHttpLoginHomeAndCaptchaPagesRemainRawHtmlForTheLaterParser() =
        runBlocking {
            val pages = listOf(
                "<html><title>Login</title><form><input type='password'></form></html>",
                "<html><title>Home</title><main>Welcome to the platform</main></html>",
                "<html><title>CAPTCHA</title><p>Verify that you are human</p></html>",
            )
            for ((index, page) in pages.withIndex()) {
                val probe = CallProbe()
                val client = client(probe)
                server.enqueue(
                    MockResponse
                        .Builder()
                        .addHeader("Content-Type", "text/html")
                        .apply { if (index == 1) addHeader("Content-Encoding", "identity") }
                        .body(page)
                        .build(),
                )

                val result = success(HtmlFetcher(client).fetch(originalUrl))

                assertEquals(originalUrl, result.originalUrl)
                assertEquals(originalUrl, result.finalUrl)
                assertArrayEquals(page.toByteArray(), result.body)
                assertSettled(client, probe)
                assertEquals(index + 1, server.requestCount)
            }
        }

    @Test
    fun oversizedContentLengthIsRejectedWithoutWaitingForTheStalledBody() =
        runBlocking {
            val probe = CallProbe()
            val client = client(probe)
            server.enqueue(
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html")
                    .body("unread")
                    .setHeader("Content-Length", MAX_HTML_BYTES.toLong() + 1)
                    .onResponseBody(SocketEffect.Stall)
                    .build(),
            )

            val result = failure(
                HtmlFetcher(client, timeoutMillis = 1_000).fetch(originalUrl),
                HtmlFetchFailureReason.RESPONSE_TOO_LARGE,
            )

            assertEquals(originalUrl, result.originalUrl)
            assertEquals(200, result.httpStatusCode)
            assertTrue(checkNotNull(probe.call).isCanceled())
            assertSettled(client, probe)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun chunkedBodiesAcceptTheExactByteLimitAndRejectOneExtraByte() =
        runBlocking {
            for (size in listOf(MAX_HTML_BYTES, MAX_HTML_BYTES + 1)) {
                val bytes = ByteArray(size) { 'a'.code.toByte() }
                val probe = CallProbe()
                val client = client(probe)
                server.enqueue(
                    MockResponse
                        .Builder()
                        .addHeader("Content-Type", "text/html")
                        .chunkedBody(Buffer().write(bytes), maxChunkSize = 8_192)
                        .build(),
                )

                val result = HtmlFetcher(client).fetch(originalUrl)

                if (size == MAX_HTML_BYTES) {
                    assertArrayEquals(bytes, success(result).body)
                } else {
                    failure(result, HtmlFetchFailureReason.RESPONSE_TOO_LARGE)
                }
                assertSettled(client, probe)
            }
        }

    @Test
    fun gzipIsDecodedAndLimitedByExpandedBytesRatherThanContentLength() =
        runBlocking {
            for (size in listOf(128, MAX_HTML_BYTES + 1)) {
                val bytes = ByteArray(size) { 'a'.code.toByte() }
                val compressed = gzip(bytes)
                assertTrue(compressed.size < MAX_HTML_BYTES)
                val probe = CallProbe()
                val client = client(probe)
                server.enqueue(
                    MockResponse
                        .Builder()
                        .addHeader("Content-Type", "text/html")
                        .addHeader("Content-Encoding", "gzip")
                        .body(Buffer().write(compressed))
                        .build(),
                )

                val result = HtmlFetcher(client).fetch(originalUrl)

                if (size <= MAX_HTML_BYTES) {
                    assertArrayEquals(bytes, success(result).body)
                } else {
                    failure(result, HtmlFetchFailureReason.RESPONSE_TOO_LARGE)
                }
                assertSettled(client, probe)
            }
        }

    @Test
    fun malformedGzipAndMidBodyDisconnectAreNetworkFailuresWithoutRetry() =
        runBlocking {
            val responses = listOf(
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html")
                    .addHeader("Content-Encoding", "gzip")
                    .body("not gzip data")
                    .build(),
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html")
                    .body("x".repeat(65_536))
                    .onResponseBody(SocketEffect.CloseSocket())
                    .build(),
            )
            for ((index, response) in responses.withIndex()) {
                val probe = CallProbe()
                val client = client(probe)
                server.enqueue(response)

                val actual = HtmlFetcher(client, timeoutMillis = 2_000).fetch(originalUrl)
                assertTrue("Expected failure for response $index with headers ${response.headers}", actual is HtmlFetchResult.Failure)
                failure(actual, HtmlFetchFailureReason.NETWORK_ERROR)

                assertSettled(client, probe)
                assertEquals(index + 1, server.requestCount)
            }
        }

    @Test
    fun aStalledBodyReachesTheReadTimeoutAndReleasesItsConnection() =
        runBlocking {
            val probe = CallProbe()
            val client = client(probe) { readTimeout(200, TimeUnit.MILLISECONDS) }
            server.enqueue(stalledResponse(duringBody = true))

            failure(HtmlFetcher(client, timeoutMillis = 3_000).fetch(originalUrl), HtmlFetchFailureReason.TIMEOUT)

            assertTrue(probe.bodyStarted.await(3, TimeUnit.SECONDS))
            assertSettled(client, probe)
        }

    @Test
    fun ongoingShortReadsStillStopAtTheOverallDeadline() =
        runBlocking {
            val probe = CallProbe()
            val client = client(probe) { readTimeout(2, TimeUnit.SECONDS) }
            server.enqueue(
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html")
                    .body("x".repeat(100))
                    .throttleBody(1, 50, TimeUnit.MILLISECONDS)
                    .build(),
            )

            failure(HtmlFetcher(client, timeoutMillis = 500).fetch(originalUrl), HtmlFetchFailureReason.TIMEOUT)

            assertTrue(probe.bodyStarted.await(3, TimeUnit.SECONDS))
            assertTrue(checkNotNull(probe.call).isCanceled())
            assertSettled(client, probe)
        }

    @Test
    fun queuedRequestTimesOutAndIsNeverSentWhenTheDispatcherResumes() =
        runBlocking {
            val probes = CopyOnWriteArrayList<CallProbe>()
            val dispatcher = Dispatcher().apply {
                maxRequests = 1
                maxRequestsPerHost = 1
            }
            val client = client {
                dispatcher(dispatcher)
                eventListenerFactory { CallProbe().also(probes::add) }
            }
            val idle = CountDownLatch(1)
            dispatcher.idleCallback = Runnable {
                if (dispatcher.runningCallsCount() == 0 && dispatcher.queuedCallsCount() == 0) idle.countDown()
            }
            server.enqueue(stalledResponse(duringBody = true))
            val blocker = async(Dispatchers.Default) { HtmlFetcher(client).fetch(originalUrl) }
            var queuedJob: Job? = null
            try {
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                assertTrue(probes.single().bodyStarted.await(3, TimeUnit.SECONDS))
                val queuedUrl = "https://ridibooks.com/books/queued"
                val pending = async(start = CoroutineStart.UNDISPATCHED) {
                    HtmlFetcher(client, timeoutMillis = 500).fetch(queuedUrl)
                }
                queuedJob = pending
                assertEquals(2, probes.size)
                assertTrue(probes[1].queueStarted.await(3, TimeUnit.SECONDS))
                assertEquals(1, dispatcher.queuedCallsCount())

                val result = failure(withTimeout(3_000) { pending.await() }, HtmlFetchFailureReason.TIMEOUT)

                assertEquals(queuedUrl, result.originalUrl)
                assertNull(result.httpStatusCode)
                assertTrue(checkNotNull(probes[1].call).isCanceled())
                assertEquals(1, server.requestCount)
            } finally {
                queuedJob?.cancel()
                blocker.cancelAndJoin()
            }

            assertTrue(probes[1].queueEnded.await(3, TimeUnit.SECONDS))
            for (probe in probes) assertTrue(probe.finished.await(3, TimeUnit.SECONDS))
            assertTrue(probes[0].released.await(3, TimeUnit.SECONDS))
            assertTrue(idle.await(3, TimeUnit.SECONDS))
            assertEquals(0, dispatcher.runningCallsCount())
            assertEquals(0, dispatcher.queuedCallsCount())
            assertEquals(1, server.requestCount)
        }

    @Test
    fun cancellationBeforeHeadersAndDuringBodyCancelsTheRealCallAndEndsItsWork() =
        runBlocking {
            for (duringBody in listOf(false, true)) {
                val probe = CallProbe()
                val client = client(probe)
                server.enqueue(stalledResponse(duringBody))
                val pending = async(Dispatchers.Default) { HtmlFetcher(client).fetch(originalUrl) }
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                if (duringBody) assertTrue(probe.bodyStarted.await(3, TimeUnit.SECONDS))
                assertFalse(checkNotNull(probe.call).isCanceled())

                withTimeout(3_000) { pending.cancelAndJoin() }

                assertTrue(pending.isCancelled)
                assertTrue(checkNotNull(probe.call).isCanceled())
                assertTrue(probe.cancelled.await(3, TimeUnit.SECONDS))
                assertSettled(client, probe)
            }
        }

    @Test
    fun callerTimeoutPropagatesCancellationInsteadOfReturningAFetchFailure() =
        runBlocking {
            val probe = CallProbe()
            val client = client(probe)
            server.enqueue(stalledResponse(duringBody = false))

            val thrown = runCatching {
                withTimeout(500) { HtmlFetcher(client, timeoutMillis = 5_000).fetch(originalUrl) }
            }.exceptionOrNull()

            assertTrue("Expected caller cancellation, received $thrown", thrown is TimeoutCancellationException)
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            assertTrue(checkNotNull(probe.call).isCanceled())
            assertSettled(client, probe)
        }

    @Test
    fun fiveRedirectsResolveRelativeQueriesAndSupportedHostsWithoutChangingTheOriginalUrl() =
        runBlocking {
            val redirects = listOf(
                301 to "../catalog/item?keep=A%2fb+Z",
                302 to "?edition=2&keep=b%2Fc+Y&empty=",
                303 to "//series.naver.com/comic/detail.series?productNo=1&keep=a%2Fb+Z",
                307 to "HTTPS://PAGE.KAKAO.COM:443/content/52742170?from=shared",
                308 to "/content/52742171?edition=2#detail",
            )
            for ((status, location) in redirects) server.enqueue(redirectResponse(location, status))
            server.enqueue(htmlResponse("<html>final</html>"))

            val result = success(HtmlFetcher(client()).fetch(originalUrl))

            assertEquals(originalUrl, result.originalUrl)
            assertEquals("https://page.kakao.com/content/52742171?edition=2#detail", result.finalUrl)
            assertArrayEquals("<html>final</html>".toByteArray(), result.body)
            val expectedTargets = listOf(
                "/books/1?keep=a%2Fb+Z&empty=",
                "/catalog/item?keep=A%2fb+Z",
                "/catalog/item?edition=2&keep=b%2Fc+Y&empty=",
                "/comic/detail.series?productNo=1&keep=a%2Fb+Z",
                "/content/52742170?from=shared",
                "/content/52742171?edition=2",
            )
            for (target in expectedTargets) {
                val request = checkNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                assertEquals(target, request.target)
                assertEquals("GET", request.method)
                assertEquals("text/html, application/xhtml+xml", request.headers["Accept"])
            }
            assertEquals(6, server.requestCount)
        }

    @Test
    fun missingAmbiguousOrMalformedLocationsStopBeforeAnotherRequest() =
        runBlocking {
            val locations = listOf(
                emptyList(),
                listOf(""),
                listOf(" "),
                listOf("/next", "/other"),
                listOf("/next", "/next"),
                listOf("https:///books/2"),
                listOf("https://ridibooks.com/books/with space"),
                listOf("https://ridibooks.com/books/with\u0001control"),
                listOf("https://ridibooks.com/books/%zz"),
                listOf("https://ridibooks.com\\@example.com/books/2"),
                listOf("///ridibooks.com/books/2"),
                listOf("file:///books/2"),
                listOf("https://reader@ridibooks.com/books/2"),
                listOf("https://@ridibooks.com/books/2"),
                listOf("//@ridibooks.com/books/2"),
                listOf("https://%72idibooks.com/books/2"),
            )
            for ((index, headers) in locations.withIndex()) {
                val response = MockResponse.Builder().code(302)
                for (location in headers) response.addHeaderLenient("Location", location)
                server.enqueue(response.build())

                val result = failure(
                    HtmlFetcher(client(), timeoutMillis = 2_000).fetch(originalUrl),
                    HtmlFetchFailureReason.REDIRECT_FAILED,
                    context = "Location headers: $headers",
                )

                assertEquals("Location headers: $headers", originalUrl, result.originalUrl)
                assertEquals(302, result.httpStatusCode)
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                assertEquals("Location headers: $headers", index + 1, server.requestCount)
            }
        }

    @Test
    fun unsupportedRedirectHostsAndPortsCannotSendASecondRequest() =
        runBlocking {
            val locations = listOf(
                "https://example.com/books/2",
                "https://ridibooks.com.example.com/books/2",
                "https://example.com/ridibooks.com/books/2",
                "https://localhost/books/2",
                "https://127.0.0.1/books/2",
                "https://ridibooks.com:8443/books/2",
                "//page.kakao.com.example.com/content/1",
            )
            for ((index, location) in locations.withIndex()) {
                server.enqueue(redirectResponse(location))

                val result = failure(
                    HtmlFetcher(client(), timeoutMillis = 2_000).fetch(originalUrl),
                    HtmlFetchFailureReason.UNSUPPORTED_URL,
                    context = "Location: $location",
                )

                assertEquals(originalUrl, result.originalUrl)
                assertEquals(302, result.httpStatusCode)
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                assertEquals(location, index + 1, server.requestCount)
            }
        }

    @Test
    fun fragmentNormalizedAndTwoNodeLoopsStopWithoutRequestingAVisitedUrlAgain() =
        runBlocking {
            val loops = listOf(
                listOf("#another"),
                listOf("HTTPS://RIDIBOOKS.COM:443/books/./1?keep=a%2Fb+Z&empty=#another"),
                listOf("/other", originalUrl),
            )
            var expectedRequests = 0
            for (locations in loops) {
                for (location in locations) server.enqueue(redirectResponse(location))

                val result = failure(
                    HtmlFetcher(client(), timeoutMillis = 2_000).fetch(originalUrl),
                    HtmlFetchFailureReason.REDIRECT_FAILED,
                    context = "Redirect chain: $locations",
                )

                assertEquals(originalUrl, result.originalUrl)
                repeat(locations.size) { assertNotNull(server.takeRequest(3, TimeUnit.SECONDS)) }
                expectedRequests += locations.size
                assertEquals(locations.toString(), expectedRequests, server.requestCount)
            }
        }

    @Test
    fun sixthRedirectIsRejectedBeforeSendingASeventhRequest() =
        runBlocking {
            repeat(6) { server.enqueue(redirectResponse("/step/${it + 1}")) }

            val result = failure(
                HtmlFetcher(client()).fetch(originalUrl),
                HtmlFetchFailureReason.TOO_MANY_REDIRECTS,
            )

            assertEquals(originalUrl, result.originalUrl)
            assertEquals(302, result.httpStatusCode)
            repeat(6) { assertNotNull(server.takeRequest(3, TimeUnit.SECONDS)) }
            assertEquals(6, server.requestCount)
        }

    @Test
    fun redirectsShareOneDeadlineEvenWhenEachHopIsWithinItsReadTimeout() =
        runBlocking {
            val probes = CopyOnWriteArrayList<CallProbe>()
            val client = client {
                readTimeout(2, TimeUnit.SECONDS)
                eventListenerFactory { CallProbe().also(probes::add) }
            }
            for (step in 1..3) {
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(if (step < 3) 302 else 200)
                        .addHeader("Location", "/step/$step")
                        .addHeader("Content-Type", "text/html")
                        .headersDelay(600, TimeUnit.MILLISECONDS)
                        .body("<html>final</html>")
                        .build(),
                )
            }

            val result = failure(
                HtmlFetcher(client, timeoutMillis = 1_500).fetch(originalUrl),
                HtmlFetchFailureReason.TIMEOUT,
            )

            assertEquals(originalUrl, result.originalUrl)
            assertTrue("The deadline must cover multiple hops", server.requestCount in 2..3)
            assertTrue(checkNotNull(probes.last().call).isCanceled())
            for (probe in probes) {
                assertTrue(probe.finished.await(3, TimeUnit.SECONDS))
                assertTrue(probe.released.await(3, TimeUnit.SECONDS))
            }
        }

    @Test
    fun redirectBodyIsIgnoredAndCancellationInTheNextHopReleasesEveryCall() =
        runBlocking {
            val probes = CopyOnWriteArrayList<CallProbe>()
            val client = client { eventListenerFactory { CallProbe().also(probes::add) } }
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(302)
                    .addHeader("Location", "/middle")
                    .body("x".repeat(65_536))
                    .onResponseBody(SocketEffect.Stall)
                    .build(),
            )
            server.enqueue(stalledResponse(duringBody = true))
            val pending = async(Dispatchers.Default) { HtmlFetcher(client).fetch(originalUrl) }
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            assertEquals("/middle", checkNotNull(server.takeRequest(3, TimeUnit.SECONDS)).target)
            assertEquals(2, probes.size)
            assertTrue(probes.last().bodyStarted.await(3, TimeUnit.SECONDS))
            val idle = CountDownLatch(1)
            client.dispatcher.idleCallback = Runnable { idle.countDown() }

            withTimeout(3_000) { pending.cancelAndJoin() }

            assertTrue(pending.isCancelled)
            for (probe in probes) {
                assertTrue(checkNotNull(probe.call).isCanceled())
                assertTrue(probe.cancelled.await(3, TimeUnit.SECONDS))
                assertTrue(probe.finished.await(3, TimeUnit.SECONDS))
                assertTrue(probe.released.await(3, TimeUnit.SECONDS))
            }
            assertTrue(idle.await(3, TimeUnit.SECONDS))
            assertEquals(0, client.dispatcher.runningCallsCount())
            assertEquals(0, client.dispatcher.queuedCallsCount())
            assertEquals(2, server.requestCount)
        }

    @Test
    fun finalHtmlDoesNotFollowMarkupAndStillEnforcesTheBodyLimitAfterRedirects() =
        runBlocking {
            val markup = "<html><meta http-equiv='refresh' content='0;url=https://ridibooks.com/next'>" +
                "<script>location.href='https://series.naver.com/next'</script></html>"
            server.enqueue(redirectResponse("/final"))
            server.enqueue(htmlResponse(markup))

            val result = success(HtmlFetcher(client()).fetch(originalUrl))

            assertEquals(originalUrl, result.originalUrl)
            assertEquals("https://ridibooks.com/final", result.finalUrl)
            assertArrayEquals(markup.toByteArray(), result.body)
            repeat(2) { assertNotNull(server.takeRequest(3, TimeUnit.SECONDS)) }
            assertEquals(2, server.requestCount)

            server.enqueue(redirectResponse("/oversized"))
            server.enqueue(
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html")
                    .chunkedBody(Buffer().write(ByteArray(MAX_HTML_BYTES + 1)), 8_192)
                    .build(),
            )

            val oversized = failure(HtmlFetcher(client()).fetch(originalUrl), HtmlFetchFailureReason.RESPONSE_TOO_LARGE)

            assertEquals(originalUrl, oversized.originalUrl)
            repeat(2) { assertNotNull(server.takeRequest(3, TimeUnit.SECONDS)) }
            assertEquals(4, server.requestCount)
        }

    private fun client(
        probe: CallProbe? = null,
        configure: OkHttpClient.Builder.() -> Unit = {},
    ): OkHttpClient {
        val destination = server.url("/")
        return createMetadataHttpClient()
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
            }.apply {
                if (probe != null) {
                    eventListener(probe)
                }
                configure()
            }.build()
            .also { client ->
                clients += client
                if (probe != null) client.dispatcher.idleCallback = Runnable { probe.idle.countDown() }
            }
    }

    private fun htmlResponse(
        body: String,
        contentType: String = "text/html",
    ): MockResponse =
        MockResponse
            .Builder()
            .addHeader("Content-Type", contentType)
            .body(body)
            .build()

    private fun redirectResponse(
        location: String,
        status: Int = 302,
    ): MockResponse =
        MockResponse
            .Builder()
            .code(status)
            .addHeader("Location", location)
            .build()

    private fun stalledResponse(duringBody: Boolean): MockResponse =
        MockResponse
            .Builder()
            .addHeader("Content-Type", "text/html")
            .body("x".repeat(65_536))
            .apply {
                if (duringBody) onResponseBody(SocketEffect.Stall) else onResponseStart(SocketEffect.Stall)
            }.build()

    private fun success(result: HtmlFetchResult): HtmlFetchResult.Success {
        assertTrue("Expected HTML success, received $result", result is HtmlFetchResult.Success)
        return result as HtmlFetchResult.Success
    }

    private fun failure(
        result: HtmlFetchResult,
        reason: HtmlFetchFailureReason,
        context: String = "",
    ): HtmlFetchResult.Failure {
        assertTrue("$context Expected $reason, received $result", result is HtmlFetchResult.Failure)
        return (result as HtmlFetchResult.Failure).also { assertEquals(context, reason, it.reason) }
    }

    private fun assertSettled(
        client: OkHttpClient,
        probe: CallProbe,
    ) {
        assertCallFinished(client, probe)
        assertTrue("HTTP connection was not released", probe.released.await(3, TimeUnit.SECONDS))
    }

    private fun assertCallFinished(
        client: OkHttpClient,
        probe: CallProbe,
    ) {
        assertTrue("HTTP call did not finish", probe.finished.await(3, TimeUnit.SECONDS))
        assertTrue("HTTP callback did not finish", probe.idle.await(3, TimeUnit.SECONDS))
        assertEquals(0, client.dispatcher.runningCallsCount())
        assertEquals(0, client.dispatcher.queuedCallsCount())
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(bytes) }
        return output.toByteArray()
    }

    private class CallProbe : EventListener() {
        @Volatile
        var call: Call? = null

        @Volatile
        var failure: IOException? = null
        val secureConnectStarts = AtomicInteger()
        val queueStarted = CountDownLatch(1)
        val queueEnded = CountDownLatch(1)
        val bodyStarted = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val released = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val idle = CountDownLatch(1)

        override fun callStart(call: Call) {
            this.call = call
        }

        override fun dispatcherQueueStart(
            call: Call,
            dispatcher: Dispatcher,
        ) {
            queueStarted.countDown()
        }

        override fun dispatcherQueueEnd(
            call: Call,
            dispatcher: Dispatcher,
        ) {
            queueEnded.countDown()
        }

        override fun secureConnectStart(call: Call) {
            secureConnectStarts.incrementAndGet()
        }

        override fun responseBodyStart(call: Call) {
            bodyStarted.countDown()
        }

        override fun canceled(call: Call) {
            cancelled.countDown()
        }

        override fun connectionReleased(
            call: Call,
            connection: Connection,
        ) {
            released.countDown()
        }

        override fun callEnd(call: Call) {
            finished.countDown()
        }

        override fun callFailed(
            call: Call,
            ioe: IOException,
        ) {
            failure = ioe
            finished.countDown()
        }
    }
}
