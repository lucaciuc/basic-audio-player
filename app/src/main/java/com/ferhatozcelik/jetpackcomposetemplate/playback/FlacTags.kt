package com.ferhatozcelik.jetpackcomposetemplate.playback

/**
 * Title, artist, album and cover art from a FLAC file's own metadata blocks.
 *
 * ExoPlayer reads these itself for the formats it parses, but FLAC reaches it already decoded
 * (as WAV, see [DecodedWavDataSource]), so the app reads them here instead.
 */
object FlacTags {

    class Tags(val title: String?, val artist: String?, val album: String?, val picture: ByteArray?)

    private const val TYPE_VORBIS_COMMENT = 4
    private const val TYPE_PICTURE = 6
    private const val FRONT_COVER = 3
    private const val MAX_COMMENTS_BYTES = 1 shl 20 // Comments are a few hundred bytes; skip absurd ones
    private const val MAX_PICTURE_BYTES = 16 shl 20

    /** Returns null for files that aren't FLAC or carry no tags. */
    fun read(source: ByteSource): Tags? {
        var offset = 0L
        val head = source.read(0, 10)
        if (head.size >= 10 && head.hasAt(0, "ID3")) offset = id3Size(head)
        if (!source.read(offset, 4).hasAt(0, "fLaC")) return null
        offset += 4

        var comments: Map<String, String> = emptyMap()
        var picture: ByteArray? = null
        var pictureIsFront = false
        while (true) {
            val header = source.read(offset, 4)
            if (header.size < 4) break
            val last = header.u(0) and 0x80 != 0
            val type = header.u(0) and 0x7F
            val length = (header.u(1) shl 16) or (header.u(2) shl 8) or header.u(3)
            val body = offset + 4
            when {
                type == TYPE_VORBIS_COMMENT && length <= MAX_COMMENTS_BYTES ->
                    comments = parseComments(source.read(body, length))
                type == TYPE_PICTURE && !pictureIsFront && length <= MAX_PICTURE_BYTES ->
                    parsePicture(source.read(body, length))?.let { (pictureType, data) ->
                        if (picture == null || pictureType == FRONT_COVER) {
                            picture = data
                            pictureIsFront = pictureType == FRONT_COVER
                        }
                    }
            }
            if (last || type == 0x7F) break // 0x7F is invalid: not a metadata block
            offset = body + length
        }

        val tags = Tags(comments["TITLE"], comments["ARTIST"], comments["ALBUM"], picture)
        return if (tags.title == null && tags.artist == null && tags.album == null && tags.picture == null) null else tags
    }

    /** Vorbis comments: little-endian lengths, then "KEY=value" in UTF-8. Keys are case-insensitive. */
    private fun parseComments(b: ByteArray): Map<String, String> {
        val result = HashMap<String, String>()
        var p = 0
        fun int(): Int? = if (p + 4 > b.size) null else (b.u(p) or (b.u(p + 1) shl 8) or (b.u(p + 2) shl 16) or (b.u(p + 3) shl 24)).also { p += 4 }
        val vendor = int() ?: return result
        if (vendor < 0 || vendor > b.size - p) return result
        p += vendor
        val count = int() ?: return result
        repeat(count) {
            val length = int() ?: return result
            if (length < 0 || length > b.size - p) return result
            val text = String(b, p, length, Charsets.UTF_8)
            p += length
            val eq = text.indexOf('=')
            if (eq > 0) {
                val key = text.substring(0, eq).uppercase()
                val value = text.substring(eq + 1).trim()
                // Repeated keys (several artists) are joined, as most players show them.
                if (value.isNotEmpty()) result[key] = result[key]?.let { "$it, $value" } ?: value
            }
        }
        return result
    }

    /** A PICTURE block: big-endian fields, then the image bytes. Returns its type and data. */
    private fun parsePicture(b: ByteArray): Pair<Int, ByteArray>? {
        var p = 0
        fun int(): Int? = if (p + 4 > b.size) null else ((b.u(p) shl 24) or (b.u(p + 1) shl 16) or (b.u(p + 2) shl 8) or b.u(p + 3)).also { p += 4 }
        val type = int() ?: return null
        val mimeLength = int() ?: return null
        if (mimeLength < 0 || mimeLength > b.size - p) return null
        val mime = String(b, p, mimeLength, Charsets.US_ASCII)
        p += mimeLength
        if (mime == "-->") return null // A link to an image elsewhere, not the image itself
        val descriptionLength = int() ?: return null
        if (descriptionLength < 0 || descriptionLength > b.size - p) return null
        p += descriptionLength + 16 // Description, then width, height, depth and palette size
        val length = int() ?: return null
        if (length <= 0 || length > b.size - p) return null
        return type to b.copyOfRange(p, p + length)
    }

    private fun id3Size(b: ByteArray): Long {
        var size = 0L
        for (i in 6..9) size = (size shl 7) or (b.u(i) and 0x7F).toLong()
        val footer = if (b.u(5) and 0x10 != 0) 10 else 0
        return 10 + size + footer
    }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF

    private fun ByteArray.hasAt(offset: Int, text: String): Boolean {
        if (size < offset + text.length) return false
        for (i in text.indices) if (this[offset + i] != text[i].code.toByte()) return false
        return true
    }
}
