package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.Genres
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.Id3
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.be32
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.hasAt
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.latin1
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.syncsafe
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.u8
import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource
import java.io.ByteArrayOutputStream

/**
 * Writes MP3 tags: a new ID3v2 tag in the version the file already had (2.3 or 2.4; 2.3 for
 * a file without one), keeping every frame it doesn't change (cover art, comments, lyrics),
 * and the ID3v1 tag at the end, if there is one, brought in line.
 */
internal object Id3Writer {

    private const val PADDING = 2048
    private const val MAX_TAG = 64 * 1024 * 1024

    /** Frames each field replaces. */
    private val FRAMES = mapOf(
        "TITLE" to listOf("TIT2"),
        "ARTIST" to listOf("TPE1"),
        "ALBUM" to listOf("TALB"),
        "ALBUMARTIST" to listOf("TPE2"),
        "GENRE" to listOf("TCON"),
        "DATE" to listOf("TYER", "TDRC"),
        "TRACKNUMBER" to listOf("TRCK"),
        "DISCNUMBER" to listOf("TPOS"),
    )

    /** Null when the file's tag can't be rewritten safely (version 2.2, unsynchronised, damaged). */
    fun plan(source: ByteSource, size: Long, changes: TagChanges): Plan? {
        val text = changes.asText()
        val oldSize = Id3.size(source, 0)
        if (oldSize > size) return null
        val tag = tag(source, changes, fitIn = true, padding = PADDING) ?: return null
        val total = tag.size.toLong()

        val hasV1 = size >= 128 + oldSize && source.read(size - 128, 3).hasAt(0, "TAG")
        val audioLength = size - oldSize - if (hasV1) 128 else 0
        val pieces = mutableListOf<Piece>(Piece.Data(tag), Piece.Copy(oldSize, audioLength))
        if (hasV1) pieces += Piece.Data(v1(source.read(size - 128, 128), text))
        return Plan(pieces, oldAudioStart = oldSize, newAudioStart = total, audioLength = audioLength)
    }

    /**
     * The new ID3v2 tag for the tag at the start of [source] (or a new one). With [fitIn], a
     * tag that fits in the old one's space takes exactly that space; otherwise it gets
     * [padding] bytes of room to grow. Null if the old tag can't be rewritten safely.
     */
    fun tag(source: ByteSource, changes: TagChanges, fitIn: Boolean, padding: Int): ByteArray? {
        val text = changes.asText()
        val oldSize = Id3.size(source, 0)
        val header = source.read(0, 10)
        val major = if (oldSize > 0) header.u8(3) else 3
        if (oldSize > 0 && (major !in 3..4 || header.u8(5) and 0x80 != 0 || oldSize > MAX_TAG)) return null

        // Clearing the year also clears the original year, which players would show instead.
        val replaced = text.keys.flatMap { FRAMES.getValue(it) }.toSet() +
            if (text["DATE"] == "") setOf("TORY", "TDOR") else emptySet()
        val frames = ByteArrayOutputStream()
        if (oldSize > 0) {
            val kept = keptFrames(source, oldSize, major, header.u8(5), replaced) ?: return null
            frames.write(kept)
        }
        for ((key, value) in text) {
            if (value.isNullOrEmpty()) continue
            val id = if (key == "DATE") (if (major == 4) "TDRC" else "TYER") else FRAMES.getValue(key).first()
            frames.write(textFrame(id, value, major))
        }
        val body = frames.toByteArray()
        val total = if (fitIn && oldSize > 0 && 10 + body.size <= oldSize) oldSize else 10L + body.size + padding
        val tag = ByteArray(total.toInt())
        "ID3".forEachIndexed { i, c -> tag[i] = c.code.toByte() }
        tag[3] = major.toByte()
        // Flags cleared: no extended header, no footer, nothing unsynchronised.
        putSyncsafe(tag, 6, total - 10)
        body.copyInto(tag, 10)
        return tag
    }

    /** The old tag's frames, as they were, minus [replaced] ones. Null if the tag is damaged. */
    private fun keptFrames(source: ByteSource, tagSize: Long, major: Int, flags: Int, replaced: Set<String>): ByteArray? {
        val out = ByteArrayOutputStream()
        var pos = 10L
        val end = tagSize - if (flags and 0x10 != 0) 10 else 0
        if (flags and 0x40 != 0) {
            val e = source.read(pos, 4)
            if (e.size < 4) return null
            pos += if (major == 4) e.syncsafe(0) else 4 + e.be32(0)
        }
        var guard = 0
        while (pos + 10 <= end && guard++ < 10_000) {
            val h = source.read(pos, 10)
            if (h.size < 10) return null
            if (h[0] == 0.toByte()) break // Padding
            val id = h.latin1(0, 4)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) return null
            val length = if (major == 4) h.syncsafe(4) else h.be32(4)
            val frameEnd = pos + 10 + length
            if (frameEnd > end) return null
            if (id !in replaced) out.write(source.read(pos, (10 + length).toInt()))
            pos = frameEnd
        }
        return out.toByteArray()
    }

    /** A text frame: UTF-8 in version 2.4; Latin-1 or UTF-16 with a byte-order mark in 2.3. */
    private fun textFrame(id: String, value: String, major: Int): ByteArray {
        val body = when {
            major == 4 -> byteArrayOf(3) + value.toByteArray(Charsets.UTF_8)
            Charsets.ISO_8859_1.newEncoder().canEncode(value) -> byteArrayOf(0) + value.toByteArray(Charsets.ISO_8859_1)
            else -> byteArrayOf(1) + value.toByteArray(Charsets.UTF_16) // Big-endian with a byte-order mark
        }
        val frame = ByteArray(10 + body.size)
        id.forEachIndexed { i, c -> frame[i] = c.code.toByte() }
        if (major == 4) {
            putSyncsafe(frame, 4, body.size.toLong())
        } else {
            for (i in 0..3) frame[4 + i] = (body.size ushr (24 - 8 * i)).toByte()
        }
        body.copyInto(frame, 10)
        return frame
    }

    /** The ID3v1 tag at the end, with the changed fields (Latin-1, cut to fit). */
    private fun v1(old: ByteArray, text: Map<String, String?>): ByteArray {
        val b = old.copyOf()
        fun field(key: String, at: Int, length: Int) {
            val value = text[key] ?: return
            val bytes = value.toByteArray(Charsets.ISO_8859_1).copyOf(length)
            bytes.copyInto(b, at)
        }
        field("TITLE", 3, 30)
        field("ARTIST", 33, 30)
        field("ALBUM", 63, 30)
        field("DATE", 93, 4)
        text["TRACKNUMBER"]?.let {
            b[125] = 0
            b[126] = (it.toIntOrNull() ?: 0).coerceIn(0, 255).toByte()
        }
        text["GENRE"]?.let { b[127] = (Genres.number(it) ?: 255).toByte() }
        return b
    }

    private fun putSyncsafe(b: ByteArray, at: Int, value: Long) {
        for (i in 0..3) b[at + i] = ((value shr (21 - 7 * i)) and 0x7F).toByte()
    }
}
