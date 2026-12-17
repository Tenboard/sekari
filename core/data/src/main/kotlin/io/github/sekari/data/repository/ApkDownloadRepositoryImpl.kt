package io.github.sekari.data.repository

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.data.update.createAppUpdateHttpClient
import io.github.sekari.data.update.releaseApkUrl
import io.github.sekari.data.update.wifiDownloadClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

internal class ApkDownloadRepositoryImpl(
    private val client: OkHttpClient,
    private val directory: () -> File,
    private val wifiClients: (OkHttpClient) -> Flow<OkHttpClient?>,
    private val matchesPackage: (File, AppUpdateInfo) -> Boolean,
) : ApkDownloadRepository {
    @Inject constructor(
        @ApplicationContext context: Context,
    ) : this(
        createAppUpdateHttpClient()
            .newBuilder()
            .callTimeout(10.minutes)
            .readTimeout(30.seconds)
            .build(),
        { File(context.cacheDir, "app-updates") },
        { client -> context.wifiDownloadClients(client) },
        { apk, release ->
            val archive = context.packageManager.getPackageArchiveInfo(apk.path, 0)
            archive != null &&
                archive.packageName == context.packageName &&
                PackageInfoCompat.getLongVersionCode(archive) == release.versionCode.toLong() &&
                archive.versionName == release.versionName
        },
    )

    // 취소한 전송의 임시 파일 정리가 끝난 다음에 새 전송을 시작합니다.
    private val fileLock = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun download(
        release: AppUpdateInfo,
        wifiOnly: Boolean,
    ): Flow<ApkDownloadState> {
        if (!wifiOnly) return transfer(release, client)
        return wifiClients(client)
            .transformLatest { wifi ->
                if (wifi == null) {
                    emit(ApkDownloadState.WaitingForWifi)
                } else {
                    emit(ApkDownloadState.Downloading(0))
                    emitAll(transfer(release, wifi))
                }
            }.catch { error ->
                if (error !is IOException) throw error
                emit(ApkDownloadState.Failure.NETWORK)
            }.transformWhile { state ->
                emit(state)
                state.inProgress
            }
    }

    private fun transfer(
        release: AppUpdateInfo,
        http: OkHttpClient,
    ): Flow<ApkDownloadState> =
        channelFlow {
            val request = Request
                .Builder()
                .url(releaseApkUrl(release.versionName))
                .header("Accept-Encoding", "identity")
                .build()
            val call = http.newCall(request)
            val transfer = launch(Dispatchers.IO) {
                fileLock.withLock {
                    val result = downloadToCache(call, release) { bytes ->
                        trySend(ApkDownloadState.Downloading(bytes))
                    }
                    send(result)
                }
            }
            try {
                transfer.join()
            } finally {
                // 응답 헤더나 다음 바이트를 기다리는 동안에도 즉시 연결을 끊습니다.
                if (!transfer.isCompleted) call.cancel()
            }
        }.conflate()

    // 설정에서 설치를 허용하고 돌아오는 동안 캐시가 삭제되거나 바뀔 수 있습니다.
    override suspend fun verifiedApk(release: AppUpdateInfo): File? =
        withContext(Dispatchers.IO) {
            fileLock.withLock {
                val apk = File(directory(), VERIFIED_APK)
                try {
                    if (apk.matches(release)) return@withLock apk
                    apk.delete()
                    null
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
        }

    private suspend fun File.matches(release: AppUpdateInfo): Boolean {
        if (!isFile || length() != release.apkSizeBytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHexString() == release.apkSha256 && matchesPackage(this, release)
    }

    private suspend fun downloadToCache(
        call: Call,
        release: AppUpdateInfo,
        onProgress: (Long) -> Unit,
    ): ApkDownloadState {
        val expectedBytes = release.apkSizeBytes
        val folder = directory()
        if (!folder.isDirectory && !folder.mkdirs()) return ApkDownloadState.Failure.STORAGE
        val partial = File(folder, "sekari.part.apk")
        val pending = File(folder, VERIFIED_APK)
        try {
            val download = try {
                call.execute()
            } catch (error: IOException) {
                return error.networkFailure()
            }
            download.use { response ->
                if (!response.isFullDownload(expectedBytes)) return ApkDownloadState.Failure.INVALID_RESPONSE
                val source = response.body.byteStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var received = 0L
                var lastPercent = 0
                partial.outputStream().buffered().use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = try {
                            source.read(buffer)
                        } catch (error: IOException) {
                            return error.networkFailure()
                        }
                        if (count < 0) break
                        if (count > expectedBytes - received) return ApkDownloadState.Failure.INVALID_RESPONSE
                        output.write(buffer, 0, count)
                        received += count
                        val percent = (received * 100.0 / expectedBytes).toInt()
                        if (percent > lastPercent && received < expectedBytes) {
                            onProgress(received)
                            lastPercent = percent
                        }
                    }
                }
                if (received != expectedBytes) return ApkDownloadState.Failure.INVALID_RESPONSE
            }
            onProgress(expectedBytes)
            if (!partial.matches(release)) return ApkDownloadState.Failure.VERIFICATION
            val destination = pending.parentFile ?: return ApkDownloadState.Failure.STORAGE
            if (!destination.isDirectory && !destination.mkdirs()) return ApkDownloadState.Failure.STORAGE
            currentCoroutineContext().ensureActive()
            Files.move(partial.toPath(), pending.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return ApkDownloadState.ReadyToInstall
        } catch (_: IOException) {
            return ApkDownloadState.Failure.STORAGE
        } catch (_: SecurityException) {
            return ApkDownloadState.Failure.VERIFICATION
        } finally {
            partial.delete()
        }
    }

    private fun Response.isFullDownload(expectedBytes: Long): Boolean {
        val length = body.contentLength()
        return code == 200 &&
            (length == -1L || length == expectedBytes) &&
            (header("Content-Encoding") ?: "identity").equals("identity", ignoreCase = true)
    }

    private fun IOException.networkFailure() =
        when (this) {
            is InterruptedIOException -> ApkDownloadState.Failure.TIMEOUT
            is ProtocolException -> ApkDownloadState.Failure.INVALID_RESPONSE
            else -> ApkDownloadState.Failure.NETWORK
        }

    private companion object {
        const val VERIFIED_APK = "verified/sekari.apk"
    }
}
