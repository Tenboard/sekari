package io.github.sekari.data.repository

import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.data.update.WifiDownloadClient
import io.github.sekari.data.update.createAppUpdateHttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class ApkDownloadRepositoryImplTest {
    @get:Rule
    val cache = TemporaryFolder()
    private val server = MockWebServer()
    private val urls = mutableListOf<String>()
    private lateinit var client: OkHttpClient
    private lateinit var repository: ApkDownloadRepository
    private val bytes = ByteArray(120_000) { it.toByte() }
    private val info = AppUpdateInfo(
        versionCode = 2,
        versionName = "0.2.0",
        minSdk = 26,
        releaseDate = LocalDate.of(2026, 12, 17),
        changes = listOf("서재 정렬 개선"),
        apkSizeBytes = bytes.size.toLong(),
        apkSha256 = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString(),
    )
    private val partial get() = File(cache.root, "sekari.part.apk")
    private val pending get() = File(cache.root, "verified/sekari.apk")

    private fun downloads(
        http: OkHttpClient = client,
        folder: File = cache.root,
    ) = ApkDownloadRepositoryImpl(http, { folder }, { error("Unexpected Wi-Fi check") }) { _, release ->
        release.versionCode ==
            info.versionCode
    }

    @Before
    fun setUp() {
        server.start()
        val local = server.url("/")
        client = createAppUpdateHttpClient()
            .newBuilder()
            .proxy(Proxy.NO_PROXY)
            .addInterceptor { chain ->
                val request = chain.request()
                urls += request.url.toString()
                val url = request.url
                    .newBuilder()
                    .scheme(local.scheme)
                    .host(local.host)
                    .port(local.port)
                    .build()
                chain.proceed(request.newBuilder().url(url).build())
            }.build()
        repository = downloads()
    }

    @After
    fun tearDown() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        server.close()
    }

    @Test
    fun downloadsTheSelectedTagWithProgressAndPublishesOnlyAfterCompletion() =
        runBlocking {
            val target = "https://release-assets.githubusercontent.com/asset?signature=test"
            redirect(target)
            server.enqueue(
                MockResponse
                    .Builder()
                    .chunkedBody(Buffer().write(bytes), 8192)
                    .throttleBody(24_000, 50.milliseconds.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                    .build(),
            )
            val events = repository.download(info).toList()
            assertEquals(listOf("https://github.com/Tenboard/sekari/releases/download/v0.2.0/sekari.apk", target), urls)
            val progress = events.filterIsInstance<ApkDownloadState.Downloading>().map { it.receivedBytes }
            assertTrue(progress.isNotEmpty())
            assertTrue(progress.zipWithNext().all { (a, b) -> a < b })
            assertTrue(progress.all { it in 1..info.apkSizeBytes })
            assertEquals(ApkDownloadState.ReadyToInstall, events.last())
            assertEquals(pending, repository.verifiedApk(info))
            assertArrayEquals(bytes, pending.readBytes())
            assertFalse(partial.exists())
        }

    @Test
    fun wifiOnlyWaitsForWifiClearsPartialOnLossAndRestartsWhenWifiReturns() =
        runBlocking {
            val wifi = MutableStateFlow<WifiDownloadClient?>(null)
            val downloads = ApkDownloadRepositoryImpl(client, { cache.root }, { wifi }) { _, _ -> true }
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(Buffer().write(bytes))
                    .throttleBody(8192, 4.seconds.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                    .build(),
            )
            server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
            val events = Channel<ApkDownloadState>(Channel.UNLIMITED)
            val job = launch {
                downloads.download(info, wifiOnly = true).collect { events.send(it) }
            }
            withTimeout(5.seconds) {
                assertEquals(ApkDownloadState.WaitingForWifi, events.receive())
                assertEquals(0, server.requestCount)
                wifi.value = WifiDownloadClient(client) { true }
                do {
                    val status = events.receive() as ApkDownloadState.Downloading
                } while (status.receivedBytes == 0L)
                assertTrue(partial.exists())
                wifi.value = null
                while (events.receive() != ApkDownloadState.WaitingForWifi) {
                    // 연결을 끊기 전에 이미 기록한 진행률을 건너뜁니다.
                }
                assertFalse(partial.exists())
                assertFalse(pending.exists())
                assertEquals(1, server.requestCount)
                wifi.value = WifiDownloadClient(client) { true }
                job.join()
            }
            assertEquals(2, server.requestCount)
            assertArrayEquals(bytes, pending.readBytes())
            assertFalse(partial.exists())
        }

    @Test
    fun wifiOnlyRestartsWhenTheSocketFailsBeforeTheLossCallback() =
        runBlocking {
            val interrupted = CompletableDeferred<Unit>()
            val disconnected = client
                .newBuilder()
                .addInterceptor {
                    interrupted.complete(Unit)
                    throw IOException("Wi-Fi disconnected")
                }.build()
            val wifi = MutableStateFlow<WifiDownloadClient?>(WifiDownloadClient(disconnected) { true })
            val downloads = ApkDownloadRepositoryImpl(client, { cache.root }, { wifi }) { _, _ -> true }
            server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
            val events = Channel<ApkDownloadState>(Channel.UNLIMITED)
            val job = launch {
                downloads.download(info, wifiOnly = true).collect { events.send(it) }
            }
            withTimeout(5.seconds) {
                assertEquals(ApkDownloadState.Downloading(0), events.receive())
                interrupted.await()
                delay(100.milliseconds)
                wifi.value = null
                assertEquals(ApkDownloadState.WaitingForWifi, events.receive())
                assertEquals(0, server.requestCount)
                wifi.value = WifiDownloadClient(client) { true }
                job.join()
            }
            assertEquals(1, server.requestCount)
            assertArrayEquals(bytes, pending.readBytes())
            assertEquals(0, wifi.subscriptionCount.value)
        }

    @Test
    fun wifiOnlyDiscardsATruncatedBodyAndWaitsWhenTheNetworkIsNoLongerCurrent() =
        runBlocking {
            val wifi = MutableStateFlow(WifiDownloadClient(client) { false })
            val downloads = ApkDownloadRepositoryImpl(client, { cache.root }, { wifi }) { _, _ -> true }
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(Buffer().write(bytes, 0, 8192))
                    .setHeader("Content-Length", bytes.size)
                    .onResponseEnd(SocketEffect.CloseSocket())
                    .build(),
            )
            server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
            val states = mutableListOf<ApkDownloadState>()
            withTimeout(5.seconds) {
                downloads.download(info, wifiOnly = true).collect { state ->
                    states += state
                    if (state == ApkDownloadState.WaitingForWifi) {
                        assertEquals(1, server.requestCount)
                        assertFalse(partial.exists())
                        assertFalse(pending.exists())
                        wifi.value = WifiDownloadClient(client) { true }
                    }
                }
            }
            assertTrue(ApkDownloadState.WaitingForWifi in states)
            assertEquals(ApkDownloadState.ReadyToInstall, states.last())
            assertEquals(2, server.requestCount)
            assertArrayEquals(bytes, pending.readBytes())
        }

    @Test
    fun cancellingAfterASocketErrorStopsMonitoringAndPreventsRestart() =
        runBlocking {
            val interrupted = CompletableDeferred<Unit>()
            val failed = client
                .newBuilder()
                .addInterceptor {
                    interrupted.complete(Unit)
                    throw IOException("Wi-Fi disconnected")
                }.build()
            val wifi = MutableStateFlow(WifiDownloadClient(failed) { true })
            val downloads = ApkDownloadRepositoryImpl(client, { cache.root }, { wifi }) { _, _ -> true }
            val states = mutableListOf<ApkDownloadState>()
            val job = launch { downloads.download(info, wifiOnly = true).toList(states) }
            withTimeout(5.seconds) {
                interrupted.await()
                delay(100.milliseconds)
                job.cancelAndJoin()
            }
            wifi.value = WifiDownloadClient(client) { true }
            assertEquals(0, wifi.subscriptionCount.value)
            assertEquals(listOf(ApkDownloadState.Downloading(0)), states)
            assertEquals(1, urls.size)
            assertFalse(partial.exists())
        }

    @Test
    fun wifiOnlyReportsNetworkErrorsWithoutRetryingOnTheSameWifi() =
        runBlocking {
            for ((error, expected) in listOf(
                UnknownHostException() to ApkDownloadState.Failure.NETWORK,
                SocketTimeoutException() to ApkDownloadState.Failure.TIMEOUT,
            )) {
                val failed = client.newBuilder().addInterceptor { throw error }.build()
                val wifi = MutableStateFlow(WifiDownloadClient(failed) { true })
                val downloads = ApkDownloadRepositoryImpl(client, { cache.root }, { wifi }) { _, _ -> true }
                val final = withTimeout(5.seconds) { downloads.download(info, wifiOnly = true).last() }
                assertEquals(expected, final)
                assertEquals(0, wifi.subscriptionCount.value)
            }
            assertEquals(2, urls.size)
        }

    @Test
    fun unavailableWifiMonitorNeverFallsBackToAnUnrestrictedDownload() =
        runBlocking {
            val downloads = ApkDownloadRepositoryImpl(client, { cache.root }, { flow { throw IOException() } }) { _, _ -> true }
            assertEquals(ApkDownloadState.Failure.NETWORK, downloads.download(info, wifiOnly = true).last())
            assertEquals(0, server.requestCount)
        }

    @Test
    fun wifiOnlyStopsWatchingAfterAnHttpFailure() =
        runBlocking {
            val wifi = MutableStateFlow(WifiDownloadClient(client) { error("HTTP errors are final") })
            val downloads = ApkDownloadRepositoryImpl(client, { cache.root }, { wifi }) { _, _ -> true }
            server.enqueue(MockResponse.Builder().code(404).build())
            val final = withTimeout(5.seconds) { downloads.download(info, wifiOnly = true).last() }
            assertEquals(ApkDownloadState.Failure.INVALID_RESPONSE, final)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun rejectsMismatchedHashOrPackageBeforePublishingTheApk() =
        runBlocking {
            for (release in listOf(info.copy(apkSha256 = "00".repeat(32)), info.copy(versionCode = 3))) {
                server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
                assertEquals(ApkDownloadState.Failure.VERIFICATION, repository.download(release).last())
                assertFalse(partial.exists())
                assertFalse(pending.exists())
            }
        }

    @Test
    fun rechecksMissingTruncatedAndSameSizeModifiedFilesBeforeInstallation() =
        runBlocking {
            assertEquals(null, repository.verifiedApk(info))
            for (corrupt in listOf(bytes.copyOf(1024), bytes.copyOf().also { it[0] = 1 })) {
                server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
                assertEquals(ApkDownloadState.ReadyToInstall, repository.download(info).last())
                pending.writeBytes(corrupt)
                assertEquals(null, repository.verifiedApk(info))
                assertFalse(pending.exists())
            }
        }

    @Test
    fun blocksRedirectsToOtherVersionsAndUntrustedHosts() =
        runBlocking {
            for (target in listOf(
                "https://github.com/Tenboard/sekari/releases/download/v0.3.0/sekari.apk",
                "https://github.com/Tenboard/sekari/releases/download/v0.2.0/update.json",
                "http://release-assets.githubusercontent.com/file",
                "https://example.com/sekari.apk",
            )) {
                redirect(target)
                assertEquals(ApkDownloadState.Failure.INVALID_RESPONSE, repository.download(info).last())
            }
            assertEquals(4, server.requestCount)
            assertFalse(pending.exists())
        }

    @Test
    fun rejectsHttpErrorsPartialResponsesAndTruncatedOrExcessiveBodiesWithoutReplacingThePreviousFile() =
        runBlocking {
            pending.parentFile!!.mkdirs()
            pending.writeText("previous")
            for (response in listOf(
                MockResponse.Builder().code(404).build(),
                MockResponse
                    .Builder()
                    .code(206)
                    .body(Buffer().write(bytes))
                    .build(),
                MockResponse.Builder().body("short").build(),
                MockResponse.Builder().chunkedBody(Buffer().writeUtf8("short"), 4).build(),
                MockResponse.Builder().chunkedBody(Buffer().write(bytes).writeByte(1), 8192).build(),
            )) {
                server.enqueue(response)
                assertEquals(ApkDownloadState.Failure.INVALID_RESPONSE, repository.download(info).last())
                assertEquals("previous", pending.readText())
                assertFalse(partial.exists())
            }
        }

    @Test
    fun cancelDuringBodyClosesTheCallRemovesPartialFileAndAllowsRetry() =
        runBlocking {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(Buffer().write(bytes))
                    .throttleBody(8192, 4.seconds.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                    .build(),
            )
            val started = CompletableDeferred<Unit>()
            val job = launch {
                repository.download(info).collect { state ->
                    if (state is ApkDownloadState.Downloading) started.complete(Unit)
                }
            }
            withTimeout(3.seconds) { started.await() }
            assertTrue(partial.exists())
            assertFalse(pending.exists())
            withTimeout(2.seconds) { job.cancelAndJoin() }
            assertFalse(partial.exists())
            assertFalse(pending.exists())
            server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
            assertEquals(ApkDownloadState.ReadyToInstall, repository.download(info).last())
            assertArrayEquals(bytes, pending.readBytes())
        }

    @Test
    fun reportsTimeoutAndNetworkFailureWithoutLeavingPartialData() =
        runBlocking {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(Buffer().write(bytes))
                    .onResponseBody(SocketEffect.Stall)
                    .build(),
            )
            val impatient = client.newBuilder().readTimeout(300.milliseconds).build()
            val timeout = downloads(impatient)
            assertEquals(ApkDownloadState.Failure.TIMEOUT, timeout.download(info).last())
            val offline = client.newBuilder().addInterceptor { throw UnknownHostException() }.build()
            val disconnected = downloads(offline)
            assertEquals(ApkDownloadState.Failure.NETWORK, disconnected.download(info).last())
            assertFalse(partial.exists())
            assertFalse(pending.exists())
        }

    @Test
    fun reportsUnusableStorageWithoutSendingTheRequest() =
        runBlocking {
            val unavailable = cache.newFile()
            val blocked = downloads(folder = unavailable)
            assertEquals(ApkDownloadState.Failure.STORAGE, blocked.download(info).last())
            assertEquals(0, server.requestCount)
        }

    private fun redirect(target: String) {
        server.enqueue(
            MockResponse
                .Builder()
                .code(302)
                .addHeader("Location", target)
                .build(),
        )
    }
}
