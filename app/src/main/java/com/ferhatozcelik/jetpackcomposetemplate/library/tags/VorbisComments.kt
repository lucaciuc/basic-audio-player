package com.ferhatozcelik.jetpackcomposetemplate.library.tags

/**
 * Vorbis comments, the tags of FLAC, Ogg Vorbis, Opus and Speex: a vendor string and a list
 * of "KEY=value" items, all with little-endian lengths. Keys are case-insensitive.
 */
internal object VorbisComments {

    /** Reads the comment block at [offset] of [b] into [into]. A block cut short keeps what came before the cut. */
    fun parse(b: ByteArray, offset: Int, into: TagValues) {
        var p = offset
        fun int(): Int? = if (p + 4 > b.size) null else b.le32(p).toInt().also { p += 4 }
        val vendor = int() ?: return
        if (vendor < 0 || vendor > b.size - p) return
        p += vendor
        val count = int() ?: return
        repeat(count.coerceIn(0, 10_000)) {
            val length = int() ?: return
            if (length < 0 || length > b.size - p) return
            val eq = b.indexOf('='.code.toByte(), p, p + length)
            if (eq > p) into.add(String(b, p, eq - p, Charsets.US_ASCII), String(b, eq + 1, p + length - eq - 1, Charsets.UTF_8))
            p += length
        }
    }

    private fun ByteArray.indexOf(value: Byte, from: Int, to: Int): Int {
        for (i in from until to) if (this[i] == value) return i
        return -1
    }
}
