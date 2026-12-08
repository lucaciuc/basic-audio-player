package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.le32
import java.io.ByteArrayOutputStream

/**
 * Rewrites a Vorbis comment list (FLAC, Ogg Vorbis, Opus, Speex): the entries for the changed
 * fields go, the new values are added, everything else (vendor, ReplayGain, comments,
 * embedded pictures) stays as it was.
 */
internal object CommentEditor {

    /** Other names players use for the same fields, removed along with them. */
    private val ALIASES = mapOf("ALBUMARTIST" to setOf("ALBUM ARTIST", "ALBUM_ARTIST"), "DATE" to setOf("YEAR"))

    /** The new list, and whatever followed the old one in [old] (kept by the caller if it matters). */
    class Result(val comments: ByteArray, val rest: ByteArray)

    /** [old]: bytes holding a comment list at [start], or null to start a new one. Null if [old] is damaged. */
    fun edit(old: ByteArray?, start: Int, text: Map<String, String?>): Result? {
        var vendor = "Basic Audio Player".toByteArray()
        val entries = ArrayList<ByteArray>()
        var rest = ByteArray(0)
        if (old != null) {
            var p = start
            fun int(): Int? = if (p + 4 > old.size) null else old.le32(p).toInt().also { p += 4 }
            val vendorLength = int() ?: return null
            if (vendorLength < 0 || vendorLength > old.size - p) return null
            vendor = old.copyOfRange(p, p + vendorLength)
            p += vendorLength
            val count = int() ?: return null
            if (count < 0) return null
            repeat(count) {
                val length = int() ?: return null
                if (length < 0 || length > old.size - p) return null
                entries += old.copyOfRange(p, p + length)
                p += length
            }
            rest = old.copyOfRange(p, old.size)
        }
        // Clearing the year also clears the original year, which players would show instead.
        val removed = text.keys.flatMap { listOf(it) + ALIASES[it].orEmpty() }.toSet() +
            if (text["DATE"] == "") setOf("ORIGINALDATE", "ORIGINALYEAR") else emptySet()
        val kept = entries.filter { entry ->
            val eq = entry.indexOf('='.code.toByte())
            eq <= 0 || String(entry, 0, eq, Charsets.US_ASCII).uppercase() !in removed
        }
        val added = text.filterValues { !it.isNullOrEmpty() }.map { (k, v) -> "$k=$v".toByteArray(Charsets.UTF_8) }
        val out = ByteArrayOutputStream()
        fun int(v: Int) = repeat(4) { out.write((v ushr (8 * it)) and 0xFF) }
        int(vendor.size)
        out.write(vendor)
        int(kept.size + added.size)
        for (e in kept + added) {
            int(e.size)
            out.write(e)
        }
        return Result(out.toByteArray(), rest)
    }
}
