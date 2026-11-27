package io.github.sekari.feature.settings.navigation

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.contains
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {
    @Test
    fun providerResolvesBothSettingsScreensWithPushAndBackTransitions() {
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        val provider = entryProvider<NavKey> {
            settingsEntries(
                activityOwner = owner,
                onMessage = {},
                onNavigate = { _, _ -> },
                contentWrapper = { _, _ -> },
            )
        }
        val home = provider(SettingsDestination.Home)
        val detail = provider(SettingsDestination.PlatformPriority)
        assertNotEquals(home.contentKey, detail.contentKey)
        for (entry in listOf(home, detail)) {
            assertTrue(NavDisplay.TransitionKey in entry.metadata)
            assertTrue(NavDisplay.PopTransitionKey in entry.metadata)
            assertTrue(NavDisplay.PredictivePopTransitionKey in entry.metadata)
        }
    }

    @Test
    fun aRepeatedOrLateNavigationRequestDoesNotAddAnotherSettingsEntry() {
        val stack = mutableListOf<NavKey>(SettingsDestination.Home)
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.Home)
        assertEquals(listOf(SettingsDestination.Home), stack)
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.PlatformPriority)
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.PlatformPriority)
        assertEquals(listOf(SettingsDestination.Home, SettingsDestination.PlatformPriority), stack)
        stack.removeAt(stack.lastIndex)
        stack.navigateSettings(SettingsDestination.PlatformPriority, SettingsDestination.Home)
        assertEquals(listOf(SettingsDestination.Home), stack)
    }
}
