package io.github.sekari.data.metadata

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

internal const val MAX_HTML_BYTES = 2 * 1024 * 1024
internal const val HTML_FETCH_TIMEOUT_MILLIS = 15_000L

class HtmlFetcher internal constructor(
    private val client: OkHttpClient,
    private val timeoutMillis: Long = HTML_FETCH_TIMEOUT_MILLIS,
) {
    suspend fun fetch(originalUrl: String): HtmlFetchResult {
        currentCoroutineContext().ensureActive()
        MetadataUrlPolicy.validate(originalUrl)?.let { return HtmlFetchResult.Failure(originalUrl, it) }
        val url = originalUrl.toHttpUrlOrNull()
            ?: return HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.INVALID_URL)
        MetadataUrlPolicy.validate(url.toString())?.let { return HtmlFetchResult.Failure(originalUrl, it) }
        val request = Request
            .Builder()
            .url(url)
            .header("Accept", "text/html, application/xhtml+xml")
            .build()

        return withTimeoutOrNull(timeoutMillis.milliseconds) { awaitResponse(originalUrl, request) }
            ?: HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.TIMEOUT)
    }

    private suspend fun awaitResponse(
        originalUrl: String,
        request: Request,
    ): HtmlFetchResult =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    if (continuation.isActive) continuation.resume(ioFailure(originalUrl, e))
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    val result = try {
                        response.use {
                            if (!continuation.isActive) return
                            readResponse(originalUrl, call, response)
                        }
                    } catch (error: IOException) {
                        ioFailure(originalUrl, error, response.code)
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }

    private fun readResponse(
        originalUrl: String,
        call: Call,
        response: Response,
    ): HtmlFetchResult {
        fun reject(reason: HtmlFetchFailureReason): HtmlFetchResult.Failure {
            call.cancel()
            return HtmlFetchResult.Failure(originalUrl, reason, response.code)
        }

        val httpFailure = when (response.code) {
            in 200..299 -> null
            in 300..399 -> HtmlFetchFailureReason.REDIRECT_FAILED
            401 -> HtmlFetchFailureReason.AUTHENTICATION_REQUIRED
            403 -> HtmlFetchFailureReason.ACCESS_DENIED
            429 -> HtmlFetchFailureReason.RATE_LIMITED
            else -> HtmlFetchFailureReason.HTTP_ERROR
        }
        if (httpFailure != null) return reject(httpFailure)

        val body = response.body
        val contentType = body.contentType()
        val isHtml = (contentType?.type == "text" && contentType.subtype == "html") ||
            (contentType?.type == "application" && contentType.subtype == "xhtml+xml")
        val contentEncoding = response.header("Content-Encoding")
        if (!isHtml || (contentEncoding != null && !contentEncoding.equals("identity", ignoreCase = true))) {
            return reject(HtmlFetchFailureReason.NON_HTML_RESPONSE)
        }
        if (body.contentLength() > MAX_HTML_BYTES) return reject(HtmlFetchFailureReason.RESPONSE_TOO_LARGE)

        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        val input = body.byteStream()
        while (true) {
            if (call.isCanceled()) throw IOException("Canceled")
            val count = input.read(buffer, 0, minOf(buffer.size, MAX_HTML_BYTES - output.size() + 1))
            if (count == -1) break
            if (output.size() + count > MAX_HTML_BYTES) return reject(HtmlFetchFailureReason.RESPONSE_TOO_LARGE)
            output.write(buffer, 0, count)
        }
        return HtmlFetchResult.Success(
            originalUrl = originalUrl,
            finalUrl = response.request.url.toString(),
            body = output.toByteArray(),
            charsetName = contentType?.parameter("charset"),
        )
    }

    private fun ioFailure(
        originalUrl: String,
        error: IOException,
        httpStatusCode: Int? = null,
    ): HtmlFetchResult.Failure =
        when (error) {
            is HttpStatusException -> HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.HTTP_ERROR, error.statusCode)
            is InterruptedIOException -> HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.TIMEOUT, httpStatusCode)
            else -> HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.NETWORK_ERROR, httpStatusCode)
        }
}
