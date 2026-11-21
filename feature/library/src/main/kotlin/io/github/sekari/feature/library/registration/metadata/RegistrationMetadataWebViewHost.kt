package io.github.sekari.feature.library.registration.metadata

import android.content.Context
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.sekari.data.metadata.KakaoPageTarget
import kotlinx.coroutines.CancellationException

internal typealias RegistrationMetadataWebViewFactory = (
    Context,
    KakaoPageTarget,
    Long,
    (KakaoWebViewResult) -> Unit,
) -> KakaoMetadataWebView

internal fun createRegistrationMetadataWebView(
    context: Context,
    target: KakaoPageTarget,
    timeoutMillis: Long,
    onResult: (KakaoWebViewResult) -> Unit,
): KakaoMetadataWebView = KakaoMetadataWebView(context, target, timeoutMillis, onResult = onResult)

@Composable
internal fun RegistrationMetadataWebViewHost(
    request: RegistrationWebViewRequest,
    onResult: (KakaoWebViewResult) -> Unit,
    createWebView: RegistrationMetadataWebViewFactory,
) {
    val loader = remember(key1 = request.requestId) { mutableStateOf<KakaoMetadataWebView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(
        key1 = lifecycleOwner,
        key2 = request.requestId,
    ) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) loader.value?.close()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            loader.value?.close()
        }
    }
    AndroidView(
        factory = { context ->
            val remainingMillis = request.deadlineElapsedRealtimeMillis - SystemClock.elapsedRealtime()
            if (remainingMillis <= 0) {
                onResult(KakaoWebViewResult.Failure(KakaoWebViewFailureReason.TIMEOUT))
                View(context)
            } else {
                try {
                    val runtime = createWebView(context, request.target, remainingMillis, onResult)
                    loader.value = runtime
                    runtime.start(deadlineElapsedRealtimeMillis = request.deadlineElapsedRealtimeMillis)
                    if (runtime.closed) View(context) else runtime.view
                } catch (error: RuntimeException) {
                    loader.value?.close()
                    if (error is CancellationException) throw error
                    onResult(KakaoWebViewResult.Failure(KakaoWebViewFailureReason.UNAVAILABLE))
                    View(context)
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
        onReset = null,
        onRelease = { released -> loader.value?.takeIf { it.view === released }?.close() },
        update = {},
    )
}
