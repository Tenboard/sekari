package io.github.sekari.data.metadata

import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun createMetadataHttpClient(): OkHttpClient =
    OkHttpClient
        .Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(HTML_FETCH_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val failure = when {
                // OkHttp can retry these statuses even with retryOnConnectionFailure disabled.
                response.code == 503 || response.code == 421 -> {
                    httpFailureReason(response.code)
                }

                // Validate all coding headers before transparent gzip removes them.
                httpFailureReason(response.code) == null &&
                    !hasSupportedContentEncoding(response.headers.values("Content-Encoding")) -> {
                    HtmlFetchFailureReason.UNSUPPORTED_CONTENT_ENCODING
                }

                else -> {
                    null
                }
            }
            if (failure != null) {
                chain.call().cancel()
                response.use { throw HtmlResponseException(failure, it.code) }
            }
            response
        }.build()

internal class HtmlResponseException(
    val reason: HtmlFetchFailureReason,
    val statusCode: Int,
) : IOException("HTTP $statusCode")
