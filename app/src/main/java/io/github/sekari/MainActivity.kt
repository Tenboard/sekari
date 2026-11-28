package io.github.sekari

import android.content.Intent
import android.os.BadParcelableException
import android.os.Bundle
import android.widget.Toast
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
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.ui.AppViewModel
import io.github.sekari.ui.LibraryApp
import io.github.sekari.ui.navigation.PendingShare
import io.github.sekari.ui.navigation.SekariDestination

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val appModel: AppViewModel by viewModels()
    private var pendingShare by mutableStateOf<PendingShare?>(null)
    private val queuedShares = ArrayDeque<String>()
    private val shareRejections = ShareRejectionQueue()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            receiveShare(intent)
        } else {
            savedInstanceState.getStringArrayList("shareRejections")?.forEach(shareRejections::add)
            val text = savedInstanceState.getString("pendingShareText")
            val id = savedInstanceState.getString("pendingShareId")
            if (text != null && id != null) {
                pendingShare = PendingShare(SekariDestination.Registration(id, text), savedInstanceState.getBoolean("shareWaitsForPreview"))
                savedInstanceState.getStringArrayList("queuedShares")?.let(queuedShares::addAll)
            }
        }
        enableEdgeToEdge()
        setContent {
            LibraryApp(
                appModel = appModel,
                pendingShare = pendingShare,
                shareRejections = shareRejections,
                onShareHandled = ::consumeShare,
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
        outState.putStringArrayList("shareRejections", shareRejections.pendingReasons())
        pendingShare?.let { share ->
            outState.putString("pendingShareId", share.destination.id)
            outState.putString("pendingShareText", share.destination.sharedText)
            outState.putBoolean("shareWaitsForPreview", share.waitsForOpenPreview)
            outState.putStringArrayList("queuedShares", ArrayList(queuedShares))
        }
    }

    private fun receiveShare(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val text = try {
            val shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            if (shared != null && shared.length > MAX_SHARE_LENGTH) {
                return rejectShare("링크 또는 공유 내용은 ${MAX_SHARE_LENGTH}자 이내로 입력해 주세요.")
            }
            if (shared.isNullOrBlank()) return rejectShare("공유한 내용이 비어 있어요. 링크나 공유 문구를 확인해 주세요.")
            shared.toString()
        } catch (_: BadParcelableException) {
            return rejectShare("공유할 링크 또는 공유 문구를 확인해 주세요.")
        }
        if (pendingShare == null) {
            pendingShare = PendingShare(SekariDestination.Registration(sharedText = text))
        } else if (queuedShares.size < MAX_QUEUED_SHARES) {
            queuedShares.addLast(text)
        } else {
            Toast.makeText(this, "대기 중인 공유를 먼저 확인한 뒤 다시 공유해 주세요.", Toast.LENGTH_LONG).show()
        }
    }

    private fun rejectShare(reason: String) = shareRejections.add(reason)

    private fun consumeShare(share: SekariDestination.Registration) {
        if (pendingShare?.destination != share) return
        pendingShare = queuedShares.removeFirstOrNull()?.let {
            PendingShare(SekariDestination.Registration(sharedText = it), waitsForOpenPreview = true)
        }
    }

    private companion object {
        // With MAX_SHARE_LENGTH, the active request and three waiting texts total at most 128 KB of UTF-16.
        const val MAX_QUEUED_SHARES = 3
    }
}
