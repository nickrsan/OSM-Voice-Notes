package org.osm.voicenotes.core.platform

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.concurrent.Volatile

/** Severity of one diagnostic log entry. */
enum class LogLevel { DEBUG, INFO, WARN, ERROR }

/**
 * One line (or multi-line stack trace) of the on-device diagnostic log.
 */
data class LogEntry(
    val timestamp: Instant,
    val level: LogLevel,
    val tag: String,
    val message: String
) {
    /**
     * Text form used in the log files and the exported report, e.g.
     * `2026-12-22T22:20:00Z I/Capture: Recording started`.
     * Continuation lines (stack traces) are indented with a tab so that they can be parsed back.
     */
    fun toLogLine(): String =
        "$timestamp ${level.name.first()}/$tag: ${message.trimEnd().replace("\n", "\n\t")}"
}

/** Destination for diagnostic entries. Implementations must be safe to call from any thread. */
interface DiagnosticLogSink {
    fun write(entry: LogEntry)
}

/**
 * A persistent [DiagnosticLogSink] whose contents can be shown in the app and exported as a file.
 */
interface DiagnosticLogStore : DiagnosticLogSink {
    /** Returns up to [maxEntries] of the newest entries, oldest first. */
    suspend fun readRecentEntries(maxEntries: Int = 500): List<LogEntry>

    /** Writes a report (device header followed by all entries) and returns its absolute path. */
    suspend fun exportToFile(): String

    /** Deletes all stored entries and any previously exported report. */
    suspend fun clear()
}

/**
 * Application-wide logging facade.
 *
 * Every message and stack trace passes through [LogRedaction.scrub] before it reaches the sink,
 * so that credentials are never stored. Entries logged before [install] are dropped.
 *
 * Note text and coordinates that are logged on purpose must be formatted with
 * [LogRedaction.noteText] and [LogRedaction.coordinates].
 */
object AppLog {
    @Volatile
    private var sink: DiagnosticLogSink? = null

    @Volatile
    private var fullDetailProvider: () -> Boolean = { false }

    /** True when the user asked for full note text and exact coordinates in the log. */
    val isFullDetailEnabled: Boolean
        get() = fullDetailProvider()

    /** Routes all further entries to [sink]. */
    fun install(sink: DiagnosticLogSink, isFullDetailEnabled: () -> Boolean = { false }) {
        this.sink = sink
        this.fullDetailProvider = isFullDetailEnabled
    }

    /** Detaches the current sink and returns to redacted mode. Intended for tests. */
    fun reset() {
        sink = null
        fullDetailProvider = { false }
    }

    fun info(tag: String, message: String) = write(LogLevel.INFO, tag, message, null)

    fun warn(tag: String, message: String, error: Throwable? = null) = write(LogLevel.WARN, tag, message, error)

    fun error(tag: String, message: String, error: Throwable? = null) = write(LogLevel.ERROR, tag, message, error)

    private fun write(level: LogLevel, tag: String, message: String, error: Throwable?) {
        val activeSink = sink ?: return
        // Logging must never break the feature that is being logged.
        runCatching {
            val fullMessage = if (error == null) message else "$message\n${error.stackTraceToString()}"
            activeSink.write(
                LogEntry(
                    timestamp = Clock.System.now(),
                    level = level,
                    tag = tag,
                    message = LogRedaction.scrub(fullMessage, fullDetail = isFullDetailEnabled)
                )
            )
        }
    }
}
