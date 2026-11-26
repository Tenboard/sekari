package io.github.sekari.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.model.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlatformPrioritySettingsRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repository = PlatformPrioritySettingsRepositoryImpl(context)
    private val enabledKey = booleanPreferencesKey("platform_priority_enabled")
    private val orderKey = stringPreferencesKey("platform_priority_order")
    private val reordered = listOf(Platform.KAKAO_PAGE, Platform.RIDI, Platform.NAVER_SERIES)

    @Test
    fun savesBothValuesToDiskAndPreservesOtherSettings() =
        withSettingsRestored {
            val themeKey = stringPreferencesKey("theme")
            val groupingKey = stringPreferencesKey("holding_grouping")
            context.settingsStore.edit {
                it[themeKey] = ThemeMode.DARK.name
                it[groupingKey] = "PLATFORM"
            }
            val expected = PlatformPrioritySettings(enabled = true, platforms = reordered)
            repository.save(expected)
            assertEquals(expected, PlatformPrioritySettingsRepositoryImpl(context).settings.first())
            val snapshot = File.createTempFile("platform-priority-", ".preferences_pb", context.cacheDir)
            val reader = SupervisorJob()
            try {
                context.preferencesDataStoreFile("settings").copyTo(snapshot, overwrite = true)
                val freshStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + reader)) { snapshot }
                val disk = freshStore.data.first()
                assertEquals(true, disk[enabledKey])
                assertEquals("KAKAO_PAGE,RIDI,NAVER_SERIES", disk[orderKey])
                assertEquals(ThemeMode.DARK.name, disk[themeKey])
                assertEquals("PLATFORM", disk[groupingKey])
            } finally {
                reader.cancelAndJoin()
                snapshot.delete()
            }
            repository.save(expected.copy(enabled = false))
            assertEquals(expected.copy(enabled = false), repository.settings.first())
        }

    @Test
    fun defaultsAndInvalidStoredNamesKeepAllSupportedPlatformsExactlyOnce() =
        withSettingsRestored {
            context.settingsStore.edit {
                it.remove(enabledKey)
                it.remove(orderKey)
            }
            assertEquals(PlatformPrioritySettings(), repository.settings.first())
            context.settingsStore.edit {
                it[enabledKey] = true
                it[orderKey] = "UNKNOWN,REMOVED,KAKAO_PAGE,KAKAO_PAGE,RIDI"
            }
            assertEquals(PlatformPrioritySettings(enabled = true, platforms = reordered), repository.settings.first())
        }

    @Test
    fun observersNeverSeeAnEnabledFlagFromADifferentOrderSnapshot() =
        withSettingsRestored {
            val off = PlatformPrioritySettings()
            val on = PlatformPrioritySettings(enabled = true, platforms = reordered)
            repository.save(off)
            val observed = Channel<PlatformPrioritySettings>(Channel.UNLIMITED)
            val collector = launch { repository.settings.collect { observed.send(it) } }
            try {
                assertEquals(off, observed.receive())
                repeat(10) {
                    repository.save(on)
                    assertEquals(on, observed.receive())
                    repository.save(off)
                    assertEquals(off, observed.receive())
                }
            } finally {
                collector.cancelAndJoin()
            }
        }

    private fun withSettingsRestored(block: suspend CoroutineScope.() -> Unit) =
        runBlocking {
            val previous = context.settingsStore.data.first()
            try {
                withTimeout(10_000) { block() }
            } finally {
                context.settingsStore.updateData { previous }
            }
        }
}
