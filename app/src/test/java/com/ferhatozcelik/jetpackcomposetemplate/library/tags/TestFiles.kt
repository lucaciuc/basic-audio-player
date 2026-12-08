package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import com.ferhatozcelik.jetpackcomposetemplate.playback.ByteSource
import java.io.ByteArrayOutputStream

/** Builds small audio files byte by byte for the reader tests. */
internal class Bin {
    private val out = ByteArrayOutputStream()
    val size get() = out.size()

    fun u8(v: Int) = apply { out.write(v and 0xFF) }
    fun be16(v: Int) = apply { u8(v shr 8); u8(v) }
    fun be32(v: Long) = apply { for (s in 24 downTo 0 step 8) u8((v shr s).toInt()) }
    fun le16(v: Int) = apply { u8(v); u8(v shr 8) }
    fun le32(v: Long) = apply { for (s in 0..24 step 8) u8((v shr s).toInt()) }
    fun le64(v: Long) = apply { for (s in 0..56 step 8) u8((v shr s).toInt()) }
    fun ascii(s: String) = apply { out.write(s.toByteArray(Charsets.ISO_8859_1)) }
    fun utf8(s: String) = apply { out.write(s.toByteArray(Charsets.UTF_8)) }
    fun bytes(b: ByteArray) = apply { out.write(b) }
    fun zeros(n: Int) = apply { out.write(ByteArray(n)) }
    fun bytes(): ByteArray = out.toByteArray()
}

internal fun bin(build: Bin.() -> Unit): ByteArray = Bin().apply(build).bytes()

internal fun source(b: ByteArray) = ByteSource { offset, length ->
    if (offset >= b.size || offset < 0) ByteArray(0) else b.copyOfRange(offset.toInt(), minOf(b.size.toLong(), offset + length).toInt())
}

internal fun read(b: ByteArray, name: String): FileInfo? = TagReader.read(source(b), b.size.toLong(), name)

/** A Vorbis comment block. */
internal fun comments(vararg items: String) = bin {
    val vendor = "test"
    le32(vendor.length.toLong()); ascii(vendor)
    le32(items.size.toLong())
    for (item in items) {
        val b = item.toByteArray(Charsets.UTF_8)
        le32(b.size.toLong()); bytes(b)
    }
}

/** A FLAC STREAMINFO block body (34 bytes). */
internal fun streamInfo(rate: Int, channels: Int, bits: Int, samples: Long) = bin {
    zeros(10)
    u8(rate shr 12)
    u8(rate shr 4)
    u8(((rate and 0xF) shl 4) or ((channels - 1) shl 1) or ((bits - 1) shr 4))
    u8((((bits - 1) and 0xF) shl 4) or ((samples shr 32).toInt() and 0xF))
    be32(samples and 0xFFFFFFFFL)
    zeros(16) // MD5
}

/** One Ogg page holding whole packets. */
internal fun oggPage(serial: Long, sequence: Long, granule: Long, type: Int, vararg packets: ByteArray) = bin {
    val lacing = Bin()
    for (p in packets) {
        var left = p.size
        while (left >= 255) { lacing.u8(255); left -= 255 }
        lacing.u8(left)
    }
    ascii("OggS"); u8(0); u8(type); le64(granule); le32(serial); le32(sequence); le32(0)
    u8(lacing.size); bytes(lacing.bytes())
    for (p in packets) bytes(p)
}.also { page ->
    // A real checksum, as in real files.
    val crc = com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.OggCrc.of(page)
    for (i in 0..3) page[22 + i] = (crc shr (8 * i)).toByte()
}

/** An MP4 box. */
internal fun box(type: String, vararg content: ByteArray) = bin {
    val body = content.fold(ByteArray(0)) { acc, b -> acc + b }
    be32((8 + body.size).toLong()); ascii(type); bytes(body)
}

/** An ID3v2.3/2.4 text frame. */
internal fun id3Frame(id: String, encoding: Int, text: ByteArray, version: Int = 3) = bin {
    val body = byteArrayOf(encoding.toByte()) + text
    ascii(id)
    if (version == 4) {
        val n = body.size
        u8((n shr 21) and 0x7F); u8((n shr 14) and 0x7F); u8((n shr 7) and 0x7F); u8(n and 0x7F)
    } else {
        be32(body.size.toLong())
    }
    be16(0); bytes(body)
}

internal fun id3Tag(version: Int, vararg frames: ByteArray, padding: Int = 16) = bin {
    val body = frames.fold(ByteArray(0)) { acc, b -> acc + b } + ByteArray(padding)
    val n = body.size
    ascii("ID3"); u8(version); u8(0); u8(0)
    u8((n shr 21) and 0x7F); u8((n shr 14) and 0x7F); u8((n shr 7) and 0x7F); u8(n and 0x7F)
    bytes(body)
}

/** Two MPEG-1 Layer III frames, 128 kbps, 44.1 kHz, joint stereo; the first can carry a Xing header. */
internal fun mp3Frames(xingFrames: Long? = null): ByteArray {
    val frameLength = 144 * 128_000 / 44_100 // 417
    val first = bin {
        u8(0xFF); u8(0xFB); u8(0x90); u8(0x64)
        zeros(32) // Side information
        if (xingFrames != null) { ascii("Xing"); be32(1); be32(xingFrames) }
    }
    val audio = ByteArray(frameLength - first.size) { (it * 7).toByte() } // Not all zeros, so a moved byte shows
    return first + audio + bin { u8(0xFF); u8(0xFB); u8(0x90); u8(0x64) } + ByteArray(frameLength - 4) { (it * 13).toByte() }
}
