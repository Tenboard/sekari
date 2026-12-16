package io.github.sekari.data.update

import java.time.LocalDate

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val releaseDate: LocalDate,
    val changes: List<String>,
    val apkSizeBytes: Long,
    val apkSha256: String,
)
