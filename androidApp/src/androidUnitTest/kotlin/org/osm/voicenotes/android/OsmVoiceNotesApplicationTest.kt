package org.osm.voicenotes.android

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.osm.voicenotes.core.platform.AppLog
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Checks the process-wide setup declared in the manifest. The database is deliberately not
 * opened here: its native SQLite library is only set up for the `:core:database` tests.
 */
@RunWith(RobolectricTestRunner::class)
class OsmVoiceNotesApplicationTest {

    private val application: OsmVoiceNotesApplication = ApplicationProvider.getApplicationContext()

    @AfterTest
    fun detachLog() {
        AppLog.reset()
    }

    @Test
    fun startsLoggingAndSharesOneSetOfPlatformServices() = runBlocking {
        val graph = application.appGraph

        assertSame(graph, application.graph)
        assertSame(graph.platformServices, application.appGraph.platformServices)
        val entries = graph.platformServices.diagnosticLogStore.readRecentEntries()
        assertTrue(entries.any { it.message == "Process started" })
    }

    @Test
    fun fullDetailFollowsTheStoredSetting() = runBlocking {
        val graph = application.appGraph
        assertFalse(AppLog.isFullDetailEnabled)

        graph.platformServices.settingsStorage.updateSettings { it.copy(diagnosticFullDetailEnabled = true) }

        assertTrue(AppLog.isFullDetailEnabled)
    }
}
