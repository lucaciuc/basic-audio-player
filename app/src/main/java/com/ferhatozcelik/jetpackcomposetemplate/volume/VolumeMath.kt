package com.ferhatozcelik.jetpackcomposetemplate.volume

import java.text.DecimalFormatSymbols
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** The app volume's scale, and when its slider shows. Plain Kotlin, unit-tested. */
object VolumeMath {

    /** The app slider runs from 0 dB down to [MIN_DB] in [STEP_DB] steps. */
    const val MIN_DB = -60f
    const val STEP_DB = 0.5f
    const val STEPS = 120 // -MIN_DB / STEP_DB

    fun dbForStep(step: Int): Float = (step.coerceIn(0, STEPS) - STEPS) * STEP_DB

    fun stepForDb(db: Float): Int = ((db / STEP_DB).roundToInt() + STEPS).coerceIn(0, STEPS)

    /** The gain ExoPlayer multiplies the samples by: 1 at 0 dB, 0.1 at −20 dB. */
    fun gain(db: Float): Float = 10f.pow(db.coerceIn(MIN_DB, 0f) / 20f)

    /** "0 dB", "−12 dB", "−12.5 dB". */
    fun label(db: Float, decimal: Char = DecimalFormatSymbols.getInstance().decimalSeparator): String {
        val tenths = (abs(db) * 10).roundToInt()
        if (tenths == 0) return "0 dB"
        val number = if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}$decimal${tenths % 10}"
        return "−$number dB"
    }

    /**
     * The app slider shows when Android's volume is at its lowest audible step or muted,
     * where only the app can go quieter, and stays while the app volume is turned down.
     */
    fun showAppSlider(index: Int, minIndex: Int, appDb: Float): Boolean =
        appDb < 0f || index <= maxOf(minIndex, 1)
}
