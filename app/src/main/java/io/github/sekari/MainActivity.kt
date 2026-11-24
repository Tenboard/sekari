package io.github.sekari

import android.content.Intent
import android.os.BadParcelableException
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dagger.hilt.android.AndroidEntryPoint
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.ui.AppViewModel
import io.github.sekari.ui.LibraryApp
import io.github.sekari.ui.navigation.SekariDestination

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val appModel: AppViewModel by viewModels()
    private var pendingShare by mutableStateOf<SekariDestination.Registration?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            receiveShare(intent)
        } else {
            val text = savedInstanceState.getString("pendingShareText")
            val id = savedInstanceState.getString("pendingShareId")
            if (text != null && id != null) pendingShare = SekariDestination.Registration(id, text)
        }
        enableEdgeToEdge()
        setContent {
            LibraryApp(
                appModel = appModel,
                pendingShare = pendingShare,
                onShareHandled = { share -> if (pendingShare == share) pendingShare = null },
            ) { dark ->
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveShare(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingShare?.let { share ->
            outState.putString("pendingShareId", share.id)
            outState.putString("pendingShareText", share.sharedText)
        }
    }

    private fun receiveShare(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val text = try {
            intent
                .getCharSequenceExtra(Intent.EXTRA_TEXT)
                ?.takeIf { it.length in 1..MAX_SHARE_LENGTH && it.isNotBlank() }
                ?.toString()
        } catch (_: BadParcelableException) {
            null
        }
        if (text == null) {
            appModel.notify("공유할 링크 또는 공유 문구를 확인해 주세요.")
        } else {
            pendingShare = SekariDestination.Registration(sharedText = text)
        }
    }
}
