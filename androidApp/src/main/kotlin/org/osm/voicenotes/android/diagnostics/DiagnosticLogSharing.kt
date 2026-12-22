package org.osm.voicenotes.android.diagnostics

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import org.osm.voicenotes.core.platform.AppLog
import java.io.File

/**
 * Hands an exported diagnostic report to Android: either to the share sheet or to a file the
 * user picked. Neither route needs a storage permission.
 */
object DiagnosticLogSharing {

    private const val MIME_TYPE = "text/plain"

    /** Matches the `FileProvider` authority declared in the manifest. */
    fun fileProviderAuthority(context: Context): String = "${context.packageName}.diagnostics"

    /** Builds the share-sheet intent, granting the chosen app read access to this one file. */
    fun buildShareIntent(context: Context, exportFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(context, fileProviderAuthority(context), exportFile)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, exportFile.name)
            clipData = ClipData.newRawUri(exportFile.name, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share diagnostic log").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Copies the report into the document the user created. Returns false if that failed. */
    fun copyExportTo(context: Context, exportFile: File, destination: Uri): Boolean =
        runCatching {
            val output = requireNotNull(context.contentResolver.openOutputStream(destination)) {
                "The chosen location cannot be written"
            }
            output.use { stream ->
                exportFile.inputStream().use { input -> input.copyTo(stream) }
            }
        }.onFailure { error ->
            AppLog.warn("Diagnostics", "Unable to save the log", error)
        }.isSuccess
}
