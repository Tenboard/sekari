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
    fun openingAWorkPushesItsIdOnceAndBackReturnsToTheLibrary() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.openWork(5)
        stack.openWork(9)
        assertEquals(listOf(SekariDestination.Library, SekariDestination.Detail(5)), stack)
        stack.goBack()
        assertEquals(listOf(SekariDestination.Library), stack)
        stack.openWork(9)
        assertEquals(SekariDestination.Detail(9), stack.last())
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
        stack.openWork(5)
        assertEquals(listOf(SekariDestination.Library, SekariDestination.History), stack)
    }
}
