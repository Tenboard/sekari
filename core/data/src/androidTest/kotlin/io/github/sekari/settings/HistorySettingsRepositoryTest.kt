package io.github.sekari.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistorySettingsRepositoryTest {
    @Test
    fun keepsHistoryByDefaultAndReadsTheSavedChoiceFromANewRepository() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val previous = context.settingsStore.data.first()
            try {
                context.settingsStore.edit { it.remove(booleanPreferencesKey("delete_history_with_work")) }
                val repository = HistorySettingsRepositoryImpl(context)
                assertFalse(repository.deleteHistoryWithWork.first())
                repository.setDeleteHistoryWithWork(true)
                val reopened = HistorySettingsRepositoryImpl(context)
                assertTrue(reopened.deleteHistoryWithWork.first())
                reopened.setDeleteHistoryWithWork(false)
                assertFalse(repository.deleteHistoryWithWork.first())
            } finally {
                context.settingsStore.updateData { previous }
            }
        }
}
