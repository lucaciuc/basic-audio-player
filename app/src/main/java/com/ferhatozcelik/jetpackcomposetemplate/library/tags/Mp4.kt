package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource

/**
 * MP4 audio (.m4a: AAC, ALAC, FLAC or Opus inside): the iTunes-style tags in moov/udta/meta/ilst,
 * the audio track's format from its sample description, and its length from mdhd. Only the
 * small boxes are read; sample tables and cover art are skipped over.
 */
internal object Mp4 {

    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl", "udta", "ilst")
    private const val MAX_ITEM = 64 * 1024

    private val ITEM_KEYS = mapOf(
        "©nam" to "TITLE", "©ART" to "ARTIST", "©alb" to "ALBUM", "aART" to "ALBUMARTIST",
        "©gen" to "GENRE", "©day" to "DATE",
    )
    private val LOSSY = setOf("AAC", "Opus", "MP3", "AC-3", "E-AC-3")

    private class State {
        val tags = TagValues()
        var movieDuration = 0L
        var mediaScale = 0L
        var mediaDuration = 0L
        var trackIsSound = false
        var audioScale = 0L
        var audioDuration = 0L
        var codec: String? = null
        var rate = 0
        var bits = 0
        var channels = 0
        var bitrate = 0
    }

    fun read(source: ByteSource, size: Long): FileInfo? {
        if (!source.read(4, 4).hasAt(0, "ftyp")) return null
        val s = State()
        walk(source, 0, size, "", s, 0)
        val durationMs = if (s.audioScale > 0) s.audioDuration * 1000 / s.audioScale else s.movieDuration
        if (s.codec == null && s.tags.isEmpty()) return null
        return s.tags.toInfo(
            FileInfo(
                durationMs = durationMs,
                sampleRate = s.rate,
                bitsPerSample = if (s.codec in LOSSY) 0 else s.bits,
                channels = s.channels,
                bitrate = s.bitrate.takeIf { it > 0 } ?: averageBitrate(size, durationMs),
                codec = s.codec,
            ),
        )
    }

    private fun walk(source: ByteSource, start: Long, end: Long, parent: String, s: State, depth: Int) {
        if (depth > 12) return
        var pos = start
        var guard = 0
        while (pos + 8 <= end && guard++ < 4096) {
            val h = source.read(pos, 16)
            if (h.size < 8) return
            var length = h.be32(0)
            var header = 8
            if (length == 1L) {
                if (h.size < 16) return
                length = h.be64(8)
                header = 16
            } else if (length == 0L) {
                length = end - pos // To the end of the file
            }
            if (length < header) return
            val type = h.latin1(4, 4)
            val body = pos + header
            val boxEnd = minOf(pos + length, end)
            when {
                parent == "ilst" -> item(source, type, body, boxEnd, s)
                type == "meta" -> {
                    // ISO meta boxes start with 4 bytes of version and flags; QuickTime ones don't.
                    val skip = if (source.read(body + 4, 4).hasAt(0, "hdlr")) 0 else 4
                    walk(source, body + skip, boxEnd, type, s, depth + 1)
                }
                type == "trak" -> {
                    s.trackIsSound = false
                    walk(source, body, boxEnd, type, s, depth + 1)
                }
                type in CONTAINERS -> walk(source, body, boxEnd, type, s, depth + 1)
                type == "mvhd" -> timing(source.read(body, 32))?.let { (scale, duration) ->
                    if (scale > 0) s.movieDuration = duration * 1000 / scale
                }
                type == "mdhd" -> timing(source.read(body, 32))?.let { (scale, duration) ->
                    s.mediaScale = scale
                    s.mediaDuration = duration
                }
                type == "hdlr" && parent == "mdia" -> if (source.read(body + 8, 4).hasAt(0, "soun") && s.codec == null) {
                    s.trackIsSound = true
                    s.audioScale = s.mediaScale
                    s.audioDuration = s.mediaDuration
                }
                type == "stsd" && s.trackIsSound && s.codec == null -> sampleEntry(source, body + 8, boxEnd, s)
            }
            pos += length
        }
    }

    /** mvhd and mdhd: version 0 has 32-bit times, version 1 64-bit. Returns timescale and duration. */
    private fun timing(b: ByteArray): Pair<Long, Long>? {
        if (b.isEmpty()) return null
        return if (b.u8(0) == 1) {
            if (b.size < 32) null else b.be32(20) to b.be64(24)
        } else {
            if (b.size < 20) null else b.be32(12) to b.be32(16)
        }
    }

    /** The first sound sample entry: format, channels, sample size and rate, refined by ALAC or FLAC config. */
    private fun sampleEntry(source: ByteSource, start: Long, end: Long, s: State) {
        val e = source.read(start, 36)
        if (e.size < 36) return
        val entryEnd = minOf(start + e.be32(0), end)
        val format = e.latin1(4, 4)
        s.codec = when (format) {
            "mp4a" -> "AAC"
            "alac" -> "ALAC"
            "fLaC" -> "FLAC"
            "Opus" -> "Opus"
            "ac-3" -> "AC-3"
            "ec-3" -> "E-AC-3"
            ".mp3" -> "MP3"
            else -> format.trim().uppercase()
        }
        s.channels = e.be16(24)
        s.bits = e.be16(26)
        s.rate = (e.be32(32) shr 16).toInt()
        val version = e.be16(16)
        var pos = start + 36 + when (version) {
            1 -> 16
            2 -> 36
            else -> 0
        }
        var guard = 0
        while (pos + 8 <= entryEnd && guard++ < 32) {
            val h = source.read(pos, 8)
            if (h.size < 8) return
            val length = h.be32(0)
            if (length < 8) return
            val body = pos + 8
            when (h.latin1(4, 4)) {
                "alac" -> source.read(body, 28).takeIf { it.size >= 28 }?.let { a ->
                    s.bits = a.u8(9)
                    s.channels = a.u8(13)
                    s.bitrate = a.be32(20).toInt()
                    s.rate = a.be32(24).toInt()
                }
                "dfLa" -> {
                    val info = Flac.streamInfo(source.read(body + 8, 34), 0, FileInfo())
                    s.bits = info.bitsPerSample
                    s.channels = info.channels
                    s.rate = info.sampleRate
                }
            }
            pos += length
        }
    }

    /** One ilst item: its "data" box holds the value. Track and disc numbers are binary. */
    private fun item(source: ByteSource, type: String, start: Long, end: Long, s: State) {
        if (type == "covr" || end - start > MAX_ITEM) return
        val b = source.read(start, (end - start).toInt())
        var p = 0
        while (p + 16 <= b.size) {
            val length = b.be32(p).toInt()
            if (length < 8 || p + length > b.size) return
            if (b.hasAt(p + 4, "data") && length >= 16) {
                val value = p + 16
                val valueLength = length - 16
                when (type) {
                    "trkn", "disk" -> if (valueLength >= 4) {
                        val number = b.be16(value + 2)
                        if (number > 0) s.tags.add(if (type == "trkn") "TRACKNUMBER" else "DISCNUMBER", number.toString())
                    }
                    "gnre" -> if (valueLength >= 2) s.tags.add("GENRE", "(${b.be16(value) - 1})")
                    else -> ITEM_KEYS[type]?.let { s.tags.add(it, String(b, value, valueLength, Charsets.UTF_8)) }
                }
                return
            }
            p += length
        }
    }
}
