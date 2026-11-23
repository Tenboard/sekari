package io.github.sekari.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class HoldingGroupingSettingsRepositoryTest {
    @Test
    fun writesGroupingToDiskAndPreservesTheTheme() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val settings = HoldingGroupingSettingsRepository(context)
            val previous = settings.groupingName.first()
            val themes = ThemeSettingsRepository(context)
            val theme = themes.theme.first()
            try {
                settings.setGroupingName("INDIVIDUAL")
                val reopened = HoldingGroupingSettingsRepository(context)
                assertEquals("INDIVIDUAL", reopened.groupingName.first())
                reopened.setGroupingName("PLATFORM")
                assertEquals("PLATFORM", settings.groupingName.first())
                val savedFile = context.preferencesDataStoreFile("settings")
                val snapshot = File.createTempFile("holding-grouping-", ".preferences_pb", context.cacheDir)
                val reader = SupervisorJob()
                try {
                    savedFile.copyTo(snapshot, overwrite = true)
                    val freshStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + reader)) { snapshot }
                    assertEquals("PLATFORM", freshStore.data.first()[stringPreferencesKey("holding_grouping")])
                } finally {
                    reader.cancelAndJoin()
                    snapshot.delete()
                }
                settings.setGroupingName(null)
                assertNull(reopened.groupingName.first())
                assertEquals(theme, themes.theme.first())
            } finally {
                settings.setGroupingName(previous)
            }
        }
}
