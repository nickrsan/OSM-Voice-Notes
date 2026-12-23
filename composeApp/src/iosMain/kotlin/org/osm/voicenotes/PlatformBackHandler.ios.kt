package org.osm.voicenotes

import androidx.compose.runtime.Composable

/** iOS has no system back button; the screens' own back arrows are used. */
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
