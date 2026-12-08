package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.be16
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.be32
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.be64
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.hasAt
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.latin1
import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource
import java.io.ByteArrayOutputStream

/**
 * Writes MP4 tags (.m4a, .m4b): the iTunes-style items in moov/udta/meta/ilst, created if
 * missing, other items (cover art, custom fields) kept. The moov box changes size; when it
 * sits in front of the audio, a free box after it absorbs that if it can, or else every
 * chunk offset (stco/co64) is moved by the same amount. Fragmented files are left alone.
 */
internal object Mp4Writer {

    private const val MAX_MOOV = 64 * 1024 * 1024
    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl", "udta", "meta", "ilst")

    /** A box: either a container of [children] or a leaf with a raw [payload]. */
    private class Box(
        val type: String,
        val prefix: ByteArray = ByteArray(0), // A full box's version and flags (meta)
        val payload: ByteArray? = null,
        val children: MutableList<Box>? = null,
        val tail: ByteArray = ByteArray(0), // Bytes after the last child (some udta end with four zeros)
    ) {
        fun size(): Long = 8L + prefix.size + tail.size + (payload?.size?.toLong() ?: children!!.sumOf { it.size() })

        fun write(out: ByteArrayOutputStream) {
            val size = size()
            require(size <= 0xFFFFFFFFL)
            for (s in 24 downTo 0 step 8) out.write((size shr s).toInt() and 0xFF)
            out.write(type.toByteArray(Charsets.ISO_8859_1))
            out.write(prefix)
            payload?.let { out.write(it) } ?: children!!.forEach { it.write(out) }
            out.write(tail)
        }
    }

    private class TopBox(val type: String, val offset: Long, val length: Long, val header: Int) {
        val end get() = offset + length
    }

    fun plan(source: ByteSource, size: Long, changes: TagChanges): Plan? {
        if (!source.read(4, 4).hasAt(0, "ftyp")) return null
        val top = ArrayList<TopBox>()
        var pos = 0L
        while (pos + 8 <= size) {
            val h = source.read(pos, 16)
            if (h.size < 8) return null
            var length = h.be32(0)
            var header = 8
            if (length == 1L) {
                if (h.size < 16) return null
                length = h.be64(8)
                header = 16
            } else if (length == 0L) {
                length = size - pos
            }
            if (length < header || pos + length > size) return null
            top += TopBox(h.latin1(4, 4), pos, length, header)
            pos += length
        }
        if (top.any { it.type in setOf("moof", "sidx", "mfra") }) return null // Fragmented
        val moovBox = top.singleOrNull { it.type == "moov" } ?: return null
        val mdat = top.filter { it.type == "mdat" }.maxByOrNull { it.length } ?: return null
        if (moovBox.length > MAX_MOOV) return null
        // Audio on both sides of moov: moving offsets would be wrong for part of it.
        val mdats = top.filter { it.type == "mdat" }
        if (mdats.any { it.offset < moovBox.offset } && mdats.any { it.offset > moovBox.offset }) return null

        val bytes = source.read(moovBox.offset, moovBox.length.toInt())
        val (children, tail) = parse(bytes, moovBox.header, bytes.size, 0) ?: return null
        val moov = Box("moov", children = children, tail = tail)
        if (!applyTags(moov, changes)) return null
        var newMoov = serialize(moov)
        val delta = newMoov.size - moovBox.length

        // Where the change in size goes.
        val audioAfter = top.any { it.type == "mdat" && it.offset > moovBox.offset }
        var filler: ByteArray? = null
        var restFrom = moovBox.end
        var shift = 0L
        if (audioAfter && delta != 0L) {
            val next = top.firstOrNull { it.offset == moovBox.end }?.takeIf { it.type == "free" || it.type == "skip" }
            val freeLeft = next?.let { it.length - delta }
            when {
                next != null && freeLeft != null && (freeLeft >= 8 || freeLeft == 0L) -> {
                    if (freeLeft > 0) filler = freeBox(freeLeft)
                    restFrom = next.end
                }
                delta < 0 && -delta >= 8 -> filler = freeBox(-delta)
                else -> {
                    if (!shiftChunkOffsets(moov.children!!, delta)) return null
                    newMoov = serialize(moov)
                    shift = delta
                }
            }
        }
        val pieces = arrayListOf<Piece>(Piece.Copy(0, moovBox.offset), Piece.Data(newMoov))
        filler?.let { pieces += Piece.Data(it) }
        pieces += Piece.Copy(restFrom, size - restFrom)

        val oldAudio = mdat.offset + mdat.header
        val newAudio = oldAudio + if (mdat.offset > moovBox.offset) shift else 0L
        return Plan(pieces, oldAudio, newAudio, mdat.length - mdat.header)
    }

