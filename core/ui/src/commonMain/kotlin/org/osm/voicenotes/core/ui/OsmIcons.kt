package org.osm.voicenotes.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The few icons the app needs, drawn here (24 dp grid, Material glyph shapes) so that the large
 * `material-icons-extended` library is not shipped in the APK.
 */
object OsmIcons {
    val Mic: ImageVector by lazy {
        icon("Mic", "M12 14a3 3 0 0 0 3-3V5a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.9V21h2v-3.1A7 7 0 0 0 19 11z")
    }
    val Stop: ImageVector by lazy { icon("Stop", "M6 6h12v12H6z") }
    val NotesList: ImageVector by lazy { icon("NotesList", "M4 6h16v2H4zm0 5h16v2H4zm0 5h10v2H4z") }
    val Settings: ImageVector by lazy {
        icon("Settings", "M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z")
    }
    val Back: ImageVector by lazy { icon("Back", "M20 11H7.8l5.6-5.6L12 4l-8 8 8 8 1.4-1.4L7.8 13H20z") }
    val Play: ImageVector by lazy { icon("Play", "M8 5v14l11-7z") }
    val Pause: ImageVector by lazy { icon("Pause", "M6 5h4v14H6zM14 5h4v14h-4z") }
    val Car: ImageVector by lazy {
        icon("Car", "M18.9 6c-.2-.6-.7-1-1.4-1h-11c-.7 0-1.2.4-1.4 1L3 12v8c0 .6.4 1 1 1h1c.6 0 1-.4 1-1v-1h12v1c0 .6.4 1 1 1h1c.6 0 1-.4 1-1v-8l-2.1-6zM6.5 16a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm11 0a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zM5 11l1.5-4.5h11L19 11H5z")
    }
    val Close: ImageVector by lazy {
        icon("Close", "M19 6.4 17.6 5 12 10.6 6.4 5 5 6.4l5.6 5.6L5 17.6 6.4 19l5.6-5.6 5.6 5.6 1.4-1.4-5.6-5.6z")
    }
    val Share: ImageVector by lazy {
        icon("Share", "M18 16.1c-.8 0-1.4.3-2 .8l-7.1-4.2a3 3 0 0 0 0-1.4L16 7.2A3 3 0 1 0 15 5c0 .2 0 .5.1.7L8 9.8a3 3 0 1 0 0 4.4l7.1 4.2-.1.6a2.9 2.9 0 1 0 3-2.9z")
    }
    val Pin: ImageVector by lazy {
        icon("Pin", "M12 2a7 7 0 0 0-7 7c0 5.2 7 13 7 13s7-7.8 7-13a7 7 0 0 0-7-7zm0 9.5a2.5 2.5 0 1 1 0-5 2.5 2.5 0 0 1 0 5z")
    }
    val User: ImageVector by lazy {
        icon("User", "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm0 2c-2.7 0-8 1.3-8 4v2h16v-2c0-2.7-5.3-4-8-4z")
    }
    val ChevronRight: ImageVector by lazy { icon("ChevronRight", "M10 6 8.6 7.4l4.6 4.6-4.6 4.6L10 18l6-6z") }
    val ChevronDown: ImageVector by lazy { icon("ChevronDown", "M16.6 8.6 12 13.2 7.4 8.6 6 10l6 6 6-6z") }
    val ArrowUp: ImageVector by lazy { icon("ArrowUp", "m4 12 1.4 1.4L11 7.8V20h2V7.8l5.6 5.6L20 12l-8-8z") }
    val Delete: ImageVector by lazy {
        icon("Delete", "M6 19a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z")
    }
    val Upload: ImageVector by lazy { icon("Upload", "M9 16h6v-6h4l-7-7-7 7h4zm-4 2h14v2H5z") }
    val Document: ImageVector by lazy {
        icon("Document", "M14 2H6a2 2 0 0 0-2 2v16c0 1.1.9 2 2 2h12a2 2 0 0 0 2-2V8l-6-6zm2 16H8v-2h8v2zm0-4H8v-2h8v2zm-3-5V3.5L18.5 9H13z")
    }

    /** The fill colour is a placeholder: `Icon` tints it with the content colour. */
    private fun icon(name: String, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(pathData = addPathNodes(pathData), fill = SolidColor(Color.Black)).build()
}
