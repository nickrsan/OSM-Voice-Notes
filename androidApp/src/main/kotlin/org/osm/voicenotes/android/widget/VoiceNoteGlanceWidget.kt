package org.osm.voicenotes.android.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.Text
import org.osm.voicenotes.android.VoiceCaptureActivity
import org.osm.voicenotes.android.intent.VoiceCaptureIntentParser
import org.osm.voicenotes.core.model.CaptureSource

/**
 * Home Screen Glance App Widget providing a large one-tap microphone trigger
 * to capture an OpenStreetMap Voice Note without opening the full map UI.
 */
class VoiceNoteGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val captureIntent = Intent(context, VoiceCaptureActivity::class.java).apply {
            action = VoiceCaptureIntentParser.ACTION_CAPTURE_VOICE_NOTE
            putExtra(
                VoiceCaptureIntentParser.EXTRA_CAPTURE_SOURCE,
                CaptureSource.HOME_WIDGET.name
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        provideContent {
            GlanceTheme {
                WidgetContent(captureIntent = captureIntent)
            }
        }
    }

    @Composable
    private fun WidgetContent(captureIntent: Intent) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            Text(text = "OpenStreetMap Voice Notes")
            Button(
                text = "Mic: Capture Voice Note",
                onClick = actionStartActivity(captureIntent)
            )
        }
    }
}

/**
 * BroadcastReceiver registered in `AndroidManifest.xml` for [VoiceNoteGlanceWidget].
 */
class VoiceNoteGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = VoiceNoteGlanceWidget()
}
