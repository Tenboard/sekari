package io.github.sekari

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.core.net.toUri
import dagger.hilt.android.AndroidEntryPoint
import io.github.sekari.data.validation.WebUrl
import io.github.sekari.ui.AppViewModel
import io.github.sekari.ui.LibraryApp
import io.github.sekari.ui.LibraryViewModel

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val model: LibraryViewModel by viewModels()
    private val appModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LibraryApp(model, appModel, ::openUrl) { dark ->
                SideEffect {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.auto(0, 0) { dark },
                        navigationBarStyle = SystemBarStyle.auto(0xE6FFFFFF.toInt(), 0x801B1B1B.toInt()) { dark },
                    )
                    if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
                }
            }
        }
    }

    private fun openUrl(url: String) {
        if (!WebUrl.isValid(url)) {
            model.notify("열 수 있는 http 또는 https 링크가 아닙니다.")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            model.notify("링크를 열 앱이 없습니다. 브라우저를 설치해 주세요.")
        } catch (_: SecurityException) {
            model.notify("링크를 열 수 없습니다. 기기의 링크 처리 설정을 확인해 주세요.")
        }
    }
}
