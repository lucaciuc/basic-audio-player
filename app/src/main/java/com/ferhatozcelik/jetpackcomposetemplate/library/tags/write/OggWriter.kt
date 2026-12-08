package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.be16
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.hasAt
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.le32
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.u8
import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource
import java.io.ByteArrayOutputStream

/**
 * Writes Ogg tags (Vorbis, Opus, Speex, FLAC in Ogg): the comment packet is rebuilt and the
 * header packets after the first page are laid out on new pages. If that takes a different
 * number of pages, every audio page after them is renumbered (with a new checksum); their
 * contents never change. Files with more than one stream are left alone.
 */
internal object OggWriter {

    private const val MAX_HEADERS = 16 * 1024 * 1024

    private enum class Kind { VORBIS, OPUS, SPEEX, FLAC }

    private class Page(val offset: Long, val header: ByteArray, val bodySize: Int) {
        val bodyOffset get() = offset + header.size
        val end get() = bodyOffset + bodySize
        val type get() = header.u8(5)
        val serial get() = header.le32(14)
        val sequence get() = header.le32(18)
        val segments get() = header.u8(26)
        fun lacing(i: Int) = header.u8(27 + i)
    }

    private fun page(source: ByteSource, offset: Long): Page? {
        val h = source.read(offset, 27)
        if (h.size < 27 || !h.hasAt(0, "OggS") || h.u8(4) != 0) return null
        val n = h.u8(26)
        val lacing = source.read(offset + 27, n)
        if (lacing.size < n) return null
        var body = 0
        for (i in 0 until n) body += lacing.u8(i)
        return Page(offset, h + lacing, body)
    }

    fun plan(source: ByteSource, size: Long, changes: TagChanges): Plan? {
        val first = page(source, 0) ?: return null
        if (first.type and 0x02 == 0) return null // Not the start of a stream
        val serial = first.serial

        // The header packets, and the pages they fill.
        val packets = ArrayList<ByteArray>()
        val headerPages = ArrayList<Page>()
        var packet = ByteArrayOutputStream()
        var count = Int.MAX_VALUE
        var firstPageClean = false
        var offset = 0L
        while (packets.size < count) {
            val pg = page(source, offset) ?: return null
            if (pg.serial != serial || headerPages.size > 10_000) return null
            headerPages += pg
            val body = source.read(pg.bodyOffset, pg.bodySize)
            if (body.size < pg.bodySize) return null
            var at = 0
            for (s in 0 until pg.segments) {
                val length = pg.lacing(s)
                packet.write(body, at, length)
                at += length
                if (packet.size() > MAX_HEADERS) return null
                if (length == 255) continue
                packets += packet.toByteArray()
                packet = ByteArrayOutputStream()
                val lastOnPage = s == pg.segments - 1
                if (packets.size == 1) {
                    count = headerCount(packets[0]) ?: return null
                    firstPageClean = pg.offset == 0L && lastOnPage
                }
                if (packets.size == count) {
                    if (!lastOnPage) return null // Audio starting on the last header page: not handled
                    break
                }
            }
            offset = pg.end
        }
        if (!firstPageClean || count < 2) return null

        val kind = kindOf(packets[0]) ?: return null
        val commentIndex = when (kind) {
            Kind.FLAC -> (1 until packets.size).firstOrNull { packets[it].isNotEmpty() && packets[it].u8(0) and 0x7F == 4 } ?: return null
            else -> 1
        }
        val comments = comments(kind, packets[commentIndex], changes.asText()) ?: return null
        val headers = packets.drop(1).toMutableList()
        headers[commentIndex - 1] = comments
        val newPages = paginate(headers, serial, first.sequence + 1)
        val shift = newPages.size - (headerPages.size - 1)
        val audioStart = headerPages.last().end
        val newAudioStart = first.end + newPages.sumOf { it.size.toLong() }

        val pieces = arrayListOf<Piece>(Piece.Copy(0, first.end))
        newPages.forEach { pieces += Piece.Data(it) }
        if (shift == 0) {
            pieces += Piece.Copy(audioStart, size - audioStart)
        } else {
            var at = audioStart
            while (at < size) {
                val pg = page(source, at) ?: return null
                if (pg.serial != serial) return null // Several streams in one file: not handled
                val body = source.read(pg.bodyOffset, pg.bodySize)
                if (body.size < pg.bodySize) return null
                val header = pg.header.copyOf()
                putLe32(header, 18, pg.sequence + shift)
                putLe32(header, 22, 0)
                putLe32(header, 22, OggCrc.of(header, body))
                pieces += Piece.Data(header)
                pieces += Piece.Copy(pg.bodyOffset, pg.bodySize.toLong())
                at = pg.end
            }
        }
        return Plan(pieces, audioStart, newAudioStart, size - audioStart) { written, original ->
            sameAudio(written.asSource(), newAudioStart, written.size(), original.asSource(), audioStart, original.size())
        }
    }

    private fun kindOf(id: ByteArray): Kind? = when {
        id.size >= 7 && id.u8(0) == 1 && id.hasAt(1, "vorbis") -> Kind.VORBIS
        id.hasAt(0, "OpusHead") -> Kind.OPUS
        id.hasAt(0, "Speex   ") -> Kind.SPEEX
        id.size >= 9 && id.u8(0) == 0x7F && id.hasAt(1, "FLAC") -> Kind.FLAC
        else -> null
    }

