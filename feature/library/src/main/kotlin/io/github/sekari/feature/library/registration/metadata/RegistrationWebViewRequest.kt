package io.github.sekari.feature.library.registration.metadata

import io.github.sekari.data.metadata.KakaoPageTarget

internal data class RegistrationWebViewRequest(
    val requestId: Long,
    val target: KakaoPageTarget,
    val deadlineElapsedRealtimeMillis: Long,
)
