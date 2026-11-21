package io.github.sekari.feature.library.registration.metadata

import android.os.SystemClock
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.metadata.KakaoPageTarget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class KakaoMetadataWebViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var runtime: KakaoMetadataWebView? = null

    @After
    fun closeRuntime() {
        instrumentation.runOnMainSync { runtime?.close() }
    }

    @Test
    fun startUsesTheRemainingDeadlineInsteadOfTheConstructorTimeout() {
        val completed = CountDownLatch(1)
        val results = CopyOnWriteArrayList<KakaoWebViewResult>()
        val loads = CopyOnWriteArrayList<String>()
        var deadline = 0L
        var completedAt = 0L
        instrumentation.runOnMainSync {
            val targetUrl = "https://page.kakao.com/content/52742170"
            val created = KakaoMetadataWebView(
                context = instrumentation.targetContext,
                target = KakaoPageTarget(targetUrl, targetUrl, "52742170"),
                timeoutMillis = 15_000,
                createView = { context ->
                    object : WebView(context) {
                        override fun loadUrl(url: String) {
                            loads += url
                        }
                    }
                },
                onResult = {
                    completedAt = SystemClock.elapsedRealtime()
                    results += it
                    completed.countDown()
                },
            )
            runtime = created
            deadline = SystemClock.elapsedRealtime() + 500
            created.start(deadlineElapsedRealtimeMillis = deadline)
            created.start()
            assertEquals(listOf(targetUrl), loads)
        }

        assertTrue("The remaining deadline must expire before the original 15-second timeout.", completed.await(5, TimeUnit.SECONDS))
        assertTrue(completedAt >= deadline)
        assertEquals(listOf(KakaoWebViewResult.Failure(KakaoWebViewFailureReason.TIMEOUT)), results)
        instrumentation.runOnMainSync { assertTrue(checkNotNull(runtime).closed) }
    }
}
