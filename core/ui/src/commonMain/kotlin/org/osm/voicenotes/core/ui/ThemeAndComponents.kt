package org.osm.voicenotes.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.GpsConfidence
import org.osm.voicenotes.core.model.OsmEnvironment

/** The page every map credit links to, as required by the OSM tile usage policy. */
const val OSM_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"

// Material 3 roles generated from OSM green. Screens use these roles only, never their own colours.
private val OsmLightColors = lightColorScheme(
    primary = Color(0xFF2F6A3F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB1F1BB),
    onPrimaryContainer = Color(0xFF00210B),
    secondary = Color(0xFF506352),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E8D2),
    onSecondaryContainer = Color(0xFF0E1F12),
    tertiary = Color(0xFF39656F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFBDEAF6),
    onTertiaryContainer = Color(0xFF001F26),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6FBF3),
    onBackground = Color(0xFF181D18),
    surface = Color(0xFFF6FBF3),
    onSurface = Color(0xFF181D18),
    surfaceVariant = Color(0xFFE5EAE2),
    onSurfaceVariant = Color(0xFF414941),
    outline = Color(0xFF717970),
    outlineVariant = Color(0xFFC1C9BE),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F5ED),
    surfaceContainer = Color(0xFFEBEFE7),
    surfaceContainerHigh = Color(0xFFE5EAE2),
    surfaceContainerHighest = Color(0xFFDFE4DC)
)

private val OsmDarkColors = darkColorScheme(
    primary = Color(0xFF96D5A1),
    onPrimary = Color(0xFF003918),
    primaryContainer = Color(0xFF145127),
    onPrimaryContainer = Color(0xFFB1F1BB),
    secondary = Color(0xFFB7CCB7),
    onSecondary = Color(0xFF233426),
    secondaryContainer = Color(0xFF394B3B),
    onSecondaryContainer = Color(0xFFD3E8D2),
    tertiary = Color(0xFFA1CED9),
    onTertiary = Color(0xFF00363F),
    tertiaryContainer = Color(0xFF1F4D57),
    onTertiaryContainer = Color(0xFFBDEAF6),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101510),
    onBackground = Color(0xFFDFE4DC),
    surface = Color(0xFF101510),
    onSurface = Color(0xFFDFE4DC),
    surfaceVariant = Color(0xFF262B26),
    onSurfaceVariant = Color(0xFFC1C9BE),
    outline = Color(0xFF8B9389),
    outlineVariant = Color(0xFF414941),
    surfaceContainerLowest = Color(0xFF0B0F0B),
    surfaceContainerLow = Color(0xFF181D18),
    surfaceContainer = Color(0xFF1C211C),
    surfaceContainerHigh = Color(0xFF262B26),
    surfaceContainerHighest = Color(0xFF313630)
)

/** Colour roles Material 3 does not have. */
@Immutable
data class OsmExtraColors(
    val warningContainer: Color,
    val onWarningContainer: Color
)

private val OsmLightExtraColors = OsmExtraColors(Color(0xFFFFDDB3), Color(0xFF2A1800))
private val OsmDarkExtraColors = OsmExtraColors(Color(0xFF5F4100), Color(0xFFFFDDB3))

val LocalOsmExtraColors = staticCompositionLocalOf { OsmLightExtraColors }

/** 8 dp chips, 12 dp cards, 28 dp sheets; buttons are pills by Material default. */
private val OsmShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/**
 * Shared Material 3 theme that follows the system light or dark setting.
 *
 * @param paintBackground False for translucent windows (the quick capture sheet), which must let
 * the app underneath show through.
 */
@Composable
fun OsmVoiceNotesTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    paintBackground: Boolean = true,
    content: @Composable () -> Unit
) {
    val extraColors = if (darkTheme) OsmDarkExtraColors else OsmLightExtraColors
    CompositionLocalProvider(LocalOsmExtraColors provides extraColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) OsmDarkColors else OsmLightColors,
            shapes = OsmShapes
        ) {
            if (paintBackground) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    content = content
                )
            } else {
                content()
            }
        }
    }
}

