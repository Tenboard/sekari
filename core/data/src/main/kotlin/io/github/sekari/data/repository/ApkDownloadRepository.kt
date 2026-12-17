package io.github.sekari.data.repository

import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateInfo
import kotlinx.coroutines.flow.Flow

fun interface ApkDownloadRepository {
    fun download(release: AppUpdateInfo): Flow<ApkDownloadState>
}
