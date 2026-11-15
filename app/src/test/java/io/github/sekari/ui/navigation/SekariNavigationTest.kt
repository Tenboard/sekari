package io.github.sekari.ui.navigation

import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SekariNavigationTest {
    @Test
    fun switchingTabsKeepsLibraryAndDropsSettings() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.selectTab(SekariDestination.More)
        stack.openSettings()
        stack.selectTab(SekariDestination.History)
        assertEquals(listOf(SekariDestination.Library, SekariDestination.History), stack)
        stack.goBack()
        assertEquals(listOf(SekariDestination.Library), stack)
    }

    @Test
    fun reselectingMoreClosesSettingsWithoutDuplicatingTheTab() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.selectTab(SekariDestination.More)
        stack.openSettings()
        stack.selectTab(SekariDestination.More)
        stack.selectTab(SekariDestination.More)
        assertEquals(listOf(SekariDestination.Library, SekariDestination.More), stack)
    }

    @Test
    fun repeatedOpenAndBackKeepOneRegistrationAndTheLibraryRoot() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.openRegistration()
        stack.openRegistration()
        assertEquals(2, stack.size)
        stack.goBack()
        stack.goBack()
        assertEquals(listOf(SekariDestination.Library), stack)
    }

    @Test
    fun reopeningRegistrationUsesANewEntryEvenWhileThePreviousOneIsExiting() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.openRegistration()
        val previous = stack.last()
        stack.goBack()
        stack.openRegistration()
        assertNotEquals(previous, stack.last())
        assertEquals(2, stack.size)
    }

    @Test
    fun lateScreenClicksDoNotChangeTheSelectedTab() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.selectTab(SekariDestination.More)
        stack.selectTab(SekariDestination.History)
        stack.openSettings()
        stack.openRegistration()
        assertEquals(listOf(SekariDestination.Library, SekariDestination.History), stack)
    }
}
