package com.minerphone.original.core.power

import kotlin.math.abs

/**
 * BATTERY_PROPERTY_CURRENT_NOW is not uniform: some vendors report mA instead of
 * µA and some report discharge as positive. The sign is learned while unplugged,
 * when the battery can only be discharging.
 */
class BatteryCurrent(inverted: Boolean = false) {
    var inverted: Boolean = inverted
        private set

    private var disagreements = 0

    /** Returns mA, negative while discharging, or null when unsupported. */
    fun milliAmps(raw: Int, plugged: Boolean): Double? {
        if (raw == Int.MIN_VALUE || raw == 0) {
            return null
        }
        val magnitudeIsMilli = abs(raw.toLong()) < MICRO_THRESHOLD
        val value = if (magnitudeIsMilli) raw.toDouble() else raw / 1_000.0

        if (!plugged && abs(value) >= MIN_LEARNING_MA) {
            val looksInverted = value > 0
            disagreements = if (looksInverted != inverted) disagreements + 1 else 0
            if (disagreements >= SAMPLES_TO_FLIP) {
                inverted = looksInverted
                disagreements = 0
            }
        } else {
            disagreements = 0
        }
        return if (inverted) -value else value
    }

    private companion object {
        const val MICRO_THRESHOLD = 20_000L
        const val MIN_LEARNING_MA = 50.0
        const val SAMPLES_TO_FLIP = 3
    }
}
