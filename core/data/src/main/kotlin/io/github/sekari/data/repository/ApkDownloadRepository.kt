package io.github.sekari.data.repository

import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo
import kotlinx.coroutines.flow.Flow
import java.io.File

interface ApkDownloadRepository {
    fun download(
        release: AppUpdateInfo,
        wifiOnly: Boolean = false,
    ): Flow<ApkDownloadState>

    suspend fun verifiedApk(release: AppUpdateInfo): File?
}
