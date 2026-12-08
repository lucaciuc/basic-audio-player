package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.hasAt
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.latin1
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.le32
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.le64
import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource
import java.io.ByteArrayOutputStream

/**
 * Writes WAV tags (RIFF, RF64, BW64) in both places players look: a LIST/INFO chunk and an
 * ID3 chunk (which also holds album artist and disc, which INFO has no field for). The audio
 * never moves: old tag chunks in front of it become JUNK of the same size, and the new ones
 * go at the end of the file.
 */
internal object WavWriter {

    private const val MAX_TAG_CHUNK = 16 * 1024 * 1024

    private val INFO_IDS = mapOf(
        "TITLE" to listOf("INAM"), "ARTIST" to listOf("IART"), "ALBUM" to listOf("IPRD"),
        "GENRE" to listOf("IGNR"), "DATE" to listOf("ICRD"), "TRACKNUMBER" to listOf("ITRK", "IPRT"),
    )

    private class Chunk(val id: String, val offset: Long, val length: Long) {
        val body get() = offset + 8
        val end get() = body + length + (length and 1)
    }

    fun plan(source: ByteSource, size: Long, changes: TagChanges): Plan? {
        val head = source.read(0, 12)
        val rf64 = head.hasAt(0, "RF64") || head.hasAt(0, "BW64")
        if (!(head.hasAt(0, "RIFF") || rf64) || !head.hasAt(8, "WAVE")) return null

        val chunks = ArrayList<Chunk>()
        var ds64DataSize = -1L
        var pos = 12L
        while (pos + 8 <= size && chunks.size < 1000) {
            val h = source.read(pos, 8)
            if (h.size < 8) return null
            val id = h.latin1(0, 4)
            var length = h.le32(4)
            if (id == "ds64") ds64DataSize = source.read(pos + 16, 8).takeIf { it.size == 8 }?.le64(0) ?: return null
            if (id == "data" && length == 0xFFFFFFFFL) length = ds64DataSize.takeIf { it >= 0 } ?: return null
            if (pos + 8 + length > size) return null // A chunk running past the end: leave the file alone
            chunks += Chunk(id, pos, length)
            pos += 8 + length + (length and 1)
        }
        val data = chunks.firstOrNull { it.id == "data" } ?: return null
        if (rf64 && chunks.firstOrNull()?.id != "ds64") return null

        fun isInfo(c: Chunk) = c.id == "LIST" && source.read(c.body, 4).hasAt(0, "INFO")
        fun isId3(c: Chunk) = c.id == "id3 " || c.id == "ID3 "
        val tagChunks = chunks.filter { isInfo(it) || isId3(it) }
        if (tagChunks.any { it.length > MAX_TAG_CHUNK }) return null
        val text = changes.asText()
        val info = info(tagChunks.firstOrNull(::isInfo)?.let { source.read(it.body + 4, (it.length - 4).toInt()) }, text)
        val oldId3 = tagChunks.firstOrNull(::isId3)
        val id3Source = if (oldId3 == null) ByteSource { _, _ -> ByteArray(0) } else part(source, oldId3.body, oldId3.length)
        val id3 = Id3Writer.tag(id3Source, changes, fitIn = false, padding = 0) ?: return null

        val list = if (info.isEmpty()) null else "INFO".toByteArray(Charsets.US_ASCII) + info

        // The new file's size, for the header: old chunks (tag chunks after the audio dropped), then the new tags.
        var total = 12L
        for (c in chunks) if (c !in tagChunks || c.offset < data.offset) total += c.end - c.offset
        if (list != null) total += 8L + list.size + list.size % 2
        total += 8L + id3.size + id3.size % 2
        if (!rf64 && total - 8 > 0xFFFFFFFFL) return null

        val riff = head.copyOf()
        if (!rf64) putLe32(riff, 4, total - 8)
        val pieces = arrayListOf<Piece>(Piece.Data(riff))
        var at = 12L
        var dataBody = -1L
        for (c in chunks) {
            when {
                c in tagChunks -> {
                    if (c.offset > data.offset) continue
                    // Kept as filler so the audio after it stays where it is.
                    pieces += Piece.Data(chunkHeader("JUNK", c.length) + ByteArray((c.end - c.body).toInt()))
                }
                rf64 && c.id == "ds64" -> {
                    val whole = source.read(c.offset, (minOf(c.end, size) - c.offset).toInt()).copyOf((c.end - c.offset).toInt())
                    putLe64(whole, 8, total - 8) // RF64 keeps the file size here
                    pieces += Piece.Data(whole)
                }
                else -> {
                    if (c === data) dataBody = at + 8
                    val copyEnd = minOf(c.end, size)
                    pieces += Piece.Copy(c.offset, copyEnd - c.offset)
                    if (copyEnd < c.end) pieces += Piece.Data(ByteArray(1)) // The pad byte the file left out
                }
            }
            at += c.end - c.offset
        }
        if (list != null) pieces += Piece.Data(chunkHeader("LIST", list.size.toLong()) + list + pad(list.size))
        pieces += Piece.Data(chunkHeader("id3 ", id3.size.toLong()) + id3 + pad(id3.size))
        return Plan(pieces, oldAudioStart = data.body, newAudioStart = dataBody, audioLength = data.length)
    }

    /** The INFO list with [text] set: sub-chunks for changed fields replaced, the rest kept. */
    private fun info(old: ByteArray?, text: Map<String, String?>): ByteArray {
        val out = ByteArrayOutputStream()
        val replaced = text.keys.flatMap { INFO_IDS[it].orEmpty() }.toSet()
        if (old != null) {
            var p = 0
            while (p + 8 <= old.size) {
                val id = old.latin1(p, 4)
                val length = old.le32(p + 4).toInt()
                val end = p + 8 + length + (length and 1)
                if (length < 0 || p + 8 + length > old.size) break
                if (id !in replaced) out.write(old, p, minOf(end, old.size) - p)
                p = end
            }
        }
        for ((key, value) in text) {
            val id = INFO_IDS[key]?.first() ?: continue
            if (value.isNullOrEmpty()) continue
            val bytes = value.toByteArray(Charsets.UTF_8) + 0
            out.write(chunkHeader(id, bytes.size.toLong()))
            out.write(bytes)
            out.write(pad(bytes.size))
        }
        return out.toByteArray()
    }

    private fun part(source: ByteSource, start: Long, length: Long) = ByteSource { offset, n ->
        if (offset >= length) ByteArray(0) else source.read(start + offset, minOf(n.toLong(), length - offset).toInt())
    }

    private fun chunkHeader(id: String, length: Long): ByteArray {
        val b = ByteArray(8)
        id.forEachIndexed { i, c -> b[i] = c.code.toByte() }
        putLe32(b, 4, length)
        return b
    }

    private fun pad(length: Int) = ByteArray(length % 2)

    private fun putLe32(b: ByteArray, at: Int, v: Long) {
        for (i in 0..3) b[at + i] = (v shr (8 * i)).toByte()
    }

    private fun putLe64(b: ByteArray, at: Int, v: Long) {
        for (i in 0..7) b[at + i] = (v shr (8 * i)).toByte()
    }
}
