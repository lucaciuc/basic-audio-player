package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource

/**
 * WAV (RIFF, RF64 and BW64): the fmt chunk for the format, the data chunk's size for the
 * length, and tags from a LIST/INFO chunk or an embedded ID3 chunk.
 */
internal object Wav {

    private const val MAX_LIST = 64 * 1024

    private val INFO_KEYS = mapOf(
        "INAM" to "TITLE", "IART" to "ARTIST", "IPRD" to "ALBUM", "IGNR" to "GENRE",
        "ICRD" to "DATE", "ITRK" to "TRACKNUMBER", "IPRT" to "TRACKNUMBER",
    )

    fun read(source: ByteSource, size: Long): FileInfo? {
        val head = source.read(0, 12)
        val riff = head.hasAt(0, "RIFF") || head.hasAt(0, "RF64") || head.hasAt(0, "BW64")
        if (!riff || !head.hasAt(8, "WAVE")) return null
        val tags = TagValues()
        var rate = 0
        var channels = 0
        var bits = 0
        var blockAlign = 0
        var dataSize = 0L
        var ds64DataSize = -1L
        var pos = 12L
        var guard = 0
        while (pos + 8 <= size && guard++ < 512) {
            val chunk = source.read(pos, 8)
            if (chunk.size < 8) break
            var length = chunk.le32(4)
            val body = pos + 8
            when (chunk.latin1(0, 4)) {
                "ds64" -> source.read(body, 16).takeIf { it.size == 16 }?.let { ds64DataSize = it.le64(8) }
                "fmt " -> {
                    val f = source.read(body, minOf(length, 40L).toInt())
                    if (f.size >= 16) {
                        channels = f.le16(2)
                        rate = f.le32(4).toInt()
                        blockAlign = f.le16(12)
                        bits = f.le16(14)
                    }
                }
                "data" -> {
                    // RF64 puts the real size in ds64; a stream that never finished writing may claim too much.
                    dataSize = if (length == 0xFFFFFFFFL && ds64DataSize >= 0) ds64DataSize else length
                    dataSize = minOf(dataSize, size - body)
                    length = dataSize
                }
                "LIST" -> if (length in 4..MAX_LIST.toLong()) info(source.read(body, length.toInt()), tags)
                "id3 ", "ID3 " -> Id3.read(source, body, tags)
            }
            pos = body + length + (length and 1) // Chunks are padded to an even size
        }
        if (rate <= 0) return null
        val durationMs = if (blockAlign > 0) dataSize / blockAlign * 1000 / rate else 0
        return tags.toInfo(
            FileInfo(
                durationMs = durationMs,
                sampleRate = rate,
                channels = channels,
                bitsPerSample = bits,
                bitrate = (rate.toLong() * blockAlign * 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                codec = "WAV",
            ),
        )
    }

    /** A LIST chunk of type INFO: four-letter ids with NUL-terminated text. */
    private fun info(b: ByteArray, tags: TagValues) {
        if (!b.hasAt(0, "INFO")) return
        var p = 4
        while (p + 8 <= b.size) {
            val id = b.latin1(p, 4)
            val length = b.le32(p + 4).toInt()
            val start = p + 8
            if (length < 0 || start + length > b.size) return
            INFO_KEYS[id]?.let { key -> tags.add(key, decodeText(b, start, length)) }
            p = start + length + (length and 1)
        }
    }
}
