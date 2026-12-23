package org.osm.voicenotes.android.intent

import android.content.Intent
import org.osm.voicenotes.AppNavigator
import org.osm.voicenotes.android.shortcut.AppShortcutPublisher
import org.osm.voicenotes.core.platform.AndroidCaptureNotificationManager

/**
 * Moves the main screen to wherever an incoming intent asks to go. Intents that ask for no
 * particular screen (the launcher icon, the sign-in redirect) leave the navigator as it is.
 */
object ScreenRequestRouter {

    fun openRequestedScreen(incoming: Intent?, navigator: AppNavigator) {
        when (incoming?.action) {
            // A tap on a note's notification, or "Review note" in the quick sheet.
            AndroidCaptureNotificationManager.ACTION_REVIEW_NOTE -> {
                val noteId = incoming.getStringExtra(AndroidCaptureNotificationManager.EXTRA_NOTE_ID)
                if (!noteId.isNullOrBlank()) navigator.openNote(noteId)
            }
            // The "Driving mode" long-press shortcut.
            AppShortcutPublisher.ACTION_DRIVING_MODE -> navigator.openDrivingMode()
        }
    }
}
