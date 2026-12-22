package org.osm.voicenotes.core.platform

import kotlin.math.log10

/** Largest value of a 16-bit audio sample, which is what recorders report as full scale. */
private const val FULL_SCALE_AMPLITUDE = 32_767.0

/** Levels this far below full scale are shown as silence. */
private const val DYNAMIC_RANGE_DECIBELS = 60.0

/**
 * Converts a linear peak amplitude (0..32767) into a 0..1 loudness on a decibel scale,
 * where 0 is -60 dBFS or quieter and 1 is full scale.
 */
fun normalizeAmplitude(maxAmplitude: Int): Float {
    if (maxAmplitude <= 0) return 0f
    val decibels = 20.0 * log10(maxAmplitude / FULL_SCALE_AMPLITUDE)
    return ((decibels + DYNAMIC_RANGE_DECIBELS) / DYNAMIC_RANGE_DECIBELS).toFloat().coerceIn(0f, 1f)
}
