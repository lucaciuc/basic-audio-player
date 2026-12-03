package com.ferhatozcelik.jetpackcomposetemplate.repeat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartTimeTest {

    @Test
    fun parses() {
        assertEquals(62_500L, PartTime.parse("1:02.5"))
        assertEquals(62_500L, PartTime.parse("62.5"))
        assertEquals(62_500L, PartTime.parse(" 1:02,5 "))
        assertEquals(7_000L, PartTime.parse("0:07"))
        assertEquals(3_662_250L, PartTime.parse("1:01:02.25"))
        assertEquals(1L, PartTime.parse("0.0005")) // Rounded to the millisecond
        assertEquals(0L, PartTime.parse("0"))
        assertEquals(125_000L, PartTime.parse("125")) // Plain seconds may exceed a minute
    }

    @Test
    fun rejects() {
        for (bad in listOf("", "abc", "-5", "1:-5", "1:60", "1:75", "1:60:00", "1::2", ":30", "1:2:3:4", "1.2.3")) {
            assertNull(bad, PartTime.parse(bad))
        }
    }

    @Test
    fun formats() {
        assertEquals("1:02.5", PartTime.format(62_500))
        assertEquals("0:07", PartTime.format(7_000))
        assertEquals("1:01:02.25", PartTime.format(3_662_250))
        assertEquals("0:00.001", PartTime.format(1))
    }

    @Test
    fun formatThenParseIsLossless() {
        for (ms in listOf(0L, 1L, 999L, 59_999L, 60_000L, 3_599_999L, 3_600_000L, 7_384_123L)) {
            assertEquals(ms, PartTime.parse(PartTime.format(ms)))
        }
    }

    @Test
    fun labels() {
        assertEquals("0:10 – 0:20.5", PartTime.label(Part(10_000, 20_500), "end"))
        assertEquals("1:00 – end", PartTime.label(Part(60_000, null), "end"))
    }
}
