package com.ferhatozcelik.jetpackcomposetemplate.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTimeTest {
    @Test
    fun formats() {
        assertEquals("0:00", formatTime(0))
        assertEquals("0:00", formatTime(-5))
        assertEquals("0:42", formatTime(42_999))
        assertEquals("3:07", formatTime(187_000))
        assertEquals("1:02:03", formatTime(3_723_000))
    }
}
