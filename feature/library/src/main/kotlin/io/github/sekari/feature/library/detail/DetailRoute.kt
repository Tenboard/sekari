package io.github.sekari.feature.library.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sekari.data.metadata.kakaoPageAppUrl
import io.github.sekari.data.metadata.ridiAppUrl
import io.github.sekari.data.model.Platform
import io.github.sekari.data.validation.WebUrl
import io.github.sekari.feature.library.ShareRejectionQueue
import io.github.sekari.feature.library.WorkDeletionDialog
import io.github.sekari.feature.library.WorkDeletionState
import io.github.sekari.feature.library.WorkDeletionViewModel

private const val RIDI_APP_PACKAGE = "com.initialcoms.ridi"
private const val KAKAO_PAGE_APP_PACKAGE = "com.kakao.page"
private const val SERIES_APP_DETAIL = "naverbooks://titleend"
private val seriesAppPackages = listOf("com.nhn.android.nbooks", "com.nhn.android.nbooks.full")

@Composable
fun DetailRoute(
    workId: Long,
    hasIncomingShare: Boolean = false,
    onKeepCurrentDraft: () -> Unit = {},
    onMerge: (() -> Unit)? = null,
    onMessage: (String) -> Unit = {},
    shareRejections: ShareRejectionQueue? = null,
    onClose: () -> Unit,
) {
    val model = hiltViewModel<DetailViewModel, DetailViewModel.Factory>(creationCallback = { it.create(workId) })
    val deletion: WorkDeletionViewModel = hiltViewModel()
    val deletionState by deletion.state.collectAsStateWithLifecycle()
    val state by model.uiState.collectAsStateWithLifecycle()
    val grouping by model.grouping.collectAsStateWithLifecycle()
    val saveState by model.saveState.collectAsStateWithLifecycle()
    val recentRangeId by model.recentRangeId.collectAsStateWithLifecycle()
    val groupingError by model.groupingError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DetailScreen(
        state = state,
        savedCoverFile = model::savedCoverFile,
        onClose = onClose,
        onMerge = onMerge,
        onRequestDelete = { deletion.request(listOf(it)) },
        shareRejections = shareRejections,
        hasIncomingShare = hasIncomingShare && deletionState == WorkDeletionState.Idle,
        onKeepCurrentDraft = onKeepCurrentDraft,
        onAddRange = model::addHoldingRange,
        onAddNext = model::addNextHolding,
        onUndoNext = model::undoNextHolding,
        onAddFirstRange = model::addFirstHoldingRange,
        onUpdateHoldingRange = model::updateHoldingRange,
        recentRangeId = recentRangeId,
        onAddPlatform = model::addPlatform,
        onUpdatePlatformLink = model::updatePlatformLink,
        onUpdateWorkInfo = model::updateWorkInfo,
        saveState = saveState,
        onClearSaveResult = model::clearSaveResult,
        grouping = grouping,
        onGroupingChange = model::setGrouping,
        groupingError = groupingError,
        onClearGroupingError = model::clearGroupingError,
        onLinkOpened = model::recordLinkOpened,
        onOpenLink = { platform, url ->
            openPlatformLink(
                context = context,
                platform = platform,
                url = url,
                resolveSeriesContentId = model::naverSeriesContentId,
            )
        },
    )
    WorkDeletionDialog(
        state = deletionState,
        model = deletion,
        savedCoverFile = model::savedCoverFile,
        onDeleted = { message ->
            onMessage(message)
            onClose()
        },
    )
}

internal suspend fun openPlatformLink(
    context: Context,
    platform: String,
    url: String,
    resolveSeriesContentId: suspend (String) -> String?,
    findSeriesPackage: () -> String? = { installedNaverSeriesPackage(context) },
): Boolean {
    if (!WebUrl.isValid(url)) return false
    val webIntent = browsableIntent(url.toUri())
    val appIntent = when (platform) {
        Platform.RIDI.name -> ridiAppUrl(url)?.let { platformAppIntent(it.toUri(), RIDI_APP_PACKAGE) }

        Platform.KAKAO_PAGE.name -> kakaoPageAppUrl(url)?.let { platformAppIntent(it.toUri(), KAKAO_PAGE_APP_PACKAGE) }

        Platform.NAVER_SERIES.name -> findSeriesPackage()?.let { appPackage ->
            resolveSeriesContentId(url)?.let { contentId ->
                val uri = SERIES_APP_DETAIL
                    .toUri()
                    .buildUpon()
                    .appendQueryParameter("contentId", contentId)
                    .build()
                platformAppIntent(uri, appPackage)
            }
        }

        else -> return context.tryStartActivity(webIntent)
    }
    if (appIntent != null && context.tryStartActivity(appIntent)) return true

    webIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    // Match a general web handler while delivering the saved URL in the base intent.
    webIntent.selector = browsableIntent("https:".toUri())
    return context.tryStartActivity(webIntent)
}

private fun platformAppIntent(
    uri: Uri,
    appPackage: String,
): Intent = browsableIntent(uri).setPackage(appPackage).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

private fun installedNaverSeriesPackage(context: Context): String? =
    seriesAppPackages.firstOrNull { packageName ->
        browsableIntent(SERIES_APP_DETAIL.toUri()).setPackage(packageName).resolveActivity(context.packageManager) != null
    }

private fun browsableIntent(uri: Uri): Intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)

private fun Context.tryStartActivity(intent: Intent): Boolean =
    try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
