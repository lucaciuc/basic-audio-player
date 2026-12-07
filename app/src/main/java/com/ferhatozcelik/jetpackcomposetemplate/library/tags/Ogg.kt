package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource
import java.io.ByteArrayOutputStream

/**
 * Ogg files: Vorbis, Opus, Speex and FLAC. The first packet says which, and gives the rate and
 * channels; the second holds the Vorbis comments. The length comes from the position stamped
 * on the last page.
 */
internal object Ogg {

    /** Comment packets can carry cover art; anything past this is not read into memory. */
    private const val MAX_PACKET = 512 * 1024
    private const val TAIL = 64 * 1024

    fun read(source: ByteSource, size: Long): FileInfo? {
        val (packets, serial) = firstPackets(source, 2)
        val id = packets.getOrNull(0) ?: return null
        val comments = packets.getOrNull(1)
        val tags = TagValues()
        val info: FileInfo
        val granuleRate: Int
        var preSkip = 0L
        when {
            id.size >= 30 && id.u8(0) == 1 && id.hasAt(1, "vorbis") -> {
                val rate = id.le32(12).toInt()
                info = FileInfo(codec = "Vorbis", sampleRate = rate, channels = id.u8(11))
                granuleRate = rate
                if (comments != null && comments.u8(0) == 3 && comments.hasAt(1, "vorbis")) VorbisComments.parse(comments, 7, tags)
            }
            id.size >= 19 && id.hasAt(0, "OpusHead") -> {
                // Opus always decodes at 48 kHz; the header's rate is only the original's.
                info = FileInfo(codec = "Opus", sampleRate = 48000, channels = id.u8(9))
                granuleRate = 48000
                preSkip = id.le16(10).toLong()
                if (comments != null && comments.hasAt(0, "OpusTags")) VorbisComments.parse(comments, 8, tags)
            }
            id.size >= 56 && id.hasAt(0, "Speex   ") -> {
                val rate = id.le32(36).toInt()
                info = FileInfo(codec = "Speex", sampleRate = rate, channels = id.le32(48).toInt())
                granuleRate = rate
                if (comments != null) VorbisComments.parse(comments, 0, tags)
            }
            id.size >= 51 && id.u8(0) == 0x7F && id.hasAt(1, "FLAC") && id.hasAt(9, "fLaC") -> {
                info = Flac.streamInfo(id, 17, FileInfo(codec = "FLAC"))
                granuleRate = info.sampleRate
                if (comments != null && comments.size > 4 && comments.u8(0) and 0x7F == 4) VorbisComments.parse(comments, 4, tags)
            }
            else -> return null
        }
        val granule = lastGranule(source, size, serial)
        val durationMs = if (granule > preSkip && granuleRate > 0) (granule - preSkip) * 1000 / granuleRate else info.durationMs
        return tags.toInfo(info.copy(durationMs = durationMs, bitrate = averageBitrate(size, durationMs)))
    }

    /** The first [count] packets of the file's first stream, and that stream's serial number. */
    private fun firstPackets(source: ByteSource, count: Int): Pair<List<ByteArray>, Long> {
        val packets = ArrayList<ByteArray>(count)
        var packet = ByteArrayOutputStream()
        var offset = 0L
        var serial = -1L
        var pages = 0
        while (packets.size < count && pages++ < 1000) {
            val header = source.read(offset, 27)
            if (header.size < 27 || !header.hasAt(0, "OggS")) break
            val segmentCount = header.u8(26)
            val lacing = source.read(offset + 27, segmentCount)
            if (lacing.size < segmentCount) break
            val bodyStart = offset + 27 + segmentCount
            val bodySize = (0 until segmentCount).sumOf { lacing.u8(it) }
            offset = bodyStart + bodySize
            val pageSerial = header.le32(14)
            if (serial == -1L) serial = pageSerial else if (pageSerial != serial) continue
            val body = source.read(bodyStart, bodySize)
            var at = 0
            for (s in 0 until segmentCount) {
                val length = lacing.u8(s)
                val available = minOf(length, body.size - at).coerceAtLeast(0)
                if (packet.size() + available <= MAX_PACKET) packet.write(body, at, available)
                at += length
                if (length < 255) {
                    packets += packet.toByteArray()
                    packet = ByteArrayOutputStream()
                    if (packets.size == count) break
                }
            }
        }
        return packets to serial
    }

    /** The granule position (samples so far) of the stream's last page, from the file's tail; 0 if not found. */
    private fun lastGranule(source: ByteSource, size: Long, serial: Long): Long {
        val length = minOf(size, TAIL.toLong()).toInt()
        val b = source.read(size - length, length)
        var i = b.size - 27
        while (i >= 0) {
            if (b.hasAt(i, "OggS") && b.le32(i + 14) == serial) {
                val granule = b.le64(i + 6)
                if (granule > 0) return granule // -1 marks a page where no packet ends
            }
            i--
        }
        return 0
    }
}
