package org.osm.voicenotes.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.GpsConfidence
import org.osm.voicenotes.core.model.OsmEnvironment

private val HighContrastLightColors = lightColorScheme(
    primary = Color(0xFF0B5E28),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6F5DF),
    onPrimaryContainer = Color(0xFF032910),
    secondary = Color(0xFF004E8C),
    onSecondary = Color.White,
    error = Color(0xFFB3261E),
    onError = Color.White,
    background = Color(0xFFFDFDFD),
    onBackground = Color(0xFF111411),
    surface = Color.White,
    onSurface = Color(0xFF111411)
)

private val HighContrastDarkColors = darkColorScheme(
    primary = Color(0xFF66E28F),
    onPrimary = Color(0xFF022B10),
    primaryContainer = Color(0xFF0E4A22),
    onPrimaryContainer = Color(0xFFD6F5DF),
    secondary = Color(0xFF8CC8FF),
    onSecondary = Color(0xFF002A4D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    background = Color(0xFF0D110E),
    onBackground = Color(0xFFF2F5F2),
    surface = Color(0xFF161C18),
    onSurface = Color(0xFFF2F5F2)
)

/**
 * Shared Compose Multiplatform theme supporting WCAG AAA high-contrast outdoor mode
 * and Eyes-Free dark field capture mode.
 */
@Composable
fun OsmVoiceNotesTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) HighContrastDarkColors else HighContrastLightColors
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

/**
 * Accessible color-coded badge communicating horizontal GPS accuracy confidence:
 * - Green (`<= 10m`): High GPS confidence
 * - Amber (`10–35m`): Moderate GPS confidence
 * - Red (`> 35m` or missing fix): Low GPS confidence / manual pin check advised
 */
@Composable
fun GpsConfidenceBadge(
    location: GeoLocation,
    modifier: Modifier = Modifier
) {
    val confidence = location.confidence
    val (badgeColor, textColor, labelText, spokenDescription) = when (confidence) {
        GpsConfidence.HIGH -> BadgeStyle(
            background = Color(0xFF137333),
            foreground = Color.White,
            label = "GPS ±${location.accuracyMeters.toInt()}m (High)",
            accessibilityDescription = "High GPS confidence, accuracy ${location.accuracyMeters.toInt()} meters"
        )
        GpsConfidence.MODERATE -> BadgeStyle(
            background = Color(0xFFB06000),
            foreground = Color.White,
            label = "GPS ±${location.accuracyMeters.toInt()}m (Moderate)",
            accessibilityDescription = "Moderate GPS confidence, accuracy ${location.accuracyMeters.toInt()} meters"
        )
        GpsConfidence.LOW -> BadgeStyle(
            background = Color(0xFFC5221F),
            foreground = Color.White,
            label = "GPS ±${location.accuracyMeters.toInt()}m (Check Pin)",
            accessibilityDescription = "Low GPS confidence, accuracy ${location.accuracyMeters.toInt()} meters, pin adjustment recommended"
        )
        GpsConfidence.MISSING -> BadgeStyle(
            background = Color(0xFF8C1D18),
            foreground = Color.White,
            label = "GPS Missing (Place Pin Manually)",
            accessibilityDescription = "Missing GPS fix, manual pin placement required on map"
        )
    }

    Surface(
        color = badgeColor,
        contentColor = textColor,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.semantics {
            contentDescription = spokenDescription
        }
    ) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

private data class BadgeStyle(
    val background: Color,
    val foreground: Color,
    val label: String,
    val accessibilityDescription: String
)

/**
 * Mandatory OpenStreetMap copyright & attribution bar required by the OSM Tile & API Usage Policy.
 */
@Composable
fun OsmAttributionFooter(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xE6111411))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics {
                contentDescription = "Map data copyright OpenStreetMap contributors, licensed under ODbL at openstreetmap.org/copyright"
            }
    ) {
        Text(
            text = "© OpenStreetMap contributors (https://www.openstreetmap.org/copyright)",
            color = Color.White,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

/**
 * Prominent banner alerting the user whether the app is targeting the safe OSM Development Sandbox
 * or live OpenStreetMap Production.
 */
@Composable
fun OsmEnvironmentBanner(
    environment: OsmEnvironment,
    modifier: Modifier = Modifier
) {
    val isProduction = environment == OsmEnvironment.PRODUCTION
    val bgColor = if (isProduction) Color(0xFFB3261E) else Color(0xFF004E8C)
    val bannerText = if (isProduction) {
        "LIVE PRODUCTION MODE: Notes upload to public OpenStreetMap (openstreetmap.org)"
    } else {
        "SANDBOX MODE: Safe testing against master.apis.dev.openstreetmap.org"
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 36.dp)
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics {
                contentDescription = bannerText
            }
    ) {
        Text(
            text = bannerText,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
