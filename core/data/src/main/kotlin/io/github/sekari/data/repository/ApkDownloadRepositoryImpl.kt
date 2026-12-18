package io.github.sekari.data.repository

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.data.update.WifiDownloadClient
import io.github.sekari.data.update.createAppUpdateHttpClient
import io.github.sekari.data.update.releaseApkUrl
import io.github.sekari.data.update.wifiDownloadClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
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

internal data class ApkVersion(
    val code: Long,
    val name: String?,
)

internal class ApkDownloadRepositoryImpl(
    private val client: OkHttpClient,
    private val directory: () -> File,
    private val wifiClients: (OkHttpClient) -> Flow<WifiDownloadClient?>,
    private val readAppVersion: (File) -> ApkVersion?,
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
        { apk ->
            context.packageManager
                .getPackageArchiveInfo(apk.path, 0)
                ?.takeIf { it.packageName == context.packageName }
                ?.let { ApkVersion(PackageInfoCompat.getLongVersionCode(it), it.versionName) }
        },
    )

    // 취소한 전송의 임시 파일 정리가 끝난 다음에 새 전송을 시작합니다.
    private val fileLock = Mutex()

    override suspend fun cleanupOnStartup(installedVersionCode: Int) {
        withContext(Dispatchers.IO) {
            fileLock.withLock {
                val folder = directory()
                Files.deleteIfExists(File(folder, PARTIAL_APK).toPath())
                val apk = File(folder, VERIFIED_APK)
                if (!apk.isFile) return@withLock
                // 자동 확인을 건너뛰는 날에도 설치가 끝난 APK는 정리합니다.
                val version = readAppVersion(apk)
                if (version == null || version.code <= installedVersionCode) Files.deleteIfExists(apk.toPath())
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun download(
        release: AppUpdateInfo,
        wifiOnly: Boolean,
    ): Flow<ApkDownloadState> {
        if (!wifiOnly) return transfer(release)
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
        wifi: WifiDownloadClient? = null,
    ): Flow<ApkDownloadState> =
        channelFlow {
            val request = Request
                .Builder()
                .url(releaseApkUrl(release.versionName))
                .header("Accept-Encoding", "identity")
                .build()
            val call = (wifi?.http ?: client).newCall(request)
            val transfer = launch(Dispatchers.IO) {
                fileLock.withLock {
                    val result = downloadToCache(call, release, wifi) { bytes ->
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
                    currentCoroutineContext().ensureActive()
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
        return digest.digest().toHexString() == release.apkSha256 &&
            readAppVersion(this) == ApkVersion(release.versionCode.toLong(), release.versionName)
    }

    private suspend fun downloadToCache(
        call: Call,
        release: AppUpdateInfo,
        wifi: WifiDownloadClient?,
        onProgress: (Long) -> Unit,
    ): ApkDownloadState {
        val expectedBytes = release.apkSizeBytes
        val folder = directory()
        if (!folder.isDirectory && !folder.mkdirs()) return ApkDownloadState.Failure.STORAGE
        val partial = File(folder, PARTIAL_APK)
        val pending = File(folder, VERIFIED_APK)
        try {
            // 화면이 캐시를 확인하는 동안 다운로드를 눌러도 같은 파일을 다시 받지 않습니다.
            if (pending.matches(release)) return ApkDownloadState.ReadyToInstall
            val download = try {
                call.execute()
            } catch (error: IOException) {
                return error.networkFailure(wifi)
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
                            return error.networkFailure(wifi)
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

    private suspend fun IOException.networkFailure(wifi: WifiDownloadClient?): ApkDownloadState {
        if (wifi != null) {
            // 소켓 오류가 먼저 오면 transformLatest가 연결 변경을 받아 전송을 취소할 시간을 줍니다.
            delay(wifiCallbackGrace)
            // 콜백이 더 늦어져도 전송에 사용한 Wi-Fi가 사라졌다면 감시를 유지합니다.
            try {
                if (!wifi.isCurrent()) return ApkDownloadState.WaitingForWifi
            } catch (_: SecurityException) {
                return ApkDownloadState.Failure.NETWORK
            }
        }
        return when (this) {
            is InterruptedIOException -> ApkDownloadState.Failure.TIMEOUT
            is ProtocolException -> ApkDownloadState.Failure.INVALID_RESPONSE
            else -> ApkDownloadState.Failure.NETWORK
        }
    }

    private companion object {
        const val PARTIAL_APK = "sekari.part.apk"
        const val VERIFIED_APK = "verified/sekari.apk"
        val wifiCallbackGrace = 1.seconds
    }
}
