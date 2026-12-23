package org.osm.voicenotes.android.intent

import android.content.Intent
import org.junit.runner.RunWith
import org.osm.voicenotes.AppDestination
import org.osm.voicenotes.AppNavigator
import org.osm.voicenotes.android.shortcut.AppShortcutPublisher
import org.osm.voicenotes.core.platform.AndroidCaptureNotificationManager
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Which screen the main activity shows for each kind of intent it receives.
 */
@RunWith(RobolectricTestRunner::class)
class ScreenRequestRouterTest {

    private val navigator = AppNavigator()

    @Test
    fun theDrivingModeShortcutOpensDrivingModeAboveRecord() {
        navigator.selectTab(AppDestination.Settings)

        ScreenRequestRouter.openRequestedScreen(Intent(AppShortcutPublisher.ACTION_DRIVING_MODE), navigator)

        assertEquals(listOf(AppDestination.Record, AppDestination.DrivingMode), navigator.backStack)
    }

    @Test
    fun aNoteNotificationOpensThatNote() {
        val tap = Intent(AndroidCaptureNotificationManager.ACTION_REVIEW_NOTE)
            .putExtra(AndroidCaptureNotificationManager.EXTRA_NOTE_ID, "note_1")

        ScreenRequestRouter.openRequestedScreen(tap, navigator)

        assertEquals(AppDestination.NoteReviewDetail("note_1"), navigator.current)
    }

    @Test
    fun otherIntentsLeaveTheCurrentScreen() {
        navigator.selectTab(AppDestination.Settings)

        ScreenRequestRouter.openRequestedScreen(Intent(Intent.ACTION_MAIN), navigator)
        ScreenRequestRouter.openRequestedScreen(
            Intent(AndroidCaptureNotificationManager.ACTION_REVIEW_NOTE),
            navigator
        )
        ScreenRequestRouter.openRequestedScreen(null, navigator)

        assertEquals(AppDestination.Settings, navigator.current)
    }
}
