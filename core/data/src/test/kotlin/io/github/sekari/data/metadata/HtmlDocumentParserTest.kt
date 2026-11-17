package io.github.sekari.data.metadata

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import org.jsoup.nodes.Document
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import kotlin.coroutines.CoroutineContext

// resources의 실제 축소 HTML 외 URL·헤더·인코딩·문서 변형은 합성 자료입니다.
class HtmlDocumentParserTest {
    private val parser = HtmlDocumentParser()
    private val originalUrl = "https://naver.me/shared-test?keep=a%2Fb+Z#fragment"
    private val finalUrl = "https://m.series.naver.com/comic/detail.series?productNo=7&keep=a%2Fb+Z#fragment"

    @Test
    fun publicDetailFixturesKeepKoreanTextAndInputBytes() =
        runBlocking {
            for (filename in listOf("ridi-detail.html", "naver-series-detail.html")) {
                val body = fixture(filename)
                val originalBody = body.copyOf()
                val fetched = fetched(body, "UTF-8")

                val document = success(parser.parse(fetched))

                assertEquals("마남 이치", document.selectFirst("meta[property=og:title]")?.attr("content"))
                assertEquals(Charsets.UTF_8, document.charset())
                assertEquals(finalUrl, document.location())
                assertEquals(originalUrl, fetched.originalUrl)
                assertEquals(finalUrl, fetched.finalUrl)
                assertEquals("UTF-8", fetched.charsetName)
                assertArrayEquals(originalBody, fetched.body)
            }
        }

    @Test
    fun appLinkFixtureIsReadableWithoutWorkMetadata() =
        runBlocking {
            val document = success(parser.parse(fetched(fixture("kakao-app-link-bridge.html"))))

            assertEquals("", document.title())
            assertNull(document.selectFirst("meta[property=og:title]"))
            assertEquals("카카오페이지 홈으로 이동", document.selectFirst("button")?.text())
            assertTrue(checkNotNull(document.getElementById("__NEXT_DATA__")).data().contains("\"page\":\"/bridge/applink\""))
            assertEquals(Charsets.UTF_8, document.charset())
            assertEquals(finalUrl, document.location())
        }

    @Test
    fun missingOrBlankHeaderAndUnsupportedMetaFallBackToUtf8() =
        runBlocking {
            for (header in listOf(null, "", " \t ")) {
                for (meta in listOf("", "<meta charset=unsupported-charset>")) {
                    val body = "$meta<title>마남 이치</title>".toByteArray()

                    val document = success(parser.parse(fetched(body, header)))

                    assertEquals("마남 이치", document.title())
                    assertEquals(Charsets.UTF_8, document.charset())
                }
            }
        }

    @Test
    fun headerAndHtmlDeclarationsCanDecodeEucKr() =
        runBlocking {
            val encoding = Charset.forName("EUC-KR")
            val declarations = listOf(
                "" to " euc-kr ",
                "<meta charset=EUC-KR>" to null,
                "<meta http-equiv=Content-Type content='text/html; charset=EUC-KR'>" to null,
            )
            for ((meta, header) in declarations) {
                val body = "$meta<title>늑대와 향신료</title>".toByteArray(encoding)

                val document = success(parser.parse(fetched(body, header)))

                assertEquals("늑대와 향신료", document.title())
                assertEquals(encoding, document.charset())
            }
        }

    @Test
    fun explicitHeaderWinsOverConflictingHtmlDeclaration() =
        runBlocking {
            val encoding = Charset.forName("EUC-KR")
            val body = "<meta charset=UTF-8><title>마남 이치</title>".toByteArray(encoding)

            val document = success(parser.parse(fetched(body, "EUC-KR")))

            assertEquals("마남 이치", document.title())
            assertEquals(encoding, document.charset())
        }

    @Test
    fun byteOrderMarkWinsOverConflictingOrUnsupportedHeader() =
        runBlocking {
            val markup = "<meta charset=EUC-KR><title>마남 이치</title>"
            val bodies = listOf(
                byteArrayOf(0xff.toByte(), 0xfe.toByte()) + markup.toByteArray(Charsets.UTF_16LE),
                byteArrayOf(0xfe.toByte(), 0xff.toByte()) + markup.toByteArray(Charsets.UTF_16BE),
            )
            for (body in bodies) {
                for (header in listOf("UTF-8", "unsupported-charset", "bad charset")) {
                    val document = success(parser.parse(fetched(body, header)))

                    assertEquals("마남 이치", document.title())
                    assertFalse(document.title().contains('\uFEFF'))
                }
            }
        }

    @Test
    fun unsupportedOrIllegalHeaderWithoutBomReturnsEncodingFailure() =
        runBlocking {
            for (header in listOf("unsupported-charset", "bad charset")) {
                val result = parser.parse(fetched("<title>마남 이치</title>".toByteArray(), header))

                assertEquals(HtmlDocumentResult.Failure(HtmlDocumentFailureReason.UNSUPPORTED_CHARSET), result)
            }
        }

