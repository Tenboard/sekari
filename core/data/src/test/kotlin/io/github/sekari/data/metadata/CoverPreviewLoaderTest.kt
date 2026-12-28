package io.github.sekari.data.metadata

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CoverPreviewLoaderTest {
    @get:Rule
    val cache = TemporaryFolder()

    private val directory get() = File(cache.root, "registration-covers")
    private val ridi = "https://img.ridicdn.net/cover/1000000002/xxlarge#1"

    @Test
    fun readsImagesFromTheThreeSupportedCdnHostsOnly() =
        runBlocking {
            LocalMetadataServer().use { server ->
                val loader = server.coverLoader(cache.root)
                val bytes = byteArrayOf(1, 2, 3)
                val allowed = listOf(
                    Triple(ridi, "image/webp", "webp"),
                    Triple("https://comicthumb-phinf.pstatic.net/001.jpg", "image/jpeg", "jpg"),
                    Triple("https://dn-img-page.kakao.com/download/resource?kid=1", "image/png", "png"),
                )
                for ((url, mime, extension) in allowed) {
                    server.image(bytes, contentType = mime)
                    val file = requireNotNull(loader.load(url))
                    assertEquals(directory, file.parentFile)
                    assertEquals(extension, file.extension)
                    assertArrayEquals(bytes, file.readBytes())
                }
                val rejected = listOf(
                    "http://img.ridicdn.net/1",
                    "https://img.ridicdn.net:8080/1",
                    "https://img.ridicdn.net.example.org/1",
                    "https://user@img.ridicdn.net/1",
                    "https://127.0.0.1/1",
                )
                for (url in rejected) {
                    assertNull(url, loader.load(url))
                }
                assertEquals(3, server.requestCount)
                assertEquals(3, directory.listFiles().orEmpty().size)
            }
        }

    @Test
    fun rejectsRedirectsAndNonImageResponses() =
        runBlocking {
            LocalMetadataServer().use { server ->
                val loader = server.coverLoader(cache.root)
                server.redirect("https://comicthumb-phinf.pstatic.net/redirected.jpg")
                assertNull(loader.load(ridi))
                assertEquals(1, server.requestCount)
                server.html("<title>로그인</title>")
                assertNull(loader.load(ridi))
                server.image(byteArrayOf())
                assertNull(loader.load(ridi))
                assertTrue(directory.listFiles().orEmpty().isEmpty())
            }
        }

    @Test
    fun enforcesActualBodySizeEvenWithoutAContentLength() =
        runBlocking {
            LocalMetadataServer().use { server ->
                val loader = server.coverLoader(cache.root)
                val limit = 5 * 1024 * 1024
                server.image(ByteArray(limit), chunked = true)
                val kept = requireNotNull(loader.load(ridi))
                assertEquals(limit.toLong(), kept.length())
                server.image(ByteArray(limit + 1), chunked = true)
                assertNull(loader.load(ridi))
                assertEquals(listOf(kept), directory.listFiles().orEmpty().toList())
            }
        }

    @Test
    fun cancellingAResponseInProgressRemovesItsPartialFile() =
        runBlocking {
            LocalMetadataServer().use { server ->
                server.enqueue(
                    MockResponse
                        .Builder()
                        .addHeader("Content-Type", "image/jpeg")
                        .body(Buffer().write(ByteArray(128 * 1024)))
                        .throttleBody(1024, 500, TimeUnit.MILLISECONDS)
                        .build(),
                )
                val request = async { server.coverLoader(cache.root).load(ridi) }
                try {
                    withTimeout(5_000) {
                        while (directory.listFiles().orEmpty().none { it.length() > 0 }) delay(10)
                    }
                } finally {
                    request.cancelAndJoin()
                }
                withTimeout(5_000) {
                    while (directory.listFiles().orEmpty().isNotEmpty()) delay(10)
                }
            }
        }

    @Test
    fun cancellationBeforeFileDeliveryReleasesTheCompletedDownload() =
        runBlocking {
            val allowResponse = CountDownLatch(1)
            val callbackFinished = CountDownLatch(1)
            val image = byteArrayOf(1, 2, 3)
            val client = createMetadataHttpClient()
                .newBuilder()
                .addInterceptor { chain ->
                    if (!allowResponse.await(10, TimeUnit.SECONDS)) throw IOException("Test did not release the response")
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(image.toResponseBody("image/png".toMediaType()))
                        .build()
                }.build()
            client.dispatcher.idleCallback = Runnable { callbackFinished.countDown() }
            val request = async(start = CoroutineStart.UNDISPATCHED) { CoverPreviewLoader(client, cache.root).load(ridi) }
            try {
                // The caller has suspended. Keep its thread occupied until the callback has closed the file.
                allowResponse.countDown()
                assertTrue("Download callback did not finish", callbackFinished.await(10, TimeUnit.SECONDS))
                val file = checkNotNull(directory.listFiles()).single()
                assertArrayEquals(image, file.readBytes())
                assertTrue("Request ended before cancellation", request.isActive)

                request.cancelAndJoin()
                assertTrue("Caller received the result before cancellation", request.isCancelled)
                assertFalse("Undelivered cover was left in the cache: $file", file.exists())
            } finally {
                request.cancelAndJoin()
                client.dispatcher.executorService.shutdown()
            }
        }
}
