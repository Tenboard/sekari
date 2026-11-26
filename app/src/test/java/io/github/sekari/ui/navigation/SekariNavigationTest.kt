package io.github.sekari.ui.navigation

import androidx.navigation3.runtime.NavKey
import io.github.sekari.feature.settings.navigation.SettingsDestination
import io.github.sekari.feature.settings.navigation.navigateSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SekariNavigationTest {
    @Test
    fun prioritySettingsOnlyOpensOnceAboveSettingsAndBackReturnsToItsParent() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.PlatformPriority)
        assertEquals(listOf(SekariDestination.Library), stack)
        stack.selectTab(SekariDestination.More)
        stack.openSettings()
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.PlatformPriority)
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.PlatformPriority)
        assertEquals(
            listOf(SekariDestination.Library, SekariDestination.More, SettingsDestination.Home, SettingsDestination.PlatformPriority),
            stack,
        )
        stack.goBack()
        assertEquals(SettingsDestination.Home, stack.last())
        stack.goBack()
        assertEquals(SekariDestination.More, stack.last())
    }

    @Test
    fun changingTabsDropsPriorityDetailAndIgnoresLateSettingsClicks() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.selectTab(SekariDestination.More)
        stack.openSettings()
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.PlatformPriority)
        stack.selectTab(SekariDestination.History)
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.PlatformPriority)
        assertEquals(listOf(SekariDestination.Library, SekariDestination.History), stack)
    }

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
    fun incomingShareOpensAboveLibraryEvenFromAnotherWorksDetail() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.openWork(5)
        val share = SekariDestination.Registration(sharedText = "https://naver.me/5FERtD2Z")
        stack.openSharedRegistration(share)
        assertEquals(listOf(SekariDestination.Library, share), stack)
        stack.goBack()
        assertEquals(listOf(SekariDestination.Library), stack)
    }

    @Test
    fun incomingShareClosesFeatureSettingsAndReturnsToTheLibrary() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        stack.selectTab(SekariDestination.More)
        stack.openSettings()
        stack.navigateSettings(SettingsDestination.Home, SettingsDestination.PlatformPriority)
        val share = SekariDestination.Registration(sharedText = "https://example.org/work/1")
        stack.openSharedRegistration(share)
        assertEquals(listOf(SekariDestination.Library, share), stack)
        stack.goBack()
        assertEquals(listOf(SekariDestination.Library), stack)
    }

    @Test
    fun receivingTheSameLinkAgainReplacesTheDraftWithANewEntry() {
        val stack = mutableListOf<NavKey>(SekariDestination.Library)
        val original = SekariDestination.Registration(sharedText = "https://link.ridi.com/m2btumd")
        val repeatedShare = SekariDestination.Registration(sharedText = original.sharedText)
        assertNotEquals(original.id, repeatedShare.id)
        stack.openSharedRegistration(original)
        stack.openSharedRegistration(repeatedShare)
        stack.openSharedRegistration(repeatedShare)
        assertEquals(listOf(SekariDestination.Library, repeatedShare), stack)
        stack.goBack()
        assertEquals(listOf(SekariDestination.Library), stack)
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