    @Test
    fun malformedUtf8IsReplacedWithoutClaimingValidMetadata() =
        runBlocking {
            val body = "<title>".toByteArray() + byteArrayOf(0xc3.toByte(), 0x28) + "</title>".toByteArray()

            val document = success(parser.parse(fetched(body, "UTF-8")))

            assertEquals("\uFFFD(", document.title())
        }

    @Test
    fun finalUrlResolvesRelativeLinksAndHtmlBaseDoesNotReplaceLocation() =
        runBlocking {
            val cases = listOf(
                "" to "https://m.series.naver.com/comic/covers/one.jpg?keep=a%2Fb+Z#cover",
                "<base href='https://images.example.test/books/'>" to
                    "https://images.example.test/books/covers/one.jpg?keep=a%2Fb+Z#cover",
            )
            for ((base, expectedImageUrl) in cases) {
                val body = "$base<img src='covers/one.jpg?keep=a%2Fb+Z#cover'>".toByteArray()
                val originalBody = body.copyOf()
                val fetched = fetched(body)

                val document = success(parser.parse(fetched))

                assertEquals(expectedImageUrl, document.selectFirst("img")?.absUrl("src"))
                assertEquals(finalUrl, document.location())
                assertEquals(originalUrl, fetched.originalUrl)
                assertEquals(finalUrl, fetched.finalUrl)
                assertArrayEquals(originalBody, fetched.body)
            }
        }

    @Test
    fun incompleteHtmlIsRecoveredAsADocument() =
        runBlocking {
            val document = success(parser.parse(fetched("<p>첫째<p>둘째".toByteArray())))

            assertEquals(listOf("첫째", "둘째"), document.select("p").eachText())
            assertEquals("", document.title())
        }

    @Test
    fun cancellationBeforeParsingPropagatesInsteadOfReturningFailure() =
        runBlocking {
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                currentCoroutineContext().cancel()
                parser.parse(fetched("<title>마남 이치</title>".toByteArray(), "unsupported-charset"))
            }

            val error = runCatching { pending.await() }.exceptionOrNull()

            assertTrue("Expected caller cancellation, received $error", error is CancellationException)
            assertTrue(pending.isCancelled)
        }

    @Test
    fun cancellationWhileQueuedDoesNotDeliverAResult() =
        runBlocking {
            val dispatcher = QueuedDispatcher()
            var delivered: HtmlDocumentResult? = null
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                HtmlDocumentParser(dispatcher).parse(fetched("<title>마남 이치</title>".toByteArray())).also { delivered = it }
            }
            try {
                assertEquals(1, dispatcher.pendingCount)
                assertFalse(pending.isCompleted)

                pending.cancel()
                dispatcher.runAll()
                val error = runCatching { pending.await() }.exceptionOrNull()

                assertTrue("Expected caller cancellation, received $error", error is CancellationException)
                assertNull(delivered)
                assertEquals(0, dispatcher.pendingCount)
            } finally {
                pending.cancel()
                dispatcher.runAll()
            }
        }

    @Test
    fun cancellationAfterParsingBeforeDeliveryDiscardsTheDocument() =
        runBlocking {
            val callerDispatcher = QueuedDispatcher()
            val workerDispatcher = QueuedDispatcher()
            var delivered: HtmlDocumentResult? = null
            val pending = async(callerDispatcher, start = CoroutineStart.UNDISPATCHED) {
                HtmlDocumentParser(workerDispatcher).parse(fetched("<title>마남 이치</title>".toByteArray())).also { delivered = it }
            }
            try {
                assertEquals(1, workerDispatcher.pendingCount)
                workerDispatcher.runAll()
                assertEquals(1, callerDispatcher.pendingCount)
                assertFalse(pending.isCompleted)

                pending.cancel()
                callerDispatcher.runAll()
                val error = runCatching { pending.await() }.exceptionOrNull()

                assertTrue("Expected caller cancellation, received $error", error is CancellationException)
                assertNull(delivered)
            } finally {
                pending.cancel()
                workerDispatcher.runAll()
                callerDispatcher.runAll()
            }
        }

    private fun fetched(
        body: ByteArray,
        charsetName: String? = null,
    ): HtmlFetchResult.Success =
        HtmlFetchResult.Success(
            originalUrl = originalUrl,
            finalUrl = finalUrl,
            body = body,
            charsetName = charsetName,
        )

    private fun fixture(filename: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/metadata/public/2026-11-18/$filename")).use { it.readBytes() }

    private fun success(result: HtmlDocumentResult): Document {
        assertTrue("Expected a readable document, received $result", result is HtmlDocumentResult.Success)
        return (result as HtmlDocumentResult.Success).document
    }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val tasks = ArrayDeque<Runnable>()
        val pendingCount: Int get() = tasks.size

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            tasks.addLast(block)
        }

        fun runAll() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }
}
