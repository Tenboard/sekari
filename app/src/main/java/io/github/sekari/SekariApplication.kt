package io.github.sekari

import android.app.Application
import android.util.Log
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.sekari.data.repository.StartupCoverCleanup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class SekariApplication : Application() {
    @Inject lateinit var startupCoverCleanup: Lazy<StartupCoverCleanup>

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                startupCoverCleanup.get().run()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("CoverStorage", "앱 시작 시 사용하지 않는 표지를 정리하지 못했습니다.", failure)
            }
        }
    }
}