    /** How many header packets the stream has, from its first one. */
    private fun headerCount(id: ByteArray): Int? = when (kindOf(id)) {
        Kind.VORBIS -> 3
        Kind.OPUS -> 2
        Kind.SPEEX -> if (id.size >= 72) 2 + id.le32(68).toInt().coerceIn(0, 16) else null
        Kind.FLAC -> id.be16(7).takeIf { it > 0 }?.plus(1)
        null -> null
    }

    /** The new comment packet, framed the way each codec frames it. */
    private fun comments(kind: Kind, old: ByteArray, text: Map<String, String?>): ByteArray? = when (kind) {
        Kind.VORBIS -> {
            if (old.size < 7 || old.u8(0) != 3 || !old.hasAt(1, "vorbis")) null
            else CommentEditor.edit(old, 7, text)?.let { old.copyOf(7) + it.comments + (if (it.rest.isEmpty()) byteArrayOf(1) else it.rest) }
        }
        Kind.OPUS -> {
            if (!old.hasAt(0, "OpusTags")) null
            else CommentEditor.edit(old, 8, text)?.let { old.copyOf(8) + it.comments + it.rest }
        }
        Kind.SPEEX -> CommentEditor.edit(old, 0, text)?.let { it.comments + it.rest }
        Kind.FLAC -> CommentEditor.edit(old, 4, text)?.let {
            val n = it.comments.size
            if (n >= 1 shl 24) null else byteArrayOf(old[0], (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()) + it.comments
        }
    }

    /** Header packets on pages: up to 255 segments a page, granule 0 where a packet ends there (-1 otherwise). */
    private fun paginate(packets: List<ByteArray>, serial: Long, firstSequence: Long): List<ByteArray> {
        class Segment(val packet: ByteArray, val from: Int, val length: Int, val ends: Boolean)
        val segments = ArrayList<Segment>()
        for (p in packets) {
            var at = 0
            while (p.size - at >= 255) {
                segments += Segment(p, at, 255, false)
                at += 255
            }
            segments += Segment(p, at, p.size - at, true)
        }
        val pages = ArrayList<ByteArray>()
        var i = 0
        var sequence = firstSequence
        var continued = false
        while (i < segments.size) {
            val onPage = segments.subList(i, minOf(i + 255, segments.size))
            val bodySize = onPage.sumOf { it.length }
            val page = ByteArray(27 + onPage.size + bodySize)
            "OggS".forEachIndexed { k, c -> page[k] = c.code.toByte() }
            page[5] = if (continued) 1 else 0
            val granule = if (onPage.any { it.ends }) 0L else -1L
            for (k in 0..7) page[6 + k] = (granule shr (8 * k)).toByte()
            putLe32(page, 14, serial)
            putLe32(page, 18, sequence++)
            page[26] = onPage.size.toByte()
            onPage.forEachIndexed { k, s -> page[27 + k] = s.length.toByte() }
            var at = 27 + onPage.size
            for (s in onPage) {
                s.packet.copyInto(page, at, s.from, s.from + s.length)
                at += s.length
            }
            putLe32(page, 22, OggCrc.of(page))
            continued = !onPage.last().ends
            pages += page
            i += onPage.size
        }
        return pages
    }

    /** The audio pages hold the same packets, positions and stream in both files; new checksums are right. */
    private fun sameAudio(a: ByteSource, aStart: Long, aSize: Long, b: ByteSource, bStart: Long, bSize: Long): Boolean {
        var pa = aStart
        var pb = bStart
        while (pa < aSize && pb < bSize) {
            val x = page(a, pa) ?: return false
            val y = page(b, pb) ?: return false
            if (x.type != y.type || x.serial != y.serial) return false
            if (!x.header.copyOfRange(6, 14).contentEquals(y.header.copyOfRange(6, 14))) return false // Granule
            if (!x.header.copyOfRange(26, x.header.size).contentEquals(y.header.copyOfRange(26, y.header.size))) return false
            val bodyA = a.read(x.bodyOffset, x.bodySize)
            val bodyB = b.read(y.bodyOffset, y.bodySize)
            if (!bodyA.contentEquals(bodyB)) return false
            if (checksumOk(y.header, bodyB) && !checksumOk(x.header, bodyA)) return false
            pa = x.end
            pb = y.end
        }
        return pa >= aSize && pb >= bSize
    }

    private fun checksumOk(header: ByteArray, body: ByteArray): Boolean {
        val h = header.copyOf()
        putLe32(h, 22, 0)
        return OggCrc.of(h, body) == header.le32(22)
    }

    private fun putLe32(b: ByteArray, at: Int, v: Long) {
        for (i in 0..3) b[at + i] = (v shr (8 * i)).toByte()
    }
}

/** Ogg's page checksum: CRC-32 with polynomial 0x04C11DB7, no reflection, starting from 0. */
internal object OggCrc {
    private val TABLE = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r and Int.MIN_VALUE != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    /** Over [parts] laid end to end (the page header with its checksum field zeroed, then the body). */
    fun of(vararg parts: ByteArray): Long {
        var crc = 0
        for (part in parts) for (b in part) crc = (crc shl 8) xor TABLE[((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF]
        return crc.toLong() and 0xFFFFFFFFL
    }
}
