package io.github.sekari.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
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
import io.github.sekari.data.repository.AppUpdateRepository
import io.github.sekari.data.update.AppUpdateFetchResult
import io.github.sekari.data.update.AppUpdateInfo
import io.github.sekari.domain.model.AppUpdateCheckResult
import io.github.sekari.domain.usecase.CheckAppUpdateUseCase
import io.github.sekari.domain.usecase.CheckStartupUpdateUseCase
import io.github.sekari.settings.AppUpdateSettings
import io.github.sekari.settings.AppUpdateSettingsRepository
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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
                    checkOnLaunch = false,
                    onCheckOnLaunchChange = {},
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
                            checkOnLaunch = true,
                            onCheckOnLaunchChange = {},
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
        list.performScrollToNode(hasText("앱 실행 시 업데이트 확인"))
        compose.onNodeWithText("앱 실행 시 업데이트 확인").assertIsDisplayed()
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

    private fun startupModel(repository: AppUpdateRepository): StartupUpdateViewModel {
        val preferences = object : AppUpdateSettingsRepository {
            override val settings = MutableStateFlow(AppUpdateSettings())

            override suspend fun setCheckOnLaunch(enabled: Boolean) = error("Unexpected preference change")

            override suspend fun recordSuccessfulCheck(time: Instant) {
                settings.value = settings.value.copy(lastSuccessfulCheck = time)
            }
        }
        val check = CheckAppUpdateUseCase(repository, installedVersionCode = 1, deviceSdk = 26)
        return StartupUpdateViewModel(CheckStartupUpdateUseCase(preferences, check))
    }

    private fun model(repository: AppUpdateRepository) =
        AppUpdateViewModel(CheckAppUpdateUseCase(repository, installedVersionCode = 1, deviceSdk = 26))
}
