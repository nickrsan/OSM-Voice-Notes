package org.osm.voicenotes.android

import android.app.Application
import android.content.Context
import org.osm.voicenotes.android.shortcut.AppShortcutPublisher
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.FileDiagnosticLogStore
import org.osm.voicenotes.core.platform.installCrashLogging

/**
 * Process-wide entry point: starts diagnostic logging and crash capture before any screen or
 * worker runs, and owns the shared [AndroidAppGraph].
 */
class OsmVoiceNotesApplication : Application() {

    lateinit var graph: AndroidAppGraph
        private set

    override fun onCreate() {
        super.onCreate()

        val logStore = FileDiagnosticLogStore(
            context = this,
            isFullDetailEnabled = { graph.isDiagnosticFullDetailEnabled }
        )
        graph = AndroidAppGraph(context = this, diagnosticLogStore = logStore)

        AppLog.install(logStore, isFullDetailEnabled = { graph.isDiagnosticFullDetailEnabled })
        installCrashLogging()
        AppLog.info("App", "Process started")
        AppShortcutPublisher.publish(this)
    }
}

/** The shared object graph of the running app. */
val Context.appGraph: AndroidAppGraph
    get() = (applicationContext as OsmVoiceNotesApplication).graph
