package org.osm.voicenotes.android.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.CapturePermissionController
import org.osm.voicenotes.core.platform.CapturePermissionStatus

/**
 * Android [CapturePermissionController]. Only an activity can show permission dialogs, so each
 * activity that starts recordings calls [attach] in `onCreate`; requests go to the newest one.
 */
class ActivityCapturePermissionController(context: Context) : CapturePermissionController {

    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val _status = MutableStateFlow(readStatus())
    override val status: StateFlow<CapturePermissionStatus> = _status.asStateFlow()

    /** Launchers of the living activities, most recently used last. */
    private val launchers = mutableListOf<ActivityResultLauncher<Array<String>>>()

    private val requestMutex = Mutex()
    private var pendingRequest: CompletableDeferred<Unit>? = null

    fun attach(activity: ComponentActivity) {
        // The key is stable per activity class, so a result still arrives after rotation.
        val launcher = activity.activityResultRegistry.register(
            "capture_permissions_${activity.javaClass.name}",
            activity,
            ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            AppLog.info("Permissions", "Permission dialog result: ${describe(results)}")
            pendingRequest?.complete(Unit)
        }
        launchers.add(launcher)

        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                launchers.remove(launcher)
                launchers.add(launcher)
                // The user may be returning from the system settings.
                _status.value = readStatus()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                launchers.remove(launcher)
            }
        })
        _status.value = readStatus()
    }

    override suspend fun requestCapturePermissions(): CapturePermissionStatus = requestMutex.withLock {
        val missing = missingPermissions()
        val launcher = launchers.lastOrNull()
        if (missing.isNotEmpty() && launcher != null) {
            val result = CompletableDeferred<Unit>()
            pendingRequest = result
            launcher.launch(missing.toTypedArray())
            if (Manifest.permission.POST_NOTIFICATIONS in missing) {
                preferences.edit().putBoolean(KEY_NOTIFICATIONS_REQUESTED, true).apply()
            }
            result.await()
            pendingRequest = null
        }
        readStatus().also { _status.value = it }
    }

    override fun openAppPermissionSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", appContext.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
            .onFailure { AppLog.warn("Permissions", "Unable to open the app settings", it) }
    }

    /** Microphone and location are asked whenever missing; notifications only the first time. */
    private fun missingPermissions(): List<String> {
        val current = readStatus()
        return buildList {
            if (!current.microphoneGranted) add(Manifest.permission.RECORD_AUDIO)
            if (!current.locationGranted) {
                // Android requires both to be requested together to offer "precise".
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            val canAskForNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !preferences.getBoolean(KEY_NOTIFICATIONS_REQUESTED, false)
            if (!current.notificationsGranted && canAskForNotifications) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun readStatus() = CapturePermissionStatus(
        microphoneGranted = isGranted(Manifest.permission.RECORD_AUDIO),
        locationGranted = isGranted(Manifest.permission.ACCESS_FINE_LOCATION) ||
            isGranted(Manifest.permission.ACCESS_COARSE_LOCATION),
        notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            isGranted(Manifest.permission.POST_NOTIFICATIONS)
    )

    private fun isGranted(permission: String): Boolean =
        appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun describe(results: Map<String, Boolean>): String =
        results.entries.joinToString { (permission, granted) ->
            "${permission.substringAfterLast('.')}=${if (granted) "granted" else "denied"}"
        }

    private companion object {
        const val PREFERENCES_NAME = "osm_voice_notes_permissions"
        const val KEY_NOTIFICATIONS_REQUESTED = "notifications_requested"
    }
}
