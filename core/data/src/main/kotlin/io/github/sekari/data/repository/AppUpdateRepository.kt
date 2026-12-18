package io.github.sekari.data.repository

import io.github.sekari.data.update.AppUpdateFetchResult

fun interface AppUpdateRepository {
    suspend fun fetchLatest(): AppUpdateFetchResult
}
