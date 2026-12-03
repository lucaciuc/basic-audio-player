package com.ferhatozcelik.jetpackcomposetemplate.playback

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class WavHeaderTest {

    private fun ByteBuffer.tag(at: Int) = String(ByteArray(4) { get(at + it) })

    @Test
    fun rf64FloatStereo() {
        val frames = 768_000L * 3600 // An hour at 768 kHz: past what plain WAV can hold
        val b = ByteBuffer.wrap(WavHeader.build(768_000, 2, 32, true, frames)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(WavHeader.SIZE, b.capacity())
        assertEquals("RF64", b.tag(0))
        assertEquals(-1, b.getInt(4))
        assertEquals("WAVE", b.tag(8))
        assertEquals("ds64", b.tag(12))
        assertEquals(28, b.getInt(16))
        val dataSize = frames * 8
        assertEquals(WavHeader.SIZE - 8 + dataSize, b.getLong(20))
        assertEquals(dataSize, b.getLong(28))
        assertEquals(frames, b.getLong(36))
        assertEquals("fmt ", b.tag(48))
        assertEquals(16, b.getInt(52))
        assertEquals(3.toShort(), b.getShort(56)) // IEEE float
        assertEquals(2.toShort(), b.getShort(58))
        assertEquals(768_000, b.getInt(60))
        assertEquals(768_000 * 8, b.getInt(64))
        assertEquals(8.toShort(), b.getShort(68))
        assertEquals(32.toShort(), b.getShort(70))
        assertEquals("data", b.tag(72))
        assertEquals(WavHeader.SIZE, 76 + 4)
    }

    @Test
    fun integerPcm() {
        val b = ByteBuffer.wrap(WavHeader.build(48_000, 1, 24, false, 10)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1.toShort(), b.getShort(56))
        assertEquals(3.toShort(), b.getShort(68))
        assertEquals(30L, b.getLong(28))
    }
}
