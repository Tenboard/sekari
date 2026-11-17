package io.github.sekari.data.metadata

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.charset.IllegalCharsetNameException
import java.nio.charset.UnsupportedCharsetException
import kotlin.coroutines.CoroutineContext

internal class HtmlDocumentParser(
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    suspend fun parse(html: HtmlFetchResult.Success): HtmlDocumentResult =
        withContext(dispatcher) {
            val context = currentCoroutineContext()
            context.ensureActive()
            val charsetName = html.charsetName?.trim()?.takeIf { it.isNotEmpty() }
            val result = try {
                val document = CancellableHtmlInput(html.body, context).use { input ->
                    Jsoup.parse(input, charsetName, html.finalUrl)
                }
                HtmlDocumentResult.Success(document)
            } catch (_: IllegalCharsetNameException) {
                HtmlDocumentResult.Failure(HtmlDocumentFailureReason.UNSUPPORTED_CHARSET)
            } catch (_: UnsupportedCharsetException) {
                HtmlDocumentResult.Failure(HtmlDocumentFailureReason.UNSUPPORTED_CHARSET)
            } catch (_: IOException) {
                HtmlDocumentResult.Failure(HtmlDocumentFailureReason.PARSE_ERROR)
            }
            context.ensureActive()
            result
        }
}

// jsoup 내부 버퍼 처리 중 취소는 다음 입력 읽기 또는 파싱 완료 시 확인합니다.
private class CancellableHtmlInput(
    bytes: ByteArray,
    private val context: CoroutineContext,
) : ByteArrayInputStream(bytes) {
    override fun read(): Int {
        context.ensureActive()
        return super.read()
    }

    override fun read(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        context.ensureActive()
        return super.read(buffer, offset, length)
    }
}
