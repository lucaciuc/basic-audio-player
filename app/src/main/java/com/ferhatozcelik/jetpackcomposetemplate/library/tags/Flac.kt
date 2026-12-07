package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource

/** FLAC: STREAMINFO for the rate, depth and length, and the Vorbis comment block. Pictures are skipped. */
internal object Flac {

    private const val MAX_COMMENTS = 1 shl 20

    /** [start] is where "fLaC" is (after an ID3 tag, if any); [tags] may already hold that tag's values. */
    fun read(source: ByteSource, size: Long, start: Long, tags: TagValues): FileInfo? {
        if (!source.read(start, 4).hasAt(0, "fLaC")) return null
        var info = FileInfo(codec = "FLAC")
        var pos = start + 4
        var guard = 0
        while (guard++ < 256) {
            val h = source.read(pos, 4)
            if (h.size < 4) break
            val last = h.u8(0) and 0x80 != 0
            val type = h.u8(0) and 0x7F
            val length = (h.u8(1) shl 16) or (h.u8(2) shl 8) or h.u8(3)
            val body = pos + 4
            when (type) {
                0 -> info = streamInfo(source.read(body, 34), 0, info)
                4 -> if (length <= MAX_COMMENTS) VorbisComments.parse(source.read(body, length), 0, tags)
            }
            pos = body + length
            if (last || type == 0x7F) break
        }
        info = info.copy(bitrate = averageBitrate(size - pos, info.durationMs))
        return tags.toInfo(info)
    }

    /** The 34-byte STREAMINFO block at [at]: rate (20 bits), channels (3), depth (5), samples (36). */
    fun streamInfo(b: ByteArray, at: Int, base: FileInfo): FileInfo {
        if (b.size < at + 18) return base
        val o = at + 10
        val rate = (b.u8(o) shl 12) or (b.u8(o + 1) shl 4) or (b.u8(o + 2) shr 4)
        val channels = ((b.u8(o + 2) shr 1) and 7) + 1
        val bits = (((b.u8(o + 2) and 1) shl 4) or (b.u8(o + 3) shr 4)) + 1
        val samples = ((b.u8(o + 3) and 0x0F).toLong() shl 32) or b.be32(o + 4)
        return base.copy(
            sampleRate = rate,
            channels = channels,
            bitsPerSample = bits,
            durationMs = if (rate > 0 && samples > 0) samples * 1000 / rate else base.durationMs,
        )
    }
}
