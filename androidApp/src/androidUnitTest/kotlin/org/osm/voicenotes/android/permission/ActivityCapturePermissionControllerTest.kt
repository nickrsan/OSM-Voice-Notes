package org.osm.voicenotes.android.permission

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ActivityCapturePermissionControllerTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    private fun attachedActivity(controller: ActivityCapturePermissionController): ComponentActivity {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).create()
        controller.attach(activityController.get())
        return activityController.start().resume().get()
    }

    /** Answers the open permission dialog, granting [granted], and returns what had been asked. */
    private fun TestScope.answerDialog(activity: ComponentActivity, vararg granted: String): List<String> {
        val request = assertNotNull(shadowOf(activity).lastRequestedPermission)
        val asked = request.requestedPermissions.toList()
        shadowOf(application).grantPermissions(*granted)
        val results = asked.map {
            if (it in granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        }
        activity.onRequestPermissionsResult(request.requestCode, asked.toTypedArray(), results.toIntArray())
        runCurrent()
        return asked
    }

    @Test
    fun asksForMicrophoneLocationAndNotificationsAndReportsTheAnswer() = runTest {
        val controller = ActivityCapturePermissionController(application)
        val activity = attachedActivity(controller)

        val request = async { controller.requestCapturePermissions() }
        runCurrent()
        val asked = answerDialog(activity, Manifest.permission.RECORD_AUDIO)

        assertEquals(
            listOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS
            ),
            asked
        )
        val status = request.await()
        assertTrue(status.microphoneGranted)
        assertFalse(status.locationGranted)
        assertEquals(status, controller.status.value)
    }

    @Test
    fun asksForNotificationsOnlyOnce() = runTest {
        val controller = ActivityCapturePermissionController(application)
        val activity = attachedActivity(controller)
        val first = async { controller.requestCapturePermissions() }
        runCurrent()
        answerDialog(activity, Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION)
        first.await()

        val second = async { controller.requestCapturePermissions() }
        runCurrent()

        // Nothing essential is missing, so no dialog is opened and the call returns at once.
        assertTrue(second.isCompleted)
        assertFalse(second.await().notificationsGranted)
    }

    @Test
    fun approximateLocationIsEnoughToNotAskAgain() = runTest {
        shadowOf(application).grantPermissions(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
        val controller = ActivityCapturePermissionController(application)
        attachedActivity(controller)

        val status = controller.requestCapturePermissions()

        assertTrue(status.locationGranted)
    }

    @Test
    fun opensTheSystemSettingsForThisApp() {
        val controller = ActivityCapturePermissionController(application)

        controller.openAppPermissionSettings()

        val started = assertNotNull(shadowOf(application).nextStartedActivity)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, started.action)
        assertEquals("package:${application.packageName}", started.dataString)
    }
}
