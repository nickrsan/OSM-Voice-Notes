package org.osm.voicenotes.android.tile

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.osm.voicenotes.android.VoiceCaptureActivity
import org.osm.voicenotes.android.intent.VoiceCaptureIntentParser
import org.osm.voicenotes.core.model.CaptureSource

/**
 * Android Quick Settings Tile (`TileService`) allowing cyclists, pedestrians, and drivers
 * to trigger a hands-free OpenStreetMap Voice Note with a single tap from the notification shade.
 */
class VoiceNoteTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "OSM Voice Note"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = "Tap to capture"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val captureIntent = Intent(this, VoiceCaptureActivity::class.java).apply {
            action = VoiceCaptureIntentParser.ACTION_CAPTURE_VOICE_NOTE
            putExtra(
                VoiceCaptureIntentParser.EXTRA_CAPTURE_SOURCE,
                CaptureSource.QUICK_SETTINGS_TILE.name
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                1001,
                captureIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(captureIntent)
        }
    }
}
