package io.github.sekari.data.metadata

import io.github.sekari.data.validation.WebUrl
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume

class CoverPreviewLoader internal constructor(
    private val client: OkHttpClient,
) {
    suspend fun load(url: String): ByteArray? {
        currentCoroutineContext().ensureActive()
        val uri = WebUrl.parseOrNull(url) ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.port !in listOf(-1, 443) ||
            uri.host.lowercase(Locale.ROOT) !in coverHosts
        ) {
            return null
        }
        val request = Request
            .Builder()
            .url(url)
            .header("Accept", "image/jpeg, image/png, image/webp")
            .build()
        return withTimeoutOrNull(HTML_FETCH_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { continuation ->
                val call = client.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) {
                        continuation.resume(null)
                    }

                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        val bytes = try {
                            response.use { readPreview(it) }
                        } catch (_: IOException) {
                            null
                        }
                        continuation.resume(bytes)
                    }
                })
            }
        }
    }

    private fun readPreview(response: Response): ByteArray? {
        val body = response.body
        val type = body.contentType() ?: return null
        if (response.code != 200 || type.type != "image" || type.subtype !in coverTypes ||
            body.contentLength() > MAX_COVER_BYTES
        ) {
            return null
        }
        val source = body.source()
        if (source.request(MAX_COVER_BYTES + 1)) return null
        return source.readByteArray().takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val MAX_COVER_BYTES = 5L * 1024 * 1024
        val coverHosts = setOf("img.ridicdn.net", "comicthumb-phinf.pstatic.net", "dn-img-page.kakao.com")
        val coverTypes = setOf("jpeg", "png", "webp")
    }
}
