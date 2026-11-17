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
            // OkHttp can retry these statuses even with retryOnConnectionFailure disabled.
            if (response.code == 503 || response.code == 421) {
                chain.call().cancel()
                response.use { throw HttpStatusException(it.code) }
            }
            response
        }.build()

internal class HttpStatusException(
    val statusCode: Int,
) : IOException("HTTP $statusCode")
