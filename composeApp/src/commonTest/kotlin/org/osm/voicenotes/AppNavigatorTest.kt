package org.osm.voicenotes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppNavigatorTest {

    private val review = AppDestination.NoteReviewDetail("note_1")

    @Test
    fun startsOnTheRecordTabWithNothingToGoBackTo() {
        val navigator = AppNavigator()

        assertEquals(AppDestination.Record, navigator.current)
        assertFalse(navigator.canGoBack)
        assertFalse(navigator.back())
    }

    @Test
    fun backFromAnotherTabReturnsToRecord() {
        val navigator = AppNavigator()
        navigator.selectTab(AppDestination.StagedNotesList)
        navigator.selectTab(AppDestination.Settings)

        assertEquals(listOf(AppDestination.Record, AppDestination.Settings), navigator.backStack)
        assertTrue(navigator.back())
        assertEquals(AppDestination.Record, navigator.current)
    }

    @Test
    fun innerScreensStackAndPopOneAtATime() {
        val navigator = AppNavigator()
        navigator.selectTab(AppDestination.Settings)
        navigator.open(AppDestination.Diagnostics)
        navigator.open(AppDestination.Diagnostics)

        assertFalse(navigator.current.isTab)
        navigator.back()
        assertEquals(AppDestination.Settings, navigator.current)
    }

    @Test
    fun onlyTabsCanBeSelected() {
        assertFailsWith<IllegalArgumentException> { AppNavigator().selectTab(AppDestination.OsmAccount) }
    }

    @Test
    fun aNotificationOpensItsNoteWithTheListBehindIt() {
        val navigator = AppNavigator()
        navigator.selectTab(AppDestination.Settings)

        navigator.openNote("note_1")

        assertEquals(review, navigator.current)
        navigator.back()
        assertEquals(AppDestination.StagedNotesList, navigator.current)
    }

    @Test
    fun drivingModeSitsDirectlyAboveRecord() {
        val navigator = AppNavigator()
        navigator.openNote("note_1")

        navigator.openDrivingMode()

        assertEquals(listOf(AppDestination.Record, AppDestination.DrivingMode), navigator.backStack)
    }

    @Test
    fun theBackStackSurvivesSavingAndRestoring() {
        val navigator = AppNavigator(
            listOf(
                AppDestination.Record,
                AppDestination.Settings,
                AppDestination.OsmAccount,
                AppDestination.Diagnostics,
                AppDestination.StagedNotesList,
                review,
                AppDestination.DrivingMode
            )
        )

        val restored = AppNavigator.restore(navigator.save())

        assertEquals(navigator.backStack, restored?.backStack)
    }

    @Test
    fun nothingSavedMeansNothingToRestore() {
        assertNull(AppNavigator.restore(null))
        assertNull(AppNavigator.restore(listOf("unknown screen")))
    }
}
