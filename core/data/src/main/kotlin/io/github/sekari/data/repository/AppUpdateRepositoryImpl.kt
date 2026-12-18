package io.github.sekari.data.repository

import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.LATEST_UPDATE_URL
import io.github.sekari.data.update.createAppUpdateHttpClient
import io.github.sekari.data.update.parseAppUpdateInfoOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.nio.charset.CharacterCodingException
import javax.inject.Inject
import kotlin.coroutines.resume

private const val MAX_UPDATE_BYTES = 64 * 1024L

internal class AppUpdateRepositoryImpl(
    private val client: OkHttpClient,
) : AppUpdateRepository {
    @Inject constructor() : this(createAppUpdateHttpClient())

    override suspend fun fetchLatest(): AppUpdateFetchResult =
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder().url(LATEST_UPDATE_URL).build()
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    continuation.resume(e.toFailure())
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    val result = try {
                        response.use { readUpdate(it) }
                    } catch (error: IOException) {
                        error.toFailure()
                    }
                    continuation.resume(result)
                }
            })
        }

    private fun readUpdate(response: Response): AppUpdateFetchResult {
        if (response.code != 200) return AppUpdateFetchResult.HttpError(response.code)
        val body = response.body
        val source = body.source()
        // Content-Length가 없는 응답과 압축 해제된 본문에도 같은 한도를 적용합니다.
        if (body.contentLength() > MAX_UPDATE_BYTES || source.request(MAX_UPDATE_BYTES + 1)) {
            return AppUpdateFetchResult.InvalidResponse
        }
        val json = source.readByteArray().decodeToString(throwOnInvalidSequence = true)
        val info = parseAppUpdateInfoOrNull(json) ?: return AppUpdateFetchResult.InvalidResponse
        // 사전 출시는 배포 워크플로에서 Latest로 지정하지 않습니다.
        if ('-' in info.versionName) return AppUpdateFetchResult.InvalidResponse
        return AppUpdateFetchResult.Success(info)
    }

    private fun IOException.toFailure(): AppUpdateFetchResult.Failure =
        when (this) {
            is InterruptedIOException -> AppUpdateFetchResult.Timeout
            is CharacterCodingException, is ProtocolException -> AppUpdateFetchResult.InvalidResponse
            else -> AppUpdateFetchResult.NetworkError
        }
}
