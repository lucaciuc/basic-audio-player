package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource

/**
 * MP3 (and MP2), and raw AAC in ADTS frames: ID3 tags, plus the stream's rate and length
 * from the first frame and its Xing or VBRI header (or the bitrate, for constant-bitrate
 * files). Also catches FLAC files that have an ID3 tag in front.
 */
internal object Mpeg {

    private const val WINDOW = 64 * 1024

    fun read(source: ByteSource, size: Long): FileInfo? {
        val tags = TagValues()
        val id3 = Id3.size(source, 0)
        if (id3 > 0) {
            Id3.read(source, 0, tags)
            if (source.read(id3, 4).hasAt(0, "fLaC")) return Flac.read(source, size, id3, tags)
        }
        val hasV1 = size >= 128 && source.read(size - 128, 3).hasAt(0, "TAG")
        if (hasV1) Id3.readV1(source, size - 128, tags)
        val audioEnd = size - if (hasV1) 128 else 0

        val window = source.read(id3, WINDOW)
        val stream = mp3(window, id3, audioEnd) ?: adts(window)
        if (stream == null && tags.isEmpty()) return null
        return tags.toInfo(stream ?: FileInfo())
    }

    private class Header(val version: Int, val layer: Int, val bitrateKbps: Int, val rate: Int, val padding: Int, val mono: Boolean) {
        /** Samples per frame. */
        val samples get() = when {
            layer == 1 -> 384
            layer == 2 || version == 1 -> 1152
            else -> 576
        }

        val length get() = when (layer) {
            1 -> (12 * bitrateKbps * 1000 / rate + padding) * 4
            else -> (if (layer == 3 && version != 1) 72 else 144) * bitrateKbps * 1000 / rate + padding
        }
    }

    private fun header(b: ByteArray, i: Int): Header? {
        if (i < 0 || i + 4 > b.size) return null
        if (b.u8(i) != 0xFF || b.u8(i + 1) and 0xE0 != 0xE0) return null
        val versionBits = (b.u8(i + 1) shr 3) and 3
        val layerBits = (b.u8(i + 1) shr 1) and 3
        val bitrateIndex = b.u8(i + 2) shr 4
        val rateIndex = (b.u8(i + 2) shr 2) and 3
        if (versionBits == 1 || layerBits == 0 || bitrateIndex == 0 || bitrateIndex == 15 || rateIndex == 3) return null
        val version = when (versionBits) {
            3 -> 1
            2 -> 2
            else -> 25 // MPEG 2.5
        }
        val layer = 4 - layerBits
        val bitrates = when {
            version == 1 && layer == 1 -> V1L1
            version == 1 && layer == 2 -> V1L2
            version == 1 -> V1L3
            layer == 1 -> V2L1
            else -> V2L23
        }
        val rate = when (version) {
            1 -> intArrayOf(44100, 48000, 32000)
            2 -> intArrayOf(22050, 24000, 16000)
            else -> intArrayOf(11025, 12000, 8000)
        }[rateIndex]
        return Header(version, layer, bitrates[bitrateIndex], rate, (b.u8(i + 2) shr 1) and 1, (b.u8(i + 3) shr 6) == 3)
    }

    /** The first MPEG audio frame whose next frame is where its length says. */
    private fun mp3(window: ByteArray, windowStart: Long, audioEnd: Long): FileInfo? {
        for (i in 0 until window.size - 4) {
            val h = header(window, i) ?: continue
            val next = i + h.length
            if (next + 4 <= window.size && header(window, next) == null) continue
            val frameStart = windowStart + i
            val frames = vbrFrames(window, i, h)
            val audioBytes = audioEnd - frameStart
            val durationMs = if (frames > 0) frames * h.samples * 1000L / h.rate else audioBytes * 8 / h.bitrateKbps
            return FileInfo(
                durationMs = durationMs,
                sampleRate = h.rate,
                channels = if (h.mono) 1 else 2,
                bitrate = if (frames > 0) averageBitrate(audioBytes, durationMs) else h.bitrateKbps * 1000,
                codec = "MP${h.layer}",
            )
        }
        return null
    }

    /** The frame count from a Xing/Info or VBRI header in the first frame; 0 if there is none. */
    private fun vbrFrames(b: ByteArray, frame: Int, h: Header): Long {
        val sideInfo = if (h.version == 1) (if (h.mono) 17 else 32) else (if (h.mono) 9 else 17)
        val xing = frame + 4 + sideInfo
        if (b.size >= xing + 12 && (b.hasAt(xing, "Xing") || b.hasAt(xing, "Info"))) {
            return if (b.be32(xing + 4) and 1L != 0L) b.be32(xing + 8) else 0
        }
        val vbri = frame + 4 + 32
        if (b.size >= vbri + 18 && b.hasAt(vbri, "VBRI")) return b.be32(vbri + 14)
        return 0
    }

    /** Raw AAC: the first ADTS header gives the rate and channels. */
    private fun adts(b: ByteArray): FileInfo? {
        if (b.size < 7 || b.u8(0) != 0xFF || b.u8(1) and 0xF6 != 0xF0) return null
        val rate = ADTS_RATES.getOrNull((b.u8(2) shr 2) and 0xF) ?: return null
        val channels = ((b.u8(2) and 1) shl 2) or (b.u8(3) shr 6)
        return FileInfo(sampleRate = rate, channels = channels, codec = "AAC")
    }

    private val V1L1 = intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448)
    private val V1L2 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)
    private val V1L3 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val V2L1 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256)
    private val V2L23 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
    private val ADTS_RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
}
