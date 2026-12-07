package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource

/**
 * ID3 tags, used by MP3 (and found in front of some FLAC, AAC and WAV files): version 2.2,
 * 2.3 and 2.4 at the start of a file, and version 1 in its last 128 bytes. Only the text
 * frames the library uses are read; pictures are skipped without being loaded.
 */
internal object Id3 {

    private const val MAX_TEXT_FRAME = 64 * 1024
    private const val MAX_UNSYNCHRONISED_TAG = 2 * 1024 * 1024

    private val KEYS = mapOf(
        "TIT2" to "TITLE", "TPE1" to "ARTIST", "TALB" to "ALBUM", "TPE2" to "ALBUMARTIST", "TCON" to "GENRE",
        "TYER" to "DATE", "TDRC" to "DATE", "TORY" to "ORIGINALDATE", "TDOR" to "ORIGINALDATE",
        "TRCK" to "TRACKNUMBER", "TPOS" to "DISCNUMBER",
        // Version 2.2 has three-letter names.
        "TT2" to "TITLE", "TP1" to "ARTIST", "TAL" to "ALBUM", "TP2" to "ALBUMARTIST", "TCO" to "GENRE",
        "TYE" to "DATE", "TRK" to "TRACKNUMBER", "TPA" to "DISCNUMBER",
    )

    /** Size of the ID3v2 tag at [offset] with its header (and footer), or 0 if there is none. */
    fun size(source: ByteSource, offset: Long): Long {
        val h = source.read(offset, 10)
        if (h.size < 10 || !h.hasAt(0, "ID3")) return 0
        return 10 + h.syncsafe(6) + if (h.u8(5) and 0x10 != 0) 10 else 0
    }

    /** Reads the ID3v2 tag at [offset] into [into]. */
    fun read(source: ByteSource, offset: Long, into: TagValues) {
        val h = source.read(offset, 10)
        if (h.size < 10 || !h.hasAt(0, "ID3")) return
        val major = h.u8(3)
        if (major !in 2..4) return
        val flags = h.u8(5)
        val tagSize = h.syncsafe(6)
        if (flags and 0x80 != 0 && major < 4) {
            // Unsynchronised as a whole (old taggers): undo it on a copy, then read that.
            if (tagSize > MAX_UNSYNCHRONISED_TAG) return
            val body = resync(source.read(offset + 10, tagSize.toInt()))
            frames(memory(body), 0, body.size.toLong(), major, flags, into)
        } else {
            frames(source, offset + 10, offset + 10 + tagSize, major, flags, into)
        }
    }

    /** Reads an ID3v1 tag at [offset] (the file's last 128 bytes), filling only what is still missing. */
    fun readV1(source: ByteSource, offset: Long, into: TagValues) {
        val b = source.read(offset, 128)
        if (b.size < 128 || !b.hasAt(0, "TAG")) return
        b.fixedText(3, 30)?.let { into.addIfMissing("TITLE", it) }
        b.fixedText(33, 30)?.let { into.addIfMissing("ARTIST", it) }
        b.fixedText(63, 30)?.let { into.addIfMissing("ALBUM", it) }
        b.fixedText(93, 4)?.let { into.addIfMissing("DATE", it) }
        if (b[125] == 0.toByte() && b[126] != 0.toByte()) into.addIfMissing("TRACKNUMBER", b.u8(126).toString())
        if (b.u8(127) != 255) into.addIfMissing("GENRE", b.u8(127).toString())
    }

    private fun frames(source: ByteSource, start: Long, end: Long, major: Int, tagFlags: Int, into: TagValues) {
        var pos = start
        if (tagFlags and 0x40 != 0) {
            // Extended header: skipped.
            val e = source.read(pos, 4)
            if (e.size < 4) return
            pos += if (major == 4) e.syncsafe(0) else 4 + e.be32(0)
        }
        val headerSize = if (major == 2) 6 else 10
        var guard = 0
        while (pos + headerSize <= end && guard++ < 1000) {
            val fh = source.read(pos, headerSize)
            if (fh.size < headerSize || fh[0] == 0.toByte()) return // Padding: no more frames
            val id: String
            val size: Long
            var formatFlags = 0
            if (major == 2) {
                id = fh.latin1(0, 3)
                size = (fh.u8(3).toLong() shl 16) or (fh.u8(4).toLong() shl 8) or fh.u8(5).toLong()
            } else {
                id = fh.latin1(0, 4)
                size = if (major == 4) fh.syncsafe(4) else fh.be32(4)
                formatFlags = fh.u8(9)
            }
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) return
            val body = pos + headerSize
            pos = body + size
            if (pos > end) return
            val key = KEYS[id] ?: continue
            if (size <= 1 || size > MAX_TEXT_FRAME) continue
            val skipped = when (major) {
                3 -> formatFlags and 0xC0 != 0 // Compressed or encrypted
                4 -> formatFlags and 0x0C != 0
                else -> false
            }
            if (skipped) continue
            var data = source.read(body, size.toInt())
            when (major) {
                3 -> if (formatFlags and 0x20 != 0) data = data.copyOfRange(1, data.size) // Group id
                4 -> {
                    var from = 0
                    if (formatFlags and 0x40 != 0) from += 1 // Group id
                    if (formatFlags and 0x01 != 0) from += 4 // Data length
                    if (from >= data.size) continue
                    data = data.copyOfRange(from, data.size)
                    if (formatFlags and 0x02 != 0) data = resync(data)
                }
            }
            text(data)?.let { into.add(key, it) }
        }
    }

    /** A text frame: an encoding byte, then one or more strings separated by NULs. */
    internal fun text(data: ByteArray): String? {
        if (data.size < 2) return null
        val charset = when (data[0].toInt()) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16 // Starts with a byte-order mark
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> return null
        }
        return String(data, 1, data.size - 1, charset)
            .replace("﻿", "")
            .split('\u0000')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(", ")
            .ifEmpty { null }
    }

    /** Undoes unsynchronisation: every 0xFF 0x00 pair becomes 0xFF. */
    private fun resync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if (b[i] == 0xFF.toByte() && i + 1 < b.size && b[i + 1] == 0.toByte()) i++
            i++
        }
        return out.toByteArray()
    }

    private fun memory(b: ByteArray) = ByteSource { offset, length ->
        if (offset >= b.size) ByteArray(0) else b.copyOfRange(offset.toInt(), minOf(b.size.toLong(), offset + length).toInt())
    }
}
