package io.github.sekari.feature.settings

import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.model.Platform
import io.github.sekari.settings.AppUpdateSetting
import io.github.sekari.settings.AppUpdateSettings
import io.github.sekari.settings.AppUpdateSettingsRepository
import io.github.sekari.settings.HistorySettingsRepository
import io.github.sekari.settings.PlatformPrioritySettings
import io.github.sekari.settings.PlatformPrioritySettingsRepository
import io.github.sekari.settings.ThemeSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class SettingsViewModelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = ViewModelStore()
    private val repository = ControlledPriorityRepository()
    private var updateWriteFails = false
    private val reordered = listOf(Platform.KAKAO_PAGE, Platform.RIDI, Platform.NAVER_SERIES)

    @After
    fun clearModels() {
        onMain { store.clear() }
    }

    @Test
    fun failedStartupPreferenceWriteKeepsTheSavedChoiceAndCanBeRetried() =
        scenario {
            val model = newModel()
            updateWriteFails = true
            onMain { model.setUpdatePreference(AppUpdateSetting.CHECK_ON_LAUNCH, false) }
            model.message.first { it != null }
            assertEquals(true, model.updatePreferences.first { it != null }?.checkOnLaunch)
            assertEquals("업데이트 설정을 저장하지 못했어요. 다시 시도해 주세요.", model.consumeMessage())
            updateWriteFails = false
            onMain { model.setUpdatePreference(AppUpdateSetting.CHECK_ON_LAUNCH, false) }
            model.updatePreferences.first { it?.checkOnLaunch == false }
            assertNull(model.message.value)
        }

    @Test
    fun loadingIgnoresEditsAndDisablingPreservesTheSavedOrder() =
        scenario {
            val model = newModel()
            onMain { model.setPlatformPriorityEnabled(true) }
            assertTrue(model.platformPriority.value.isLoading)
            assertTrue(repository.writes.tryReceive().isFailure)
            val saved = PlatformPrioritySettings(enabled = true, platforms = reordered)
            load(model, saved)
            assertEquals(saved, model.platformPriority.value.settings)
            onMain { model.setPlatformPriorityEnabled(false) }
            val write = repository.writes.receive()
            assertEquals(saved.copy(enabled = false), write.settings)
            write.result.complete(Unit)
            repository.persisted.first { it == saved.copy(enabled = false) }
            assertEquals(reordered, model.platformPriority.value.settings.platforms)
        }

    @Test
    fun rapidEditsSaveSeriallyAndANewModelLoadsTheFinalSnapshot() =
        scenario {
            val model = newModel()
            load(model)
            onMain { model.setPlatformPriorityEnabled(true) }
            val first = repository.writes.receive()
            onMain {
                model.setPlatformPriorityOrder(reordered)
                model.setPlatformPriorityEnabled(false)
            }
            val latest = PlatformPrioritySettings(enabled = false, platforms = reordered)
            assertEquals(latest, model.platformPriority.value.settings)
            assertTrue(repository.writes.tryReceive().isFailure)
            first.result.complete(Unit)
            val second = repository.writes.receive()
            assertEquals(latest, second.settings)
            assertEquals(latest, model.platformPriority.value.settings)
            second.result.complete(Unit)
            repository.persisted.first { it == latest }
            val reopened = newModel("reopened")
            load(reopened, repository.persisted.value)
            assertEquals(latest, reopened.platformPriority.value.settings)
            assertNull(model.message.value)
        }

    @Test
    fun failureOfAnOlderEqualSnapshotDoesNotRollBackTheLatestIntent() =
        scenario {
            val model = newModel()
            load(model)
            onMain { model.setPlatformPriorityEnabled(true) }
            val first = repository.writes.receive()
            onMain {
                model.setPlatformPriorityEnabled(false)
                model.setPlatformPriorityEnabled(true)
            }
            first.result.completeExceptionally(IOException("older write failed"))
            val latest = repository.writes.receive()
            assertEquals(first.settings, latest.settings)
            assertTrue(model.platformPriority.value.settings.enabled)
            assertNull(model.message.value)
            latest.result.complete(Unit)
            repository.persisted.first { it.enabled }
        }

    @Test
    fun latestFailureRestoresTheLastSuccessfulSaveAndReportsItOnce() =
        scenario {
            val model = newModel()
            load(model)
            onMain { model.setPlatformPriorityEnabled(true) }
            val first = repository.writes.receive()
            first.result.complete(Unit)
            repository.persisted.first { it.enabled }
            onMain { model.setPlatformPriorityOrder(reordered) }
            val failed = repository.writes.receive()
            failed.result.completeExceptionally(IOException("disk full"))
            model.message.first { it != null }
            assertEquals(first.settings, model.platformPriority.value.settings)
            assertEquals(first.settings, repository.persisted.value)
            onMain {
                assertNotNull(model.consumeMessage())
                assertNull(model.consumeMessage())
            }
            onMain { model.setPlatformPriorityOrder(reordered) }
            val retry = repository.writes.receive()
            retry.result.complete(Unit)
            repository.persisted.first { it.platforms == reordered }
        }

    @Test
    fun failedLoadingCanBeRetriedWithoutSavingDefaults() =
        scenario {
            val model = newModel()
            repository.reads.send(Result.failure(IOException("cannot read")))
            model.platformPriority.first { it.loadError != null }
            onMain { model.setPlatformPriorityEnabled(true) }
            assertTrue(repository.writes.tryReceive().isFailure)
            onMain { model.retryPlatformPriority() }
            assertTrue(model.platformPriority.value.isLoading)
            val saved = PlatformPrioritySettings(enabled = true, platforms = reordered)
            load(model, saved)
            assertEquals(saved, model.platformPriority.value.settings)
            assertNull(model.platformPriority.value.loadError)
        }

    @Test
    fun clearingTheModelCancelsAnActiveWriteAndDiscardsQueuedEdits() =
        scenario {
            val model = newModel()
            load(model)
            onMain { model.setPlatformPriorityEnabled(true) }
            val active = repository.writes.receive()
            onMain {
                model.setPlatformPriorityOrder(reordered)
                store.clear()
            }
            active.finished.await()
            assertTrue(active.cancelled)
            assertFalse(repository.persisted.value.enabled)
            assertTrue(repository.writes.tryReceive().isFailure)
            assertNull(model.message.value)
        }

    private fun newModel(key: String = "settings"): SettingsViewModel =
        onMain {
            val historySettings = object : HistorySettingsRepository {
                override val deleteHistoryWithWork = MutableStateFlow(false)

                override suspend fun setDeleteHistoryWithWork(enabled: Boolean) {
                    deleteHistoryWithWork.value = enabled
                }
            }
            val updateSettings = object : AppUpdateSettingsRepository {
                override val settings = MutableStateFlow(AppUpdateSettings())

                override suspend fun setEnabled(
                    setting: AppUpdateSetting,
                    enabled: Boolean,
                ) {
                    check(setting == AppUpdateSetting.CHECK_ON_LAUNCH)
                    if (updateWriteFails) throw IOException()
                    settings.value = settings.value.copy(checkOnLaunch = enabled)
                }

                override suspend fun recordSuccessfulCheck(time: Instant) = error("Unexpected automatic check")
            }
            SettingsViewModel(ThemeSettingsRepository(instrumentation.targetContext), repository, historySettings, updateSettings).also {
                store.put(key, it)
            }
        }

    private suspend fun load(
        model: SettingsViewModel,
        settings: PlatformPrioritySettings = PlatformPrioritySettings(),
    ) {
        repository.reads.send(Result.success(settings))
        model.platformPriority.first { !it.isLoading }
    }

    private fun <T> onMain(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return checkNotNull(result).getOrThrow()
    }

    private fun scenario(block: suspend () -> Unit) =
        runBlocking {
            withTimeout(5_000) { block() }
        }

    private class ControlledPriorityRepository : PlatformPrioritySettingsRepository {
        val reads = Channel<Result<PlatformPrioritySettings>>(Channel.UNLIMITED)
        val writes = Channel<Write>(Channel.UNLIMITED)
        val persisted = MutableStateFlow(PlatformPrioritySettings())
        override val settings = flow { emit(reads.receive().getOrThrow()) }

        override suspend fun save(settings: PlatformPrioritySettings) {
            val write = Write(settings)
            writes.send(write)
            try {
                write.result.await()
                persisted.value = settings
            } catch (error: CancellationException) {
                write.cancelled = true
                throw error
            } finally {
                write.finished.complete(Unit)
            }
        }
    }

    private class Write(
        val settings: PlatformPrioritySettings,
    ) {
        val result = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        var cancelled = false
    }
}
