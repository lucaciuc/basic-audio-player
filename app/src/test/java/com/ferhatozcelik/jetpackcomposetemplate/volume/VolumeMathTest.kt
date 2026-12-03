package com.ferhatozcelik.jetpackcomposetemplate.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeMathTest {

    @Test
    fun stepsCoverZeroToMinusSixtyInHalfDecibels() {
        assertEquals(0f, VolumeMath.dbForStep(VolumeMath.STEPS))
        assertEquals(-60f, VolumeMath.dbForStep(0))
        assertEquals(-0.5f, VolumeMath.dbForStep(VolumeMath.STEPS - 1))
        for (step in 0..VolumeMath.STEPS) assertEquals(step, VolumeMath.stepForDb(VolumeMath.dbForStep(step)))
        assertEquals(VolumeMath.STEPS, VolumeMath.stepForDb(3f)) // Clamped
        assertEquals(0, VolumeMath.stepForDb(-99f))
    }

    @Test
    fun gain() {
        assertEquals(1f, VolumeMath.gain(0f), 0f)
        assertEquals(0.1f, VolumeMath.gain(-20f), 1e-6f)
        assertEquals(0.5012f, VolumeMath.gain(-6f), 1e-4f)
        assertEquals(0.001f, VolumeMath.gain(-60f), 1e-7f)
        assertEquals(1f, VolumeMath.gain(6f), 0f) // Never louder than the file
    }

    @Test
    fun labels() {
        assertEquals("0 dB", VolumeMath.label(0f, '.'))
        assertEquals("−12 dB", VolumeMath.label(-12f, '.'))
        assertEquals("−12.5 dB", VolumeMath.label(-12.5f, '.'))
        assertEquals("−0,5 dB", VolumeMath.label(-0.5f, ','))
    }

    @Test
    fun appSliderShowsAtTheLowestStepAndWhileTurnedDown() {
        // Android's media volume usually runs 0 (muted) to 15.
        assertTrue(VolumeMath.showAppSlider(index = 1, minIndex = 0, appDb = 0f))
        assertTrue(VolumeMath.showAppSlider(index = 0, minIndex = 0, appDb = 0f))
        assertFalse(VolumeMath.showAppSlider(index = 2, minIndex = 0, appDb = 0f))
        assertTrue(VolumeMath.showAppSlider(index = 9, minIndex = 0, appDb = -0.5f))
        // Where Android can't mute, its lowest step is its minimum.
        assertTrue(VolumeMath.showAppSlider(index = 3, minIndex = 3, appDb = 0f))
        assertFalse(VolumeMath.showAppSlider(index = 4, minIndex = 3, appDb = 0f))
    }
}
