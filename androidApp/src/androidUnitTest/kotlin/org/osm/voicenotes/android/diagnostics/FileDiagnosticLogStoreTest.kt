package org.osm.voicenotes.android.diagnostics

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Instant
import org.junit.runner.RunWith
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.FileDiagnosticLogStore
import org.osm.voicenotes.core.platform.LogEntry
import org.osm.voicenotes.core.platform.LogLevel
import org.osm.voicenotes.core.platform.installCrashLogging
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class FileDiagnosticLogStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @BeforeTest
    fun startWithAnEmptyLog() = runBlocking {
        // The application under test has already logged its own start-up.
        FileDiagnosticLogStore(context).clear()
    }

    @AfterTest
    fun detachLog() {
        AppLog.reset()
    }

    private fun entry(message: String, level: LogLevel = LogLevel.INFO) = LogEntry(
        timestamp = Instant.parse("2026-12-22T22:20:00Z"),
        level = level,
        tag = "Test",
        message = message
    )

    @Test
    fun readsBackWhatWasWrittenIncludingStackTraces() = runBlocking {
        val store = FileDiagnosticLogStore(context)

        store.write(entry("first"))
        store.write(entry("failed\nat Some.method(Some.kt:1)", LogLevel.ERROR))

        val entries = store.readRecentEntries()
        assertEquals(listOf(entry("first"), entry("failed\nat Some.method(Some.kt:1)", LogLevel.ERROR)), entries)
        assertEquals(listOf("failed\nat Some.method(Some.kt:1)"), store.readRecentEntries(maxEntries = 1).map { it.message })
    }

    @Test
    fun rollsOverAndDiscardsTheOldestFileAtTheSizeLimit() = runBlocking {
        val store = FileDiagnosticLogStore(context, maxFileBytes = 200L)

        repeat(30) { index -> store.write(entry("message number $index")) }

        val directory = File(context.filesDir, FileDiagnosticLogStore.LOG_DIRECTORY_NAME)
        val files = directory.listFiles().orEmpty()
        assertEquals(2, files.size)
        assertTrue(files.all { it.length() <= 200L })
        val messages = store.readRecentEntries().map { it.message }
        assertEquals("message number 29", messages.last())
        assertFalse("message number 0" in messages)
    }

    @Test
    fun exportStartsWithDeviceAndPermissionFacts() = runBlocking {
        val store = FileDiagnosticLogStore(context)
        store.write(entry("exported entry"))

        val report = File(store.exportToFile()).readText()

        assertContains(report, "OSM Voice Notes diagnostic log")
        assertContains(report, "App version: ")
        assertContains(report, "Build type: ")
        assertContains(report, "Device: ")
        assertContains(report, "Android: ")
        assertContains(report, "Permissions: microphone denied, location denied")
        assertContains(report, "Current detail setting: redacted")
        assertContains(report, "I/Test: exported entry")
    }

    @Test
    fun clearRemovesEntriesAndExportedReports() = runBlocking {
        val store = FileDiagnosticLogStore(context)
        store.write(entry("to be removed"))
        val report = File(store.exportToFile())

        store.clear()

        assertTrue(store.readRecentEntries().isEmpty())
        assertFalse(report.exists())
    }

    @Test
    fun uncaughtExceptionsAreLoggedAndStillReachThePreviousHandler() = runBlocking {
        val store = FileDiagnosticLogStore(context)
        AppLog.install(store)
        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        var forwarded: Throwable? = null
        Thread.setDefaultUncaughtExceptionHandler { _, error -> forwarded = error }

        try {
            installCrashLogging()
            val crash = IllegalStateException("simulated crash")
            assertNotNull(Thread.getDefaultUncaughtExceptionHandler())
                .uncaughtException(Thread.currentThread(), crash)

            assertEquals(crash, forwarded)
            val logged = store.readRecentEntries().last()
            assertEquals(LogLevel.ERROR, logged.level)
            assertContains(logged.message, "simulated crash")
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(originalHandler)
        }
    }

    @Test
    fun exportedReportCanBeSharedThroughTheFileProvider() = runBlocking {
        val exportFile = File(FileDiagnosticLogStore(context).exportToFile())

        val chooser = DiagnosticLogSharing.buildShareIntent(context, exportFile)

        @Suppress("DEPRECATION")
        val sendIntent = assertNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        @Suppress("DEPRECATION")
        val stream = assertNotNull(sendIntent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        assertEquals("content", stream.scheme)
        assertEquals("${context.packageName}.diagnostics", stream.authority)
        assertTrue(sendIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun savingCopiesTheReportToTheChosenDocument() = runBlocking {
        val store = FileDiagnosticLogStore(context)
        store.write(entry("saved entry"))
        val exportFile = File(store.exportToFile())
        val destination = File(context.filesDir, "picked-by-user.txt")

        val saved = DiagnosticLogSharing.copyExportTo(context, exportFile, Uri.fromFile(destination))

        assertTrue(saved)
        assertEquals(exportFile.readText(), destination.readText())
    }
}
