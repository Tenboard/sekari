package io.github.sekari.feature.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.model.Platform
import io.github.sekari.settings.ThemeSettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsViewModelTest {
    @Test
    fun aNewModelRestoresPriorityAndSwitchingOffPreservesTheOrder() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val store = ViewModelStore()
            try {
                val savedState = SavedStateHandle()
                val themeSettings = ThemeSettingsRepository(instrumentation.targetContext)
                val original = SettingsViewModel(themeSettings, savedState)
                store.put("original", original)
                val order = listOf(Platform.KAKAO_PAGE, Platform.RIDI, Platform.NAVER_SERIES)
                original.setPlatformPriorityEnabled(true)
                original.setPlatformPriorityOrder(order)
                val restored = SettingsViewModel(
                    themeSettings,
                    SavedStateHandle(savedState.keys().associateWith { savedState.get<Any?>(it) }),
                )
                store.put("restored", restored)
                assertEquals(PlatformPriorityUiState(true, order), restored.platformPriority.value)
                restored.setPlatformPriorityEnabled(false)
                assertEquals(PlatformPriorityUiState(false, order), restored.platformPriority.value)
            } finally {
                store.clear()
            }
        }
    }
}
