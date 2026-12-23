package org.osm.voicenotes.android.shortcut

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import org.osm.voicenotes.android.MainActivity
import org.osm.voicenotes.android.R
import org.osm.voicenotes.android.VoiceCaptureActivity
import org.osm.voicenotes.android.intent.VoiceCaptureIntentParser
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.platform.AppLog

/**
 * Publishes the "Record note" and "Driving mode" long-press shortcuts.
 *
 * They are published at run time, not declared in XML, because an XML shortcut has to name the
 * package and the debug build is installed under a different one.
 */
object AppShortcutPublisher {
    const val ACTION_DRIVING_MODE = "org.osm.voicenotes.action.DRIVING_MODE"

    /** The launcher alias declared in `AndroidManifest.xml`. */
    private const val RECORD_NOTE_ALIAS = "org.osm.voicenotes.android.RecordNoteLauncherAlias"

    fun publish(context: Context) {
        runCatching {
            // A shortcut shows under one launcher icon only, so each icon gets its own pair.
            val appIcon = ComponentName(context, MainActivity::class.java)
            val recordIcon = ComponentName(context.packageName, RECORD_NOTE_ALIAS)
            val shortcuts = shortcutsFor(context, appIcon, idSuffix = "") +
                shortcutsFor(context, recordIcon, idSuffix = "_from_record_icon")
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }.onFailure { error ->
            AppLog.warn("Shortcuts", "Unable to publish the launcher shortcuts", error)
        }
    }

    private fun shortcutsFor(context: Context, launcherIcon: ComponentName, idSuffix: String) = listOf(
        ShortcutInfoCompat.Builder(context, "record_note$idSuffix")
            .setActivity(launcherIcon)
            .setShortLabel(context.getString(R.string.shortcut_record_note))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_record_note))
            .setRank(0)
            .setIntent(
                Intent(context, VoiceCaptureActivity::class.java)
                    .setAction(VoiceCaptureIntentParser.ACTION_CAPTURE_VOICE_NOTE)
                    .putExtra(VoiceCaptureIntentParser.EXTRA_CAPTURE_SOURCE, CaptureSource.APP_SHORTCUT.name)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            .build(),
        ShortcutInfoCompat.Builder(context, "driving_mode$idSuffix")
            .setActivity(launcherIcon)
            .setShortLabel(context.getString(R.string.shortcut_driving_mode))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_driving_mode))
            .setRank(1)
            .setIntent(
                Intent(context, MainActivity::class.java)
                    .setAction(ACTION_DRIVING_MODE)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            .build()
    )
}
