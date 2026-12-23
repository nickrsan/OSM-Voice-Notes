package org.osm.voicenotes.android.shortcut

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.osm.voicenotes.android.MainActivity
import org.osm.voicenotes.android.VoiceCaptureActivity
import org.osm.voicenotes.android.intent.VoiceCaptureIntentParser
import org.osm.voicenotes.core.model.CaptureSource
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/**
 * The ways into the app from the launcher: two app-drawer icons and their long-press shortcuts,
 * read from the merged manifest and from what the application publishes at start.
 */
@RunWith(RobolectricTestRunner::class)
class LauncherEntryPointsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val packageManager = context.packageManager
    private val mainActivity = ComponentName(context, MainActivity::class.java)
    private val recordNoteAlias =
        ComponentName(context.packageName, "org.osm.voicenotes.android.RecordNoteLauncherAlias")

    private fun publishedShortcuts(): List<ShortcutInfo> {
        AppShortcutPublisher.publish(context)
        return context.getSystemService(ShortcutManager::class.java).dynamicShortcuts
    }

    @Test
    fun theLauncherShowsTheAppAndRecordNote() {
        val launcherIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(context.packageName)

        val entries = packageManager.queryIntentActivities(launcherIntent, 0)
            .associate { it.activityInfo.name to it.loadLabel(packageManager).toString() }

        assertEquals("OSM Voice Notes", entries[mainActivity.className])
        assertEquals("Record Note", entries[recordNoteAlias.className])
    }

    @Test
    fun recordNoteOpensTheCaptureScreenInItsOwnTask() {
        val alias = packageManager.getActivityInfo(recordNoteAlias, 0)
        val main = packageManager.getActivityInfo(mainActivity, 0)

        assertEquals(VoiceCaptureActivity::class.java.name, alias.targetActivity)
        // Sharing a task would let one icon reopen whatever the other icon left on screen.
        val capture = packageManager.getActivityInfo(ComponentName(context, VoiceCaptureActivity::class.java), 0)
        assertNotEquals(main.taskAffinity, capture.taskAffinity)
        assertEquals(android.content.pm.ActivityInfo.LAUNCH_SINGLE_TOP, capture.launchMode)
    }

    @Test
    fun theDeadAssistantDeclarationsAreGone() {
        val main = packageManager.getActivityInfo(mainActivity, PackageManager.GET_META_DATA)

        assertNull(main.metaData?.get("android.app.shortcuts"))
        assertEquals(0, context.resources.getIdentifier("shortcuts", "xml", context.packageName))
    }

    @Test
    fun bothIconsOfferRecordNoteAndDrivingMode() {
        val labelsByIcon = publishedShortcuts()
            .groupBy({ it.activity?.className }, { it.shortLabel.toString() })

        assertEquals(setOf("Record note", "Driving mode"), labelsByIcon[mainActivity.className]?.toSet())
        assertEquals(setOf("Record note", "Driving mode"), labelsByIcon[recordNoteAlias.className]?.toSet())
    }

    @Test
    fun theShortcutsPointAtTheInstalledPackage() {
        val shortcuts = publishedShortcuts().associateBy { it.id }

        val record = requireNotNull(shortcuts["record_note"]?.intent)
        assertEquals(ComponentName(context, VoiceCaptureActivity::class.java), record.component)
        assertEquals(
            CaptureSource.APP_SHORTCUT,
            VoiceCaptureIntentParser.parse(record).captureSource
        )

        val driving = requireNotNull(shortcuts["driving_mode"]?.intent)
        assertEquals(mainActivity, driving.component)
        assertEquals(AppShortcutPublisher.ACTION_DRIVING_MODE, driving.action)
    }
}