/**
 * One screen of the app: a top bar (with a back arrow on inner screens), the content, and an
 * optional pinned bottom bar. Keeps everything clear of the system bars and the keyboard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OsmScreen(
    title: String,
    modifier: Modifier = Modifier,
    onBackClick: (() -> Unit)? = null,
    backContentDescription: String = "Back",
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = {
                if (onBackClick != null) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.semantics { contentDescription = backContentDescription }
                    ) {
                        Icon(OsmIcons.Back, contentDescription = null)
                    }
                }
            },
            actions = actions
        )
        val contentInsets = if (bottomBar == null) Modifier.navigationBarsPadding() else Modifier
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().then(contentInsets),
            content = content
        )
        bottomBar?.invoke()
    }
}

/** A small, non-interactive label with an optional icon. */
@Composable
fun OsmStatusChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp).height(30.dp)
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(text = label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Formats a recording length as `m:ss`. */
fun formatElapsedTime(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis / 1_000L
    val seconds = (totalSeconds % 60L).toString().padStart(2, '0')
    return "${totalSeconds / 60L}:$seconds"
}

/**
 * Accessible color-coded badge communicating horizontal GPS accuracy confidence:
 * - Primary container (`<= 10m`): High GPS confidence
 * - Warning container (`10–35m`): Moderate GPS confidence
 * - Error container (`> 35m` or missing fix): Low GPS confidence / manual pin check advised
 *
 * @param showGpsPrefix False on note cards, where only the accuracy is shown.
 * @param suffix Extra text such as "locked" while recording.
 */
@Composable
fun GpsConfidenceBadge(
    location: GeoLocation,
    modifier: Modifier = Modifier,
    showGpsPrefix: Boolean = true,
    suffix: String? = null
) {
    val meters = location.accuracyMeters.toInt()
    val prefix = if (showGpsPrefix) "GPS " else ""
    val colors = MaterialTheme.colorScheme
    val extraColors = LocalOsmExtraColors.current
    val style = when (location.confidence) {
        GpsConfidence.HIGH -> BadgeStyle(
            background = colors.primaryContainer,
            foreground = colors.onPrimaryContainer,
            label = "$prefix±$meters m",
            accessibilityDescription = "High GPS confidence, accuracy $meters meters"
        )
        GpsConfidence.MODERATE -> BadgeStyle(
            background = extraColors.warningContainer,
            foreground = extraColors.onWarningContainer,
            label = "$prefix±$meters m",
            accessibilityDescription = "Moderate GPS confidence, accuracy $meters meters"
        )
        GpsConfidence.LOW -> BadgeStyle(
            background = colors.errorContainer,
            foreground = colors.onErrorContainer,
            label = "$prefix±$meters m · check pin",
            accessibilityDescription = "Low GPS confidence, accuracy $meters meters, pin adjustment recommended"
        )
        GpsConfidence.MISSING -> BadgeStyle(
            background = colors.errorContainer,
            foreground = colors.onErrorContainer,
            label = "No GPS",
            accessibilityDescription = "Missing GPS fix, manual pin placement required on map"
        )
    }

    OsmStatusChip(
        label = listOfNotNull(style.label, suffix).joinToString(" · "),
        containerColor = style.background,
        contentColor = style.foreground,
        icon = OsmIcons.Pin.takeIf { showGpsPrefix },
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = style.accessibilityDescription
        }
    )
}

private data class BadgeStyle(
    val background: Color,
    val foreground: Color,
    val label: String,
    val accessibilityDescription: String
)

/**
 * Mandatory OpenStreetMap copyright & attribution link required by the OSM Tile & API Usage
 * Policy. Sits in a corner of the map; the touch target is larger than the visible text.
 */
@Composable
fun OsmAttributionFooter(
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    Box(
        contentAlignment = Alignment.BottomEnd,
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(role = Role.Button) {
                // A phone without a browser must not crash the review screen.
                runCatching { uriHandler.openUri(OSM_COPYRIGHT_URL) }
            }
            .semantics {
                contentDescription = "Map data copyright OpenStreetMap contributors, licensed under ODbL at openstreetmap.org/copyright"
            }
    ) {
        Text(
            text = "© OpenStreetMap contributors",
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelSmall,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier
                .background(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(topStart = 6.dp)
                )
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Top bar chip showing whether the app is targeting the safe OSM Development Sandbox or live
 * OpenStreetMap Production. Production is red.
 */
@Composable
fun OsmEnvironmentChip(
    environment: OsmEnvironment,
    modifier: Modifier = Modifier
) {
    val isProduction = environment == OsmEnvironment.PRODUCTION
    val spokenDescription = if (isProduction) {
        "Live Production mode: notes upload to public OpenStreetMap"
    } else {
        "Sandbox mode: safe testing against the OpenStreetMap development server"
    }
    val colors = MaterialTheme.colorScheme

    OsmStatusChip(
        label = if (isProduction) "Production – live" else "Sandbox",
        containerColor = if (isProduction) colors.error else colors.tertiaryContainer,
        contentColor = if (isProduction) colors.onError else colors.onTertiaryContainer,
        modifier = modifier
            .padding(end = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = spokenDescription }
    )
}
