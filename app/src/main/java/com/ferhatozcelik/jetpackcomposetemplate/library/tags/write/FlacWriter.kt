package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.Id3
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.hasAt
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.le32
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.u8
import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource
import java.io.ByteArrayOutputStream

/**
 * Writes FLAC tags: a new Vorbis comment block, keeping its other comments (ReplayGain,
 * comments, embedded pictures) and every other block (pictures, seek table, cue sheet) as
 * they were. Padding absorbs the change in size when it can, so only the metadata is rewritten.
 */
internal object FlacWriter {

    private const val TYPE_PADDING = 1
    private const val TYPE_COMMENTS = 4
    private const val PADDING = 8192
    private const val MAX_BLOCK = (1 shl 24) - 1

    /** Other names players use for the same fields, removed along with them. */
    private val ALIASES = mapOf("ALBUMARTIST" to setOf("ALBUM ARTIST", "ALBUM_ARTIST"), "DATE" to setOf("YEAR"))

    private class Block(val type: Int, val offset: Long, val length: Int)

    fun plan(source: ByteSource, size: Long, changes: TagChanges): Plan? {
        val start = if (source.read(0, 4).hasAt(0, "fLaC")) 0L else Id3.size(source, 0)
        if (!source.read(start, 4).hasAt(0, "fLaC")) return null
        val blocks = ArrayList<Block>()
        var pos = start + 4
        while (true) {
            val h = source.read(pos, 4)
            if (h.size < 4) return null
            val type = h.u8(0) and 0x7F
            if (type == 0x7F) return null
            val length = (h.u8(1) shl 16) or (h.u8(2) shl 8) or h.u8(3)
            blocks += Block(type, pos + 4, length)
            pos += 4L + length
            if (pos > size) return null
            if (h.u8(0) and 0x80 != 0) break
        }
        val oldEnd = pos
        if (blocks.firstOrNull()?.type != 0) return null // STREAMINFO must come first

        val oldComments = blocks.firstOrNull { it.type == TYPE_COMMENTS }
        val comments = comments(oldComments?.let { source.read(it.offset, it.length) }, changes.asText()) ?: return null
        if (comments.size > MAX_BLOCK) return null

        // The kept blocks, with the new comments where the old ones were (or after STREAMINFO).
        val kept = blocks.filter { it.type != TYPE_PADDING }
        val layout = ArrayList<Any>() // Block or the new comment bytes
        for (b in kept) layout += if (b.type == TYPE_COMMENTS) comments else b
        if (oldComments == null) layout.add(1, comments)

        val needed = layout.sumOf { 4L + if (it is Block) it.length else (it as ByteArray).size }
        val available = oldEnd - (start + 4)
        val padding = when {
            needed == available -> -1L // Exactly fits: no padding block
            needed + 4 <= available -> available - needed - 4
            else -> PADDING.toLong()
        }

        val pieces = ArrayList<Piece>()
        pieces += Piece.Copy(0, start + 4) // Any ID3 tag in front, and "fLaC"
        layout.forEachIndexed { i, item ->
            val last = i == layout.size - 1 && padding < 0
            when (item) {
                is Block -> {
                    pieces += Piece.Data(blockHeader(item.type, item.length, last))
                    pieces += Piece.Copy(item.offset, item.length.toLong())
                }
                else -> {
                    val bytes = item as ByteArray
                    pieces += Piece.Data(blockHeader(TYPE_COMMENTS, bytes.size, last) + bytes)
                }
            }
        }
        if (padding >= 0) pieces += Piece.Data(blockHeader(TYPE_PADDING, padding.toInt(), true) + ByteArray(padding.toInt()))
        val newEnd = start + 4 + needed + if (padding >= 0) 4 + padding else 0L
        pieces += Piece.Copy(oldEnd, size - oldEnd)
        return Plan(pieces, oldAudioStart = oldEnd, newAudioStart = newEnd, audioLength = size - oldEnd)
    }

    /** The comment block with [text] set: the old entries for those fields go, the rest stay. */
    private fun comments(old: ByteArray?, text: Map<String, String?>): ByteArray? {
        var vendor = "Basic Audio Player".toByteArray()
        val entries = ArrayList<ByteArray>()
        if (old != null) {
            var p = 0
            fun int(): Int? = if (p + 4 > old.size) null else old.le32(p).toInt().also { p += 4 }
            val vendorLength = int() ?: return null
            if (vendorLength < 0 || vendorLength > old.size - p) return null
            vendor = old.copyOfRange(p, p + vendorLength)
            p += vendorLength
            val count = int() ?: return null
            repeat(count) {
                val length = int() ?: return null
                if (length < 0 || length > old.size - p) return null
                entries += old.copyOfRange(p, p + length)
                p += length
            }
        }
        // Clearing the year also clears the original year, which players would show instead.
        val removed = text.keys.flatMap { listOf(it) + ALIASES[it].orEmpty() }.toSet() +
            if (text["DATE"] == "") setOf("ORIGINALDATE", "ORIGINALYEAR") else emptySet()
        val keptEntries = entries.filter { entry ->
            val eq = entry.indexOf('='.code.toByte())
            eq <= 0 || String(entry, 0, eq, Charsets.US_ASCII).uppercase() !in removed
        }
        val added = text.filterValues { !it.isNullOrEmpty() }.map { (k, v) -> "$k=$v".toByteArray(Charsets.UTF_8) }
        val out = ByteArrayOutputStream()
        fun int(v: Int) = repeat(4) { out.write((v ushr (8 * it)) and 0xFF) }
        int(vendor.size)
        out.write(vendor)
        int(keptEntries.size + added.size)
        for (e in keptEntries + added) {
            int(e.size)
            out.write(e)
        }
        return out.toByteArray()
    }

    private fun blockHeader(type: Int, length: Int, last: Boolean) = byteArrayOf(
        ((if (last) 0x80 else 0) or type).toByte(),
        (length shr 16).toByte(),
        (length shr 8).toByte(),
        length.toByte(),
    )
}
