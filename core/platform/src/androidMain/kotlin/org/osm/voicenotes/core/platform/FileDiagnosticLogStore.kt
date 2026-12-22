package org.osm.voicenotes.core.platform

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import java.io.File

/**
 * Android [DiagnosticLogStore] keeping two rolling text files in app-private storage and
 * mirroring every entry to Logcat.
 *
 * Writes are synchronous so that the last entry of a crash is on disk before the process dies.
 */
class FileDiagnosticLogStore(
    context: Context,
    private val maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
    private val isFullDetailEnabled: () -> Boolean = { false }
) : DiagnosticLogStore {

    private val appContext = context.applicationContext
    private val fileLock = Any()

    private val logDirectory: File
        get() = File(appContext.filesDir, LOG_DIRECTORY_NAME).apply { mkdirs() }

    private val currentFile: File
        get() = File(logDirectory, CURRENT_FILE_NAME)

    private val previousFile: File
        get() = File(logDirectory, PREVIOUS_FILE_NAME)

    /** The only folder exposed through the app's `FileProvider`. */
    private val exportDirectory: File
        get() = File(appContext.cacheDir, EXPORT_DIRECTORY_NAME).apply { mkdirs() }

    override fun write(entry: LogEntry) {
        Log.println(logcatPriority(entry.level), "$LOGCAT_TAG_PREFIX${entry.tag}", entry.message)

        val line = entry.toLogLine() + "\n"
        synchronized(fileLock) {
            runCatching {
                if (currentFile.length() + line.toByteArray().size > maxFileBytes) {
                    rollFiles()
                }
                currentFile.appendText(line)
            }.onFailure { error ->
                Log.e("${LOGCAT_TAG_PREFIX}Log", "Unable to write diagnostic log", error)
            }
        }
    }

    override suspend fun readRecentEntries(maxEntries: Int): List<LogEntry> = withContext(Dispatchers.IO) {
        parseEntries(readAllText()).takeLast(maxEntries)
    }

    override suspend fun exportToFile(): String = withContext(Dispatchers.IO) {
        // Keep only the newest report, so that old copies do not pile up in the cache.
        exportDirectory.listFiles()?.forEach { it.delete() }

        val exportedAt = Clock.System.now()
        val fileStamp = exportedAt.toString().substringBefore('.').removeSuffix("Z").replace(":", "")
        val exportFile = File(exportDirectory, "osm-voice-notes-log-$fileStamp.txt")
        exportFile.writeText(buildReportHeader(exportedAt) + "\n" + readAllText())
        exportFile.absolutePath
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(fileLock) {
            currentFile.delete()
            previousFile.delete()
        }
        exportDirectory.listFiles()?.forEach { it.delete() }
        Unit
    }

    /** Drops the older file and starts a new one. Must be called while holding [fileLock]. */
    private fun rollFiles() {
        previousFile.delete()
        currentFile.renameTo(previousFile)
    }

    private fun readAllText(): String = synchronized(fileLock) {
        listOf(previousFile, currentFile)
            .filter { it.exists() }
            .joinToString(separator = "") { it.readText() }
    }

    private fun parseEntries(text: String): List<LogEntry> {
        val entries = mutableListOf<LogEntry>()
        text.lineSequence().forEach { line ->
            if (line.startsWith("\t")) {
                // Continuation of the previous entry, e.g. a stack trace frame.
                val previous = entries.removeLastOrNull() ?: return@forEach
                entries.add(previous.copy(message = previous.message + "\n" + line.removePrefix("\t")))
            } else {
                parseFirstLine(line)?.let(entries::add)
            }
        }
        return entries
    }

    private fun parseFirstLine(line: String): LogEntry? {
        val match = ENTRY_PATTERN.matchEntire(line) ?: return null
        val (timestamp, levelLetter, tag, message) = match.destructured
        return runCatching {
            LogEntry(
                timestamp = Instant.parse(timestamp),
                level = LogLevel.entries.first { it.name.startsWith(levelLetter) },
                tag = tag,
                message = message
            )
        }.getOrNull()
    }

    /** Facts about the build and device that are needed to interpret a log. */
    private fun buildReportHeader(exportedAt: Instant): String {
        val packageInfo = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        }.getOrNull()
        val isDebugBuild = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val locationAccess = when {
            isGranted(Manifest.permission.ACCESS_FINE_LOCATION) -> "precise"
            isGranted(Manifest.permission.ACCESS_COARSE_LOCATION) -> "approximate"
            else -> "denied"
        }
        val notificationAccess = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> "not required"
            isGranted(Manifest.permission.POST_NOTIFICATIONS) -> "granted"
            else -> "denied"
        }
        val microphoneAccess = if (isGranted(Manifest.permission.RECORD_AUDIO)) "granted" else "denied"

        return buildString {
            appendLine("OSM Voice Notes diagnostic log")
            appendLine("Exported: $exportedAt")
            appendLine("App version: ${packageInfo?.versionName ?: "unknown"}")
            appendLine("Build type: ${if (isDebugBuild) "debug" else "release"}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Permissions: microphone $microphoneAccess, location $locationAccess, notifications $notificationAccess")
            appendLine("Current detail setting: ${if (isFullDetailEnabled()) "full" else "redacted"}")
        }
    }

    private fun isGranted(permission: String): Boolean =
        appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun logcatPriority(level: LogLevel): Int = when (level) {
        LogLevel.DEBUG -> Log.DEBUG
        LogLevel.INFO -> Log.INFO
        LogLevel.WARN -> Log.WARN
        LogLevel.ERROR -> Log.ERROR
    }

    companion object {
        const val LOG_DIRECTORY_NAME = "diagnostics"
        const val EXPORT_DIRECTORY_NAME = "diagnostics_export"
        const val CURRENT_FILE_NAME = "diagnostics.log"
        const val PREVIOUS_FILE_NAME = "diagnostics.1.log"
        const val DEFAULT_MAX_FILE_BYTES = 512L * 1024L
        private const val LOGCAT_TAG_PREFIX = "OsmVoiceNotes/"
        private val ENTRY_PATTERN = Regex("(\\S+Z) ([DIWE])/([^:]+): (.*)")
    }
}

/**
 * Records uncaught exceptions in the diagnostic log, then hands them to the previously installed
 * handler so that Android still reports the crash as usual.
 */
fun installCrashLogging() {
    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        AppLog.error("Crash", "Uncaught exception on thread ${thread.name}", error)
        previousHandler?.uncaughtException(thread, error)
    }
}
