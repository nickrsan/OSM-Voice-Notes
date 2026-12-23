package org.osm.voicenotes

import androidx.compose.runtime.Composable

/** Runs [onBack] for the system back gesture while [enabled]. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
