package io.github.sekari.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class AppUpdateSettingsRepositoryTest {
    @Test
    fun eachWritePreservesTheOtherSettingAcrossReopening() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val previous = context.settingsStore.data.first()
            try {
                context.settingsStore.edit {
                    it.remove(booleanPreferencesKey("check_updates_on_launch"))
                    it.remove(longPreferencesKey("last_successful_launch_check_millis"))
                }
                val repository = AppUpdateSettingsRepositoryImpl(context)
                assertEquals(AppUpdateSettings(checkOnLaunch = true), repository.settings.first())
                val time = Instant.parse("2026-12-16T15:22:31.034Z")
                repository.setCheckOnLaunch(false)
                repository.recordSuccessfulCheck(time)
                val reopened = AppUpdateSettingsRepositoryImpl(context)
                assertEquals(AppUpdateSettings(false, time), reopened.settings.first())
                reopened.setCheckOnLaunch(true)
                assertEquals(AppUpdateSettings(true, time), repository.settings.first())
            } finally {
                context.settingsStore.updateData { previous }
            }
        }
}
