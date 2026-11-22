package io.github.sekari.data.metadata

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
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
internal const val MAX_HTML_REDIRECTS = 5
private val redirectStatusCodes = setOf(301, 302, 303, 307, 308)

class HtmlFetcher internal constructor(
    private val client: OkHttpClient,
    private val timeoutMillis: Long = HTML_FETCH_TIMEOUT_MILLIS,
) {
    suspend fun fetch(originalUrl: String): HtmlFetchResult = fetch(originalUrl) { true }

    internal suspend fun fetch(
        originalUrl: String,
        allowsUrl: (HttpUrl) -> Boolean,
    ): HtmlFetchResult {
        currentCoroutineContext().ensureActive()
        MetadataUrlPolicy.validate(originalUrl)?.let { return HtmlFetchResult.Failure(originalUrl, it) }
        val url = originalUrl.toHttpUrlOrNull()
            ?: return HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.INVALID_URL)
        MetadataUrlPolicy.validate(url.toString())?.let { return HtmlFetchResult.Failure(originalUrl, it) }
        if (!allowsUrl(url)) return HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.UNSUPPORTED_URL)
        return withTimeoutOrNull(timeoutMillis.milliseconds) { followRedirects(originalUrl, url, allowsUrl) }
            ?: HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.TIMEOUT)
    }

    private suspend fun followRedirects(
        originalUrl: String,
        initialUrl: HttpUrl,
        allowsUrl: (HttpUrl) -> Boolean,
    ): HtmlFetchResult {
        var currentUrl = initialUrl
        var redirectCount = 0
        val visited = mutableSetOf(initialUrl.newBuilder().fragment(null).build())
        while (true) {
            currentCoroutineContext().ensureActive()
            val request = Request
                .Builder()
                .url(currentUrl)
                .header("Accept", "text/html, application/xhtml+xml")
                .build()
            when (val step = awaitResponse(originalUrl, request)) {
                is ResponseStep.Finished -> {
                    return step.result
                }

                is ResponseStep.Redirect -> {
                    if (redirectCount >= MAX_HTML_REDIRECTS) {
                        return redirectFailure(originalUrl, step.statusCode, HtmlFetchFailureReason.TOO_MANY_REDIRECTS)
                    }
                    val target = resolveRedirectLocation(currentUrl, step.location) ?: return redirectFailure(originalUrl, step.statusCode)
                    MetadataUrlPolicy.validate(target)?.let { return redirectFailure(originalUrl, step.statusCode, it) }
                    val nextUrl = target.toHttpUrlOrNull() ?: return redirectFailure(originalUrl, step.statusCode)
                    MetadataUrlPolicy.validate(nextUrl.toString())?.let { return redirectFailure(originalUrl, step.statusCode, it) }
                    if (!allowsUrl(nextUrl)) {
                        return redirectFailure(originalUrl, step.statusCode, HtmlFetchFailureReason.UNSUPPORTED_URL)
                    }
                    if (!visited.add(nextUrl.newBuilder().fragment(null).build())) {
                        return redirectFailure(originalUrl, step.statusCode)
                    }
                    currentUrl = nextUrl
                    redirectCount++
                }
            }
        }
    }

    private suspend fun awaitResponse(
        originalUrl: String,
        request: Request,
    ): ResponseStep =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    if (continuation.isActive) continuation.resume(ResponseStep.Finished(ioFailure(originalUrl, e)))
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    val result = try {
                        response.use {
                            if (!continuation.isActive) return
                            if (response.code in redirectStatusCodes) {
                                call.cancel()
                                ResponseStep.Redirect(response.headers.values("Location").singleOrNull(), response.code)
                            } else {
                                ResponseStep.Finished(readResponse(originalUrl, call, response))
                            }
                        }
                    } catch (error: IOException) {
                        ResponseStep.Finished(ioFailure(originalUrl, error, response.code))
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

        val httpFailure = httpFailureReason(response.code)
        if (httpFailure != null) return reject(httpFailure)

        val body = response.body
        val contentType = body.contentType()
        val isHtml = (contentType?.type == "text" && contentType.subtype == "html") ||
            (contentType?.type == "application" && contentType.subtype == "xhtml+xml")
        if (!isHtml) return reject(HtmlFetchFailureReason.NON_HTML_RESPONSE)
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
        if (output.size() == 0) return reject(HtmlFetchFailureReason.EMPTY_RESPONSE)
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
            is HtmlResponseException -> HtmlFetchResult.Failure(originalUrl, error.reason, error.statusCode)
            is InterruptedIOException -> HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.TIMEOUT, httpStatusCode)
            else -> HtmlFetchResult.Failure(originalUrl, HtmlFetchFailureReason.NETWORK_ERROR, httpStatusCode)
        }

    private fun redirectFailure(
        originalUrl: String,
        statusCode: Int,
        reason: HtmlFetchFailureReason = HtmlFetchFailureReason.REDIRECT_FAILED,
    ): HtmlFetchResult.Failure =
        HtmlFetchResult.Failure(
            originalUrl = originalUrl,
            reason = if (reason == HtmlFetchFailureReason.INVALID_URL) HtmlFetchFailureReason.REDIRECT_FAILED else reason,
            httpStatusCode = statusCode,
        )

    private sealed interface ResponseStep {
        data class Finished(
            val result: HtmlFetchResult,
        ) : ResponseStep

        data class Redirect(
            val location: String?,
            val statusCode: Int,
        ) : ResponseStep
    }
}
