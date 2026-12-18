package io.github.sekari.data.repository

import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.createAppUpdateHttpClient
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AppUpdateRepositoryImplTest {
    private val server = MockWebServer()
    private val requestedUrls = mutableListOf<String>()
    private lateinit var client: OkHttpClient
    private val manifest =
        """
        {
          "versionCode": 2,
          "versionName": "0.2.0",
          "minSdk": 26,
          "releaseDate": "2026-12-16",
          "changes": ["서재 정렬 개선"],
          "apkSizeBytes": 12345,
          "apkSha256": "${"ab".repeat(32)}"
        }
        """.trimIndent()

    @Before
    fun setUp() {
        server.start()
        val local = server.url("/")
        client = createAppUpdateHttpClient()
            .newBuilder()
            .proxy(Proxy.NO_PROXY)
            .addInterceptor { chain ->
                // 실제 리디렉션 검사를 거친 모든 요청을 로컬 테스트 서버로만 전송합니다.
                val request = chain.request()
                requestedUrls += request.url.toString()
                val url = request.url
                    .newBuilder()
                    .scheme(local.scheme)
                    .host(local.host)
                    .port(local.port)
                    .build()
                chain.proceed(request.newBuilder().url(url).build())
            }.build()
    }

    @After
    fun tearDown() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdownNow()
        server.close()
    }

    @Test
    fun followsLatestReleaseAndSignedAssetRedirects() =
        runBlocking {
            val versionPath = "/Tenboard/sekari/releases/download/v0.2.0/update.json"
            val assetPath = "/asset/123?signature=a%2Bb"
            redirect(versionPath)
            redirect("https://release-assets.githubusercontent.com$assetPath")
            server.enqueue(
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "application/octet-stream")
                    .body(manifest)
                    .build(),
            )

            val result = AppUpdateRepositoryImpl(client).fetchLatest()

            assertTrue(result is AppUpdateFetchResult.Success)
            val info = (result as AppUpdateFetchResult.Success).info
            assertEquals(2, info.versionCode)
            assertEquals(listOf("서재 정렬 개선"), info.changes)
            assertEquals(
                listOf(
                    "https://github.com/Tenboard/sekari/releases/latest/download/update.json",
                    "https://github.com$versionPath",
                    "https://release-assets.githubusercontent.com$assetPath",
                ),
                requestedUrls,
            )
            val request = checkNotNull(server.takeRequest(3.seconds.inWholeMilliseconds, TimeUnit.MILLISECONDS))
            assertEquals("GET", request.method)
        }

    @Test
    fun rejectsRedirectsOutsideReleaseHostsBeforeSendingAnotherRequest() =
        runBlocking {
            val targets = listOf(
                "http://release-assets.githubusercontent.com/asset",
                "https://release-assets.githubusercontent.com.example.org/asset",
                "https://user@release-assets.githubusercontent.com/asset",
                "https://objects.githubusercontent.com:8443/asset",
                "https://github.com/other/repo/releases/download/v0.2.0/update.json",
            )
            for (target in targets) {
                redirect(target)
                assertEquals(target, AppUpdateFetchResult.InvalidResponse, AppUpdateRepositoryImpl(client).fetchLatest())
            }
            assertEquals(targets.size, server.requestCount)
        }

    @Test
    fun stopsRedirectLoops() =
        runBlocking {
            repeat(6) { redirect("/Tenboard/sekari/releases/download/v0.2.0/update.json") }

            assertEquals(AppUpdateFetchResult.InvalidResponse, AppUpdateRepositoryImpl(client).fetchLatest())
            assertEquals(6, server.requestCount)
        }

    @Test
    fun preservesHttpErrorsIncludingMissingReleaseAndPartialResponse() =
        runBlocking {
            for (status in listOf(404, 429, 500, 206)) {
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(status)
                        .body(manifest)
                        .build(),
                )
                assertEquals(AppUpdateFetchResult.HttpError(status), AppUpdateRepositoryImpl(client).fetchLatest())
            }
        }

    @Test
    fun rejectsEmptyDamagedOrPrereleaseMetadataFromTheStableChannel() =
        runBlocking {
            for (body in listOf("", "<html>Not found</html>", "{}", manifest.replace("0.2.0", "0.2.0-beta.1"))) {
                server.enqueue(MockResponse.Builder().body(body).build())
                assertEquals(AppUpdateFetchResult.InvalidResponse, AppUpdateRepositoryImpl(client).fetchLatest())
            }
        }

    @Test
    fun rejectsMalformedUtf8InsteadOfSilentlyReplacingText() =
        runBlocking {
            val bytes = manifest.encodeToByteArray()
            bytes[bytes.indexOfFirst { it < 0 }] = 0xff.toByte()
            server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())

            assertEquals(AppUpdateFetchResult.InvalidResponse, AppUpdateRepositoryImpl(client).fetchLatest())
        }

    @Test
    fun limitsBodySizeEvenWithoutContentLength() =
        runBlocking {
            val oversized = manifest.padEnd(64 * 1024 + 1)
            server.enqueue(MockResponse.Builder().body(oversized).build())
            server.enqueue(MockResponse.Builder().chunkedBody(Buffer().writeUtf8(oversized), 8192).build())

            repeat(2) {
                assertEquals(AppUpdateFetchResult.InvalidResponse, AppUpdateRepositoryImpl(client).fetchLatest())
            }
        }

    @Test
    fun limitsDecompressedBytesAndAcceptsValidGzip() =
        runBlocking {
            for (text in listOf(manifest, manifest.padEnd(64 * 1024 + 1))) {
                val bytes = ByteArrayOutputStream()
                GZIPOutputStream(bytes).use { it.write(text.encodeToByteArray()) }
                server.enqueue(
                    MockResponse
                        .Builder()
                        .addHeader("Content-Encoding", "gzip")
                        .body(Buffer().write(bytes.toByteArray()))
                        .build(),
                )
            }

            val repository = AppUpdateRepositoryImpl(client)
            assertTrue(repository.fetchLatest() is AppUpdateFetchResult.Success)
            assertEquals(AppUpdateFetchResult.InvalidResponse, repository.fetchLatest())
        }

    @Test
    fun reportsNetworkFailure() =
        runBlocking {
            val offline = client
                .newBuilder()
                .addInterceptor { throw UnknownHostException() }
                .build()

            assertEquals(AppUpdateFetchResult.NetworkError, AppUpdateRepositoryImpl(offline).fetchLatest())
        }

    @Test
    fun reportsReadTimeout() =
        runBlocking {
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
            val impatient = client.newBuilder().readTimeout(300.milliseconds).build()

            val result = withTimeout(5.seconds) { AppUpdateRepositoryImpl(impatient).fetchLatest() }

            assertEquals(AppUpdateFetchResult.Timeout, result)
        }

    @Test
    fun cancellingTheCallerCancelsTheInFlightRequest() =
        runBlocking {
            val cancelled = CountDownLatch(1)
            val listener = object : EventListener() {
                override fun canceled(call: Call) {
                    cancelled.countDown()
                }
            }
            val observed = client.newBuilder().eventListener(listener).build()
            server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())

            val pending = async(start = CoroutineStart.UNDISPATCHED) { AppUpdateRepositoryImpl(observed).fetchLatest() }
            checkNotNull(server.takeRequest(3.seconds.inWholeMilliseconds, TimeUnit.MILLISECONDS))
            withTimeout(3.seconds) { pending.cancelAndJoin() }

            assertTrue(pending.isCancelled)
            assertEquals(0L, cancelled.count)
        }

    private fun redirect(location: String) {
        server.enqueue(
            MockResponse
                .Builder()
                .code(302)
                .addHeader("Location", location)
                .build(),
        )
    }
}