    private fun parse(b: ByteArray, from: Int, to: Int, depth: Int): Pair<MutableList<Box>, ByteArray>? {
        val result = ArrayList<Box>()
        var p = from
        while (p + 8 <= to) {
            var length = b.be32(p)
            var header = 8
            if (length == 1L) {
                length = b.be64(p + 8)
                header = 16
            } else if (length == 0L) {
                length = (to - p).toLong()
            }
            if (length < header || p + length > to) {
                // Not a box: QuickTime ends some lists with four zero bytes. Kept as they are.
                if (b.copyOfRange(p, to).all { it == 0.toByte() }) break
                return null
            }
            val type = b.latin1(p + 4, 4)
            val bodyStart = p + header
            val bodyEnd = (p + length).toInt()
            result += if (type in CONTAINERS && depth < 12) {
                // An ISO meta box has 4 bytes of version and flags first; a QuickTime one doesn't.
                val prefix = if (type == "meta" && !b.hasAt(bodyStart + 4, "hdlr")) 4 else 0
                val (kids, kidsTail) = parse(b, bodyStart + prefix, bodyEnd, depth + 1) ?: return null
                Box(type, b.copyOfRange(bodyStart, bodyStart + prefix), children = kids, tail = kidsTail)
            } else {
                Box(type, payload = b.copyOfRange(bodyStart, bodyEnd))
            }
            p = bodyEnd
        }
        return result to b.copyOfRange(p, to)
    }

    private fun serialize(box: Box): ByteArray = ByteArrayOutputStream().also { box.write(it) }.toByteArray()

    /** Sets the changed items in moov/udta/meta/ilst, creating those boxes if needed. */
    private fun applyTags(moov: Box, changes: TagChanges): Boolean {
        val moovKids = moov.children ?: return false
        val udta = moovKids.firstOrNull { it.type == "udta" } ?: Box("udta", children = mutableListOf()).also { moovKids += it }
        val udtaKids = udta.children ?: return false
        val meta = udtaKids.firstOrNull { it.type == "meta" }
            ?: Box("meta", prefix = ByteArray(4), children = mutableListOf(handler())).also { udtaKids += it }
        val metaKids = meta.children ?: return false
        val ilst = metaKids.firstOrNull { it.type == "ilst" } ?: Box("ilst", children = mutableListOf()).also { metaKids += it }
        val items = ilst.children ?: return false

        fun text(type: String, value: String?) {
            if (value == null) return
            items.removeAll { it.type == type }
            if (value.isNotEmpty()) items += Box(type, payload = data(1, value.toByteArray(Charsets.UTF_8)))
        }
        fun number(type: String, value: Int?, length: Int) {
            if (value == null) return
            val total = items.firstOrNull { it.type == type }?.payload?.let(::numberTotal) ?: 0
            items.removeAll { it.type == type }
            if (value <= 0) return
            val v = ByteArray(length)
            v[2] = (value shr 8).toByte()
            v[3] = value.toByte()
            v[4] = (total shr 8).toByte()
            v[5] = total.toByte()
            items += Box(type, payload = data(0, v))
        }
        text("©nam", changes.title)
        text("©ART", changes.artist)
        text("©alb", changes.album)
        text("aART", changes.albumArtist)
        if (changes.genre != null) {
            items.removeAll { it.type == "gnre" } // The old numbered genre would show instead
            text("©gen", changes.genre)
        }
        changes.year?.let { text("©day", if (it > 0) it.toString() else "") }
        number("trkn", changes.track, 8)
        number("disk", changes.disc, 6)
        return true
    }

    /** An item's "data" box: type 1 is UTF-8 text, 0 binary. */
    private fun data(type: Int, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val size = 16 + value.size
        for (s in 24 downTo 0 step 8) out.write((size shr s) and 0xFF)
        out.write("data".toByteArray(Charsets.ISO_8859_1))
        for (s in 24 downTo 0 step 8) out.write((type shr s) and 0xFF)
        out.write(ByteArray(4)) // Locale
        out.write(value)
        return out.toByteArray()
    }

    /** The "of 12" in "track 3 of 12", from an old trkn or disk item. */
    private fun numberTotal(item: ByteArray): Int = if (item.size >= 22 && item.hasAt(4, "data")) item.be16(20) else 0

    /** The handler box iTunes puts in front of ilst. */
    private fun handler() = Box(
        "hdlr",
        payload = ByteArray(8) + "mdirappl".toByteArray(Charsets.ISO_8859_1) + ByteArray(9),
    )

    private fun freeBox(size: Long): ByteArray {
        val b = ByteArray(size.toInt())
        for (i in 0..3) b[i] = (size shr (24 - 8 * i)).toByte()
        "free".forEachIndexed { i, c -> b[4 + i] = c.code.toByte() }
        return b
    }

    /** Moves every chunk offset by [delta], for audio that moves by that much. */
    private fun shiftChunkOffsets(boxes: List<Box>, delta: Long): Boolean {
        for (box in boxes) {
            box.children?.let { if (!shiftChunkOffsets(it, delta)) return false }
            val p = box.payload ?: continue
            when (box.type) {
                "stco" -> {
                    if (p.size < 8) return false
                    val n = p.be32(4)
                    if (8 + 4 * n > p.size) return false
                    for (i in 0 until n.toInt()) {
                        val at = 8 + 4 * i
                        val v = p.be32(at) + delta
                        if (v < 0 || v > 0xFFFFFFFFL) return false
                        for (k in 0..3) p[at + k] = (v shr (24 - 8 * k)).toByte()
                    }
                }
                "co64" -> {
                    if (p.size < 8) return false
                    val n = p.be32(4)
                    if (8 + 8 * n > p.size) return false
                    for (i in 0 until n.toInt()) {
                        val at = 8 + 8 * i
                        val v = p.be64(at) + delta
                        for (k in 0..7) p[at + k] = (v shr (56 - 8 * k)).toByte()
                    }
                }
            }
        }
        return true
    }
}
