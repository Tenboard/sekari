package io.github.sekari.data.metadata

import io.github.sekari.data.registrationCoverDirectory
import io.github.sekari.data.validation.WebUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

class CoverPreviewLoader internal constructor(
    private val client: OkHttpClient,
    cacheDirectory: File,
) {
    private val directory = registrationCoverDirectory(cacheDirectory)

    suspend fun load(url: String): File? {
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
        // A timeout can win after the file is written but before it reaches the caller.
        var pendingFile: File? = null
        try {
            withTimeoutOrNull(HTML_FETCH_TIMEOUT_MILLIS) {
                withContext(Dispatchers.IO) { pendingFile = download(client.newCall(request)) }
            } ?: return null
            return pendingFile.also { pendingFile = null }
        } finally {
            pendingFile?.let { withContext(NonCancellable + Dispatchers.IO) { it.delete() } }
        }
    }

    private suspend fun download(call: Call): File? =
        suspendCancellableCoroutine { continuation ->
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
                    val file = try {
                        response.use { writePreview(it) }
                    } catch (_: IOException) {
                        null
                    }
                    continuation.resume(file) { _, unclaimedFile, _ -> unclaimedFile?.delete() }
                }
            })
        }

    private fun writePreview(response: Response): File? {
        val body = response.body
        val type = body.contentType() ?: return null
        val extension = coverExtensions[type.subtype] ?: return null
        if (response.code != 200 || type.type != "image" || body.contentLength() > MAX_COVER_BYTES) {
            return null
        }
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) return null
        val file = File(directory, "${UUID.randomUUID()}.$extension")
        var complete = false
        try {
            val input = body.byteStream()
            var total = 0L
            file.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), MAX_COVER_BYTES + 1 - total).toInt())
                    if (count < 0) break
                    total += count
                    if (total > MAX_COVER_BYTES) return null
                    output.write(buffer, 0, count)
                }
            }
            complete = total > 0
            return file.takeIf { complete }
        } finally {
            if (!complete) file.delete()
        }
    }

    private companion object {
        const val MAX_COVER_BYTES = 5L * 1024 * 1024
        val coverHosts = setOf("img.ridicdn.net", "comicthumb-phinf.pstatic.net", "dn-img-page.kakao.com")
        val coverExtensions = mapOf("jpeg" to "jpg", "png" to "png", "webp" to "webp")
    }
}
