package io.github.sekari.data.metadata

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.EventListener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CoverPreviewLoaderTest {
    private val ridi = "https://img.ridicdn.net/cover/1019125566/xxlarge#1"

    @Test
    fun readsImagesFromTheThreeCapturedCdnHostsOnly() =
        runBlocking {
            LocalMetadataServer().use { server ->
                val bytes = byteArrayOf(1, 2, 3)
                val allowed = listOf(
                    ridi,
                    "https://comicthumb-phinf.pstatic.net/001.jpg",
                    "https://dn-img-page.kakao.com/download/resource?kid=1",
                )
                for (url in allowed) {
                    server.image(bytes)
                    assertArrayEquals(bytes, server.coverLoader.load(url))
                }
                val rejected = listOf(
                    "http://img.ridicdn.net/1",
                    "https://img.ridicdn.net:8080/1",
                    "https://img.ridicdn.net.example.org/1",
                    "https://user@img.ridicdn.net/1",
                    "https://127.0.0.1/1",
                )
                for (url in rejected) {
                    assertNull(url, server.coverLoader.load(url))
                }
                assertEquals(3, server.requestCount)
            }
        }

    @Test
    fun rejectsRedirectsAndNonImageResponses() =
        runBlocking {
            LocalMetadataServer().use { server ->
                server.redirect("https://comicthumb-phinf.pstatic.net/redirected.jpg")
                assertNull(server.coverLoader.load(ridi))
                assertEquals(1, server.requestCount)
                server.html("<title>로그인</title>")
                assertNull(server.coverLoader.load(ridi))
                server.image(byteArrayOf())
                assertNull(server.coverLoader.load(ridi))
            }
        }

    @Test
    fun enforcesActualBodySizeEvenWithoutAContentLength() =
        runBlocking {
            LocalMetadataServer().use { server ->
                val limit = 5 * 1024 * 1024
                server.image(ByteArray(limit), chunked = true)
                assertEquals(limit, server.coverLoader.load(ridi)?.size)
                server.image(ByteArray(limit + 1), chunked = true)
                assertNull(server.coverLoader.load(ridi))
            }
        }

    @Test
    fun cancellingThePreviewCancelsItsHttpCall() =
        runBlocking {
            val started = CountDownLatch(1)
            val cancelled = CountDownLatch(1)
            val client = createMetadataHttpClient()
                .newBuilder()
                .eventListener(object : EventListener() {
                    override fun canceled(call: Call) {
                        cancelled.countDown()
                    }
                })
                .addInterceptor {
                    started.countDown()
                    cancelled.await(3, TimeUnit.SECONDS)
                    throw IOException("Closed test request")
                }.build()
            val request = async(start = CoroutineStart.UNDISPATCHED) { CoverPreviewLoader(client).load(ridi) }
            try {
                assertTrue(started.await(3, TimeUnit.SECONDS))
                request.cancelAndJoin()
                assertTrue(request.isCancelled)
                assertTrue(cancelled.await(3, TimeUnit.SECONDS))
            } finally {
                request.cancelAndJoin()
                client.dispatcher.executorService.shutdown()
            }
        }
}
