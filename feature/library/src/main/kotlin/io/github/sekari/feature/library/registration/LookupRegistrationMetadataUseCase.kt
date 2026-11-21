package io.github.sekari.feature.library.registration

import android.os.SystemClock
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.repository.WorkMetadataRepository
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

internal const val REGISTRATION_METADATA_TIMEOUT_MILLIS = 15_000L

internal class LookupRegistrationMetadataUseCase(
    private val repository: WorkMetadataRepository,
    private val timeoutMillis: Long = REGISTRATION_METADATA_TIMEOUT_MILLIS,
) {
    init {
        require(timeoutMillis > 0)
    }

    fun deadlineElapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime() + timeoutMillis

    suspend operator fun invoke(
        url: String,
        deadline: Long,
        onResult: suspend (MetadataLookupResult) -> Unit,
    ): Unit? =
        withTimeoutOrNull((deadline - SystemClock.elapsedRealtime()).milliseconds) {
            onResult(repository.lookup(url))
        }
}
