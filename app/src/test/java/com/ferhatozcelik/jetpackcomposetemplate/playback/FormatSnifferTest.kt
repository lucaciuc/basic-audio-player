package com.ferhatozcelik.jetpackcomposetemplate.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatSnifferTest {

    private fun source(bytes: ByteArray) = ByteSource { offset, length ->
        val start = offset.toInt().coerceAtMost(bytes.size)
        bytes.copyOfRange(start, (start + length).coerceAtMost(bytes.size))
    }

    /** "fLaC" and a STREAMINFO block for the given format. */
    private fun flac(rate: Int, bits: Int, samples: Long): ByteArray {
        val b = ByteArray(42)
        "fLaC".toByteArray().copyInto(b)
        b[4] = 0x80.toByte(); b[7] = 34 // Last block, STREAMINFO, 34 bytes
        val o = 8
        val channels = 1 // Stereo, stored as channels - 1
        val bps = bits - 1
        b[o + 10] = (rate ushr 12).toByte()
        b[o + 11] = (rate ushr 4).toByte()
        b[o + 12] = (((rate and 0xF) shl 4) or (channels shl 1) or (bps ushr 4)).toByte()
        b[o + 13] = (((bps and 0xF) shl 4) or (samples ushr 32).toInt()).toByte()
        b[o + 14] = (samples ushr 24).toByte()
        b[o + 15] = (samples ushr 16).toByte()
        b[o + 16] = (samples ushr 8).toByte()
        b[o + 17] = samples.toByte()
        return b
    }

    @Test
    fun flacWithinPlatformLimitsGoesToAndroid() {
        assertNull(FormatSniffer.detect(source(flac(192_000, 24, 1000)), "a.flac"))
        assertNull(FormatSniffer.detect(source(flac(44_100, 16, 1000)), "a.flac"))
    }

    @Test
    fun hiResFlacGoesToLibFlac() {
        assertEquals(DecoderKind.FLAC, FormatSniffer.detect(source(flac(768_000, 32, 1000)), "a.flac"))
        assertEquals(DecoderKind.FLAC, FormatSniffer.detect(source(flac(384_000, 24, 1000)), "a.flac"))
        assertEquals(DecoderKind.FLAC, FormatSniffer.detect(source(flac(96_000, 32, 1000)), "a.flac"))
    }

    @Test
    fun hiResFlacWithoutLengthGoesToAndroid() {
        assertNull(FormatSniffer.detect(source(flac(768_000, 32, 0)), "a.flac"))
    }

    @Test
    fun flacBehindId3Tag() {
        val tag = ByteArray(10 + 300)
        "ID3".toByteArray().copyInto(tag)
        tag[3] = 4
        tag[8] = (300 ushr 7).toByte(); tag[9] = (300 and 0x7F).toByte()
        assertEquals(DecoderKind.FLAC, FormatSniffer.detect(source(tag + flac(768_000, 32, 1000)), "a.flac"))
        assertNull(FormatSniffer.detect(source(tag + ByteArray(64)), "a.mp3"))
    }

    private fun ogg(firstPacket: String): ByteArray {
        val b = ByteArray(28 + 80)
        "OggS".toByteArray().copyInto(b)
        b[26] = 1 // One segment
        b[27] = 80
        firstPacket.toByteArray().copyInto(b, 28)
        return b
    }

    @Test
    fun oggSpeexGoesToLibSpeex() {
        assertEquals(DecoderKind.SPEEX, FormatSniffer.detect(source(ogg("Speex   1.2")), "voice.ogg"))
        assertEquals(DecoderKind.SPEEX, FormatSniffer.detect(source(ogg("Speex   1.2")), "voice.spx"))
    }

    @Test
    fun oggVorbisAndOpusGoToAndroid() {
        assertNull(FormatSniffer.detect(source(ogg("\u0001vorbis")), "music.ogg"))
        assertNull(FormatSniffer.detect(source(ogg("OpusHead")), "music.opus"))
    }

    @Test
    fun modulesByExtensionOrMagic() {
        val empty = source(ByteArray(0))
        for (name in listOf("a.xm", "a.MOD", "a.s3m", "a.it", "a.mptm")) {
            assertEquals(name, DecoderKind.MODULE, FormatSniffer.detect(empty, name))
        }
        val xm = "Extended Module: song".toByteArray() + ByteArray(60)
        assertEquals(DecoderKind.MODULE, FormatSniffer.detect(source(xm), "renamed.bin"))
        val s3m = ByteArray(64).also { "SCRM".toByteArray().copyInto(it, 44) }
        assertEquals(DecoderKind.MODULE, FormatSniffer.detect(source(s3m), null))
    }

    @Test
    fun everythingElseGoesToAndroid() {
        val mp3 = byteArrayOf(0xFF.toByte(), 0xFB.toByte()) + ByteArray(62)
        assertNull(FormatSniffer.detect(source(mp3), "a.mp3"))
        assertNull(FormatSniffer.detect(source(ByteArray(3)), "short.wav"))
    }
}
