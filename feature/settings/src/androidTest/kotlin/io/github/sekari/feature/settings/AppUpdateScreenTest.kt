package io.github.sekari.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.repository.ApkDownloadRepository
import io.github.sekari.data.repository.AppUpdateRepository
import io.github.sekari.data.update.ApkDownloadState
import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.domain.model.AppUpdateCheckResult
import io.github.sekari.domain.usecase.CheckAppUpdateUseCase
import io.github.sekari.domain.usecase.CheckStartupUpdateUseCase
import io.github.sekari.settings.AppUpdateSetting
import io.github.sekari.settings.AppUpdateSettings
import io.github.sekari.settings.AppUpdateSettingsRepository
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class AppUpdateScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val release = AppUpdateInfo(
        versionCode = 2,
        versionName = "0.2.0",
        minSdk = 26,
        releaseDate = LocalDate.of(2026, 12, 16),
        changes = listOf("서재 정렬 개선", "작품 상세에서 플랫폼 링크 열기"),
        apkSizeBytes = 12_000_000,
        apkSha256 = "ab".repeat(32),
    )

    @Test
    fun aCheckIsManualAndOnlyOneCanRunUntilTheUserRetries() {
        val first = CompletableDeferred<AppUpdateFetchResult>()
        var calls = 0
        val model = model {
            when (++calls) {
                1 -> first.await()
                2 -> AppUpdateFetchResult.Success(release)
                3 -> AppUpdateFetchResult.Success(release.copy(versionCode = 1, versionName = "0.1.0"))
                4 -> AppUpdateFetchResult.Timeout
                else -> error("Unexpected lookup")
            }
        }
        compose.setContent {
            SekariTheme(darkTheme = false) {
                val state by model.state.collectAsStateWithLifecycle()
                AppUpdateScreen(
                    padding = PaddingValues(),
                    installedVersionName = "0.1.0",
                    state = state,
                    preferences = AppUpdateSettings(checkOnLaunch = false),
                    onPreferenceChange = { _, _ -> },
                    download = null,
                    onDownload = {},
                    onInstall = {},
                    onCancel = {},
                    onCheck = model::checkForUpdate,
                )
            }
        }

        compose.runOnIdle { assertEquals(0, calls) }
        compose.onNodeWithText("현재 버전").assertIsDisplayed()
        compose.onNodeWithText("0.1.0").assertIsDisplayed()
        compose.onNodeWithText("최신 버전을 사용하고 있습니다.").assertDoesNotExist()
        compose.onNodeWithText("마지막 확인", substring = true).assertDoesNotExist()
        compose.onNodeWithText("업데이트 확인").performClick()
        compose.onNodeWithText("확인 중").assertIsNotEnabled()
        compose.runOnIdle {
            model.checkForUpdate()
            assertEquals(1, calls)
            first.complete(AppUpdateFetchResult.HttpError(404))
        }
        compose.onNodeWithText("정식 배포 정보를 찾을 수 없습니다.").assertIsDisplayed()
        compose.onNodeWithText("마지막 확인", substring = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, calls) }
        compose.onNodeWithText("다시 시도").performClick()
        compose.onNodeWithText("새로운 업데이트가 있습니다").assertIsDisplayed()
        compose.onNodeWithText("0.1.0  →  0.2.0").assertIsDisplayed()
        compose.onNodeWithText("현재 버전").assertDoesNotExist()
        compose.onNodeWithText("업데이트하기").assertDoesNotExist()
        compose.onNodeWithText("정식 배포 정보를 찾을 수 없습니다.").assertDoesNotExist()
        compose.onNodeWithText("2026.12.16 · ", substring = true).assertIsDisplayed()
        release.changes.forEach { compose.onNodeWithText(it, substring = true).performScrollTo().assertIsDisplayed() }
        compose.onNodeWithText("다시 확인").performScrollTo().performClick()
        compose.onNodeWithText("최신 버전을 사용하고 있습니다.").assertIsDisplayed()
        compose.onNodeWithText("마지막 확인  오늘", substring = true).assertIsDisplayed()
        compose.onNodeWithText("변경 사항").assertDoesNotExist()
        compose.onNodeWithText("업데이트 확인").performClick()
        compose.onNodeWithText("서버 응답이 늦습니다.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("마지막 확인", substring = true).assertDoesNotExist()
        compose.onNodeWithText("최신 버전을 사용하고 있습니다.").assertDoesNotExist()
        compose.runOnIdle { assertEquals(4, calls) }
    }

    @Test
    fun clearingTheDetailCancelsThePendingLookup() {
        var started = false
        var cancelled = false
        val model = model {
            started = true
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        compose.runOnIdle {
            val store = ViewModelStore()
            store.put("update", model)
            model.checkForUpdate()
            assertTrue(started)
            store.clear()
        }
        compose.runOnIdle { assertTrue(cancelled) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun incompatibleReleaseShowsItsRequirementAndScrollableNotesWithLargeText() {
        val info = release.copy(minSdk = 29)
        compose.setContent {
            DeviceConfigurationOverride(override = DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 480.dp))) {
                DeviceConfigurationOverride(override = DeviceConfigurationOverride.FontScale(2f)) {
                    SekariTheme(darkTheme = true) {
                        AppUpdateScreen(
                            padding = PaddingValues(),
                            installedVersionName = "0.1.0",
                            state = AppUpdateUiState.Checked(AppUpdateCheckResult.Incompatible(info), LocalDateTime.now()),
                            preferences = AppUpdateSettings(),
                            onPreferenceChange = { _, _ -> },
                            download = null,
                            onDownload = {},
                            onInstall = {},
                            onCancel = {},
                            onCheck = {},
                        )
                    }
                }
            }
        }
        val list = compose.onNode(hasScrollToIndexAction())
        val requirement = hasText("Android API 29", substring = true)
        list.performScrollToNode(requirement)
        compose.onNode(requirement).assertIsDisplayed()
        val lastNote = hasText(release.changes.last(), substring = true)
        list.performScrollToNode(lastNote)
        compose.onNode(lastNote).assertIsDisplayed()
        list.performScrollToNode(hasText("다시 확인"))
        compose.onNodeWithText("다시 확인").assertIsDisplayed()
        compose.onNodeWithText("다운로드").assertDoesNotExist()
        compose.onNodeWithText("설치하기").assertDoesNotExist()
        list.performScrollToNode(hasText("앱 실행 시 업데이트 확인"))
        compose.onNodeWithText("앱 실행 시 업데이트 확인").assertIsDisplayed()
    }

    @Test
    fun autoDownloadStillNeedsBothPreferencesWhenNoApkIsCached() {
        val repository = fakeDownloads(verify = { null }) { error("Unexpected transfer") }
        for (preferences in listOf(AppUpdateSettings(), AppUpdateSettings(checkOnLaunch = false, autoDownload = true))) {
            val downloads = ApkDownloadViewModel(repository, TestUpdateSettings(preferences))
            compose.runOnIdle { downloads.onStartupUpdate(release) }
            compose.runOnIdle { assertNull(downloads.state.value) }
        }
    }

    @Test
    fun startupReusesAVerifiedApkEvenWhenAutoDownloadIsDisabled() {
        val repository = fakeDownloads(verify = { File("verified.apk") }) { error("Unexpected transfer") }
        for (enabled in listOf(false, true)) {
            val settings = TestUpdateSettings(AppUpdateSettings(autoDownload = enabled))
            val downloads = ApkDownloadViewModel(repository, settings)
            compose.runOnIdle { downloads.onStartupUpdate(release) }
            compose.runOnIdle { assertEquals(ApkDownloadState.ReadyToInstall, downloads.state.value?.status) }
        }
    }

    @Test
    fun manualCheckAfterRestartOffersInstallWithoutAnotherDownload() {
        var checks = 0
        val downloads = ApkDownloadViewModel(
            settings = TestUpdateSettings(AppUpdateSettings(checkOnLaunch = false)),
            repository = fakeDownloads(verify = {
                assertEquals(release, it)
                checks++
                File("verified.apk")
            }) { error("Unexpected transfer") },
        )
        compose.runOnIdle { downloads.onUpdateChecked(release) }
        compose.setContent {
            val transfer by downloads.state.collectAsStateWithLifecycle()
            SekariTheme(darkTheme = false) {
                AppUpdateScreen(
                    padding = PaddingValues(),
                    installedVersionName = "0.1.0",
                    state = AppUpdateUiState.Checked(AppUpdateCheckResult.Available(release), LocalDateTime.now()),
                    preferences = AppUpdateSettings(checkOnLaunch = false),
                    onPreferenceChange = { _, _ -> },
                    download = transfer,
                    onDownload = downloads::download,
                    onInstall = {},
                    onCancel = downloads::cancel,
                    onCheck = { error("Unexpected lookup") },
                )
            }
        }
        compose.onNodeWithText("설치하기").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("다운로드").assertDoesNotExist()
        compose.runOnIdle {
            downloads.onUpdateChecked(release)
            assertEquals(1, checks)
            downloads.onUpdateChecked(null)
            assertNull(downloads.state.value)
        }
    }

    @Test
    fun aManualCacheMissDoesNotDownloadOrRestoreAnOlderCheck() {
        val previous = CompletableDeferred<File?>()
        val newer = release.copy(versionCode = 3, versionName = "0.3.0")
        val downloads = ApkDownloadViewModel(
            settings = TestUpdateSettings(AppUpdateSettings(autoDownload = true)),
            repository = fakeDownloads(verify = {
                if (it == release) previous.await() else null
            }) { error("Manual check must not start a transfer") },
        )
        compose.runOnIdle {
            downloads.onUpdateChecked(release)
            downloads.onUpdateChecked(newer)
            previous.complete(File("old.apk"))
        }
        compose.runOnIdle { assertNull(downloads.state.value) }
    }

    @Test
    fun openingDetailsDuringCacheVerificationSharesTheStartupCheck() {
        val pending = CompletableDeferred<File?>()
        var checks = 0
        val downloads = ApkDownloadViewModel(
            settings = TestUpdateSettings(AppUpdateSettings(autoDownload = true)),
            repository = fakeDownloads(verify = {
                checks++
                pending.await()
            }) { error("Unexpected transfer") },
        )
        compose.runOnIdle {
            downloads.onStartupUpdate(release)
            downloads.onUpdateChecked(release)
            pending.complete(File("verified.apk"))
        }
        compose.runOnIdle {
            assertEquals(1, checks)
            assertEquals(ApkDownloadState.ReadyToInstall, downloads.state.value?.status)
        }
    }

    @Test
    fun manualDownloadReplacesWifiWaitOnceAndIgnoresLaterPreferenceChanges() {
        val choices = mutableListOf<Boolean>()
        val settings = TestUpdateSettings(AppUpdateSettings(autoDownload = true))
        var stopped = 0
        val downloads = ApkDownloadViewModel(
            settings = settings,
            repository = fakeDownloads(verify = { null }, onRequest = { choices += it }) {
                val wifiOnly = choices.last()
                flow {
                    try {
                        if (wifiOnly) emit(ApkDownloadState.WaitingForWifi)
                        awaitCancellation()
                    } finally {
                        stopped++
                    }
                }
            },
        )
        compose.runOnIdle {
            downloads.onStartupUpdate(release)
            downloads.onStartupUpdate(release)
        }
        compose.setContent {
            val state by downloads.state.collectAsStateWithLifecycle()
            StartupUpdateDialog(
                installedVersionName = "0.1.0",
                release = release,
                status = state?.status,
                onDownload = { downloads.download(release) },
                onCancel = downloads::cancel,
                onInstall = { error("Unexpected install") },
                onDismiss = downloads::postpone,
                onOpenDetails = { error("Unexpected navigation") },
            )
        }
        compose.onNodeWithText("지금 다운로드").performClick()
        compose.runOnIdle {
            downloads.download(release)
            settings.settings.value = AppUpdateSettings()
        }
        compose.onNodeWithText("다운로드 취소").performClick()
        compose.runOnIdle {
            downloads.onStartupUpdate(release)
            assertEquals(listOf(true, false), choices)
            assertEquals(2, stopped)
            assertNull(downloads.state.value?.status)
        }
    }

    @Test
    fun changingWifiPolicyRestartsOnlyAutomaticWorkAndDisablingItStopsTheTransfer() {
        val choices = mutableListOf<Boolean>()
        val settings = TestUpdateSettings(AppUpdateSettings(autoDownload = true))
        val downloads = ApkDownloadViewModel(
            settings = settings,
            repository = fakeDownloads(verify = { null }, onRequest = { choices += it }) {
                if (choices.last()) {
                    flowOf(ApkDownloadState.WaitingForWifi)
                } else {
                    flow {
                        emit(ApkDownloadState.Downloading(1))
                        awaitCancellation()
                    }
                }
            },
        )
        compose.runOnIdle { downloads.onStartupUpdate(release) }
        compose.runOnIdle {
            assertEquals(ApkDownloadState.WaitingForWifi, downloads.state.value?.status)
            settings.settings.value = settings.settings.value.copy(wifiOnly = false)
        }
        compose.runOnIdle {
            assertEquals(ApkDownloadState.Downloading(1), downloads.state.value?.status)
            settings.settings.value = settings.settings.value.copy(autoDownload = false)
        }
        compose.runOnIdle {
            assertNull(downloads.state.value?.status)
            downloads.onStartupUpdate(release)
            settings.settings.value = AppUpdateSettings(autoDownload = true)
        }
        compose.runOnIdle { assertEquals(listOf(true, false), choices) }
    }

    @Test
    fun laterDuringVerificationPreventsALateAutomaticTransfer() {
        val verified = CompletableDeferred<File?>()
        val downloads = ApkDownloadViewModel(
            settings = TestUpdateSettings(AppUpdateSettings(autoDownload = true)),
            repository = fakeDownloads(verify = { verified.await() }) { error("Unexpected download after dismissal") },
        )
        compose.runOnIdle { downloads.onStartupUpdate(release) }
        compose.runOnIdle {
            downloads.postpone()
            verified.complete(null)
        }
        compose.runOnIdle { assertNull(downloads.state.value) }
    }

    @Test
    fun downloadFollowsTheUserFromPromptToDetailAndCanBeCancelledAndRetried() {
        val dialog = mutableStateOf(true)
        var attempts = 0
        var installRequests = 0
        var cancelled = false
        val finish = CompletableDeferred<Unit>()
        val downloads = ApkDownloadViewModel(
            settings = TestUpdateSettings(),
            repository = fakeDownloads(verify = { null }) { requested ->
                assertEquals(release, requested)
                flow {
                    when (++attempts) {
                        1 -> {
                            emit(ApkDownloadState.Downloading(release.apkSizeBytes / 2))
                            try {
                                awaitCancellation()
                            } finally {
                                cancelled = true
                            }
                        }

                        2 -> {
                            emit(ApkDownloadState.Failure.NETWORK)
                        }

                        3 -> {
                            finish.await()
                            emit(ApkDownloadState.ReadyToInstall)
                        }

                        else -> {
                            error("Duplicate download")
                        }
                    }
                }
            },
        )
        compose.setContent {
            SekariTheme(darkTheme = false) {
                val transfer by downloads.state.collectAsStateWithLifecycle()
                if (dialog.value) {
                    StartupUpdateDialog(
                        installedVersionName = "0.1.0",
                        release = release,
                        status = transfer?.status,
                        onDownload = { downloads.download(release) },
                        onInstall = { installRequests++ },
                        onCancel = downloads::cancel,
                        onOpenDetails = { dialog.value = false },
                        onDismiss = { error("Unexpected dismissal") },
                    )
                } else {
                    AppUpdateScreen(
                        padding = PaddingValues(),
                        installedVersionName = "0.1.0",
                        state = AppUpdateUiState.Idle,
                        preferences = AppUpdateSettings(checkOnLaunch = false),
                        onPreferenceChange = { _, _ -> },
                        download = transfer,
                        onDownload = downloads::download,
                        onInstall = { installRequests++ },
                        onCancel = downloads::cancel,
                        onCheck = { error("Unexpected lookup") },
                    )
                }
            }
        }
        compose.onNodeWithText("다운로드").performClick()
        compose.onNodeWithText("50%").assertIsDisplayed()
        compose.runOnIdle { downloads.download(release) }
        compose.onNodeWithText("자세히 보기").performClick()
        compose.onNodeWithText("50%").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("다시 확인").assertDoesNotExist()
        compose.onNodeWithText("다운로드 취소").performScrollTo().performClick()
        compose.runOnIdle {
            assertTrue(cancelled)
            assertEquals(1, attempts)
        }
        compose.onNodeWithText("다운로드").performScrollTo().performClick()
        compose.onNodeWithText("인터넷 연결", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("새 버전 다시 확인").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("다시 시도").performScrollTo().performClick()
        compose.onNodeWithText("0%").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { finish.complete(Unit) }
        compose.onNodeWithText("설치 준비 완료").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("다운로드 취소").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, installRequests) }
        compose.onNodeWithText("설치하기").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, installRequests)
            downloads.download(release)
            assertEquals(3, attempts)
            downloads.onUpdateChecked(release.copy(versionCode = 3))
            assertNull(downloads.state.value)
        }
    }

    @Test
    fun aMissingApkAtInstallTimeRequiresANewDownload() {
        var verified = 0
        val downloads = ApkDownloadViewModel(
            settings = TestUpdateSettings(),
            repository = fakeDownloads(verify = {
                verified++
                null
            }) {
                flow { emit(ApkDownloadState.ReadyToInstall) }
            },
        )
        compose.setContent {
            val transfer by downloads.state.collectAsStateWithLifecycle()
            StartupUpdateDialog(
                installedVersionName = "0.1.0",
                release = release,
                status = transfer?.status,
                onDownload = { downloads.download(release) },
                onInstall = rememberApkInstallAction(
                    download = transfer,
                    verify = downloads::verifiedApk,
                ),
                onCancel = downloads::cancel,
                onDismiss = {},
                onOpenDetails = {},
            )
        }
        compose.onNodeWithText("다운로드").performClick()
        compose.runOnIdle { assertEquals(0, verified) }
        compose.onNodeWithText("설치하기").performClick()
        compose.onNodeWithText("설치하기").assertDoesNotExist()
        compose.onNodeWithText("설치 허용이 필요합니다").assertDoesNotExist()
        compose.onNodeWithText("다시 다운로드").performClick()
        compose.onNodeWithText("설치하기").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, verified) }
    }

    @Test
    fun clearingTheActivityCancelsThePendingTransfer() {
        var cancelled = false
        val downloads = ApkDownloadViewModel(
            settings = TestUpdateSettings(),
            repository = fakeDownloads {
                flow {
                    try {
                        emit(ApkDownloadState.Downloading(1024))
                        awaitCancellation()
                    } finally {
                        cancelled = true
                    }
                }
            },
        )
        compose.runOnIdle {
            val activityStore = ViewModelStore()
            activityStore.put("download", downloads)
            downloads.download(release)
            assertEquals(ApkDownloadState.Downloading(1024), downloads.state.value?.status)
            activityStore.clear()
        }
        compose.runOnIdle { assertTrue(cancelled) }
    }

    @Test
    fun recreationKeepsOnePromptAndDetailsUseTheSameResultUntilManualRefresh() {
        var calls = 0
        val repository = AppUpdateRepository {
            calls++
            AppUpdateFetchResult.Success(release)
        }
        val startup = startupModel(repository)
        val detail = model(repository)
        compose.runOnIdle {
            startup.onLibraryVisibilityChanged(true)
            startup.onLibraryVisibilityChanged(true)
            val prompt = checkNotNull(startup.update.value)
            assertTrue(prompt.showDialog)
            startup.requestDetails()
            startup.onLibraryVisibilityChanged(false)
            val requested = checkNotNull(startup.update.value)
            assertEquals(false, requested.showDialog)
            detail.showStartupUpdate(requested)
            startup.dismiss()
            assertEquals(AppUpdateUiState.Checked(AppUpdateCheckResult.Available(release), prompt.checkedAt), detail.state.value)
            assertEquals(1, calls)
            detail.checkForUpdate()
            assertEquals(2, calls)
            startup.onLibraryVisibilityChanged(true)
            assertNull(startup.update.value)
            assertEquals(2, calls)
        }
    }

    @Test
    fun sharedLaunchAndLeavingTheLibraryPreventLatePrompts() {
        var cancelled = false
        val shared = startupModel { error("Unexpected lookup during share") }
        val startup = startupModel {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        compose.runOnIdle {
            shared.onLibraryVisibilityChanged(false)
            shared.onLibraryVisibilityChanged(true)
            startup.onLibraryVisibilityChanged(true)
            startup.onLibraryVisibilityChanged(false)
            startup.onLibraryVisibilityChanged(true)
        }
        compose.runOnIdle {
            assertTrue(cancelled)
            assertNull(startup.update.value)
            assertNull(shared.update.value)
        }
    }

    @Test
    fun laterDismissesThePromptWithoutOpeningDetailsOrCheckingAgain() {
        var calls = 0
        val startup = startupModel {
            calls++
            AppUpdateFetchResult.Success(release)
        }
        compose.runOnIdle { startup.onLibraryVisibilityChanged(true) }
        compose.setContent {
            val update by startup.update.collectAsStateWithLifecycle()
            update?.let {
                StartupUpdateDialog(
                    installedVersionName = "0.1.0",
                    release = it.release.info,
                    status = null,
                    onDownload = { error("Unexpected download") },
                    onInstall = { error("Unexpected install") },
                    onCancel = {},
                    onDismiss = startup::dismiss,
                    onOpenDetails = { error("Unexpected navigation") },
                )
            }
        }
        compose.onNodeWithText("0.1.0  →  0.2.0").assertIsDisplayed()
        compose.onNodeWithText("나중에").performClick()
        compose.runOnIdle {
            startup.onLibraryVisibilityChanged(true)
            assertNull(startup.update.value)
            assertEquals(1, calls)
        }
        compose.onNodeWithText("자세히 보기").assertDoesNotExist()
    }

    private fun fakeDownloads(
        verify: suspend (AppUpdateInfo) -> File? = { error("Unexpected verification") },
        onRequest: (Boolean) -> Unit = {},
        transfer: (AppUpdateInfo) -> Flow<ApkDownloadState>,
    ): ApkDownloadRepository =
        object : ApkDownloadRepository {
            override suspend fun cleanupOnStartup(installedVersionCode: Int) = error("Unexpected cleanup")

            override fun download(
                release: AppUpdateInfo,
                wifiOnly: Boolean,
            ): Flow<ApkDownloadState> {
                onRequest(wifiOnly)
                return transfer(release)
            }

            override suspend fun verifiedApk(release: AppUpdateInfo) = verify(release)
        }

    private class TestUpdateSettings(
        initial: AppUpdateSettings = AppUpdateSettings(),
    ) : AppUpdateSettingsRepository {
        override val settings = MutableStateFlow(initial)

        override suspend fun setEnabled(
            setting: AppUpdateSetting,
            enabled: Boolean,
        ) = error("Unexpected preference change")

        override suspend fun recordSuccessfulCheck(time: Instant) {
            settings.value = settings.value.copy(lastSuccessfulCheck = time)
        }
    }

    private fun startupModel(repository: AppUpdateRepository): StartupUpdateViewModel {
        val preferences = TestUpdateSettings()
        val check = CheckAppUpdateUseCase(repository, installedVersionCode = 1, deviceSdk = 26)
        return StartupUpdateViewModel(CheckStartupUpdateUseCase(preferences, check))
    }

    private fun model(repository: AppUpdateRepository) =
        AppUpdateViewModel(CheckAppUpdateUseCase(repository, installedVersionCode = 1, deviceSdk = 26))
}
