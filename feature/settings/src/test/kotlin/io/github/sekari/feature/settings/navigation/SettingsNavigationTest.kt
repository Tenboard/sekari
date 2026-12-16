package io.github.sekari.feature.settings.navigation

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.contains
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {
    @Test
    fun providerResolvesSettingsScreensWithPushAndBackTransitions() {
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        val provider = entryProvider<NavKey> {
            settingsEntries(
                activityOwner = owner,
                installedVersionName = "0.1.0",
                onMessage = {},
                onNavigate = { _, _ -> },
                contentWrapper = { _, _ -> },
            )
        }
        val entries = listOf(
            SettingsDestination.Home,
            SettingsDestination.PlatformPriority,
            SettingsDestination.WorkDeletionHistory,
            SettingsDestination.AppUpdate,
        ).map(provider)
        assertEquals(entries.size, entries.distinctBy { it.contentKey }.size)
        for (entry in entries) {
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
