package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

// Reading numbers and text out of file headers. Out-of-range reads throw, and every reader
// is called under runCatching, so a damaged file just yields no tags.

internal fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF

internal fun ByteArray.be16(i: Int): Int = (u8(i) shl 8) or u8(i + 1)

internal fun ByteArray.be32(i: Int): Long =
    (u8(i).toLong() shl 24) or (u8(i + 1).toLong() shl 16) or (u8(i + 2).toLong() shl 8) or u8(i + 3).toLong()

internal fun ByteArray.be64(i: Int): Long = (be32(i) shl 32) or be32(i + 4)

internal fun ByteArray.le16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)

internal fun ByteArray.le32(i: Int): Long =
    u8(i).toLong() or (u8(i + 1).toLong() shl 8) or (u8(i + 2).toLong() shl 16) or (u8(i + 3).toLong() shl 24)

internal fun ByteArray.le64(i: Int): Long = le32(i) or (le32(i + 4) shl 32)

/** ID3's 28-bit sizes: four bytes of seven bits each. */
internal fun ByteArray.syncsafe(i: Int): Long {
    var size = 0L
    for (k in i until i + 4) size = (size shl 7) or (u8(k) and 0x7F).toLong()
    return size
}

internal fun ByteArray.hasAt(i: Int, text: String): Boolean {
    if (i < 0 || size < i + text.length) return false
    for (k in text.indices) if (this[i + k] != text[k].code.toByte()) return false
    return true
}

internal fun ByteArray.latin1(i: Int, n: Int): String = String(this, i, n, Charsets.ISO_8859_1)

/** A fixed-size text field: up to the first NUL, trimmed, control characters dropped. Null if empty. */
internal fun ByteArray.fixedText(i: Int, n: Int): String? {
    if (i >= size) return null
    var end = i
    val last = minOf(size, i + n)
    while (end < last && this[end] != 0.toByte()) end++
    return decodeText(this, i, end - i).filter { it >= ' ' }.trim().ifEmpty { null }
}

/** UTF-8 if the bytes are valid UTF-8, otherwise Latin-1: what tags without a stated encoding hold. */
internal fun decodeText(b: ByteArray, offset: Int, length: Int): String = try {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(b, offset, length))
        .toString()
} catch (e: CharacterCodingException) {
    String(b, offset, length, Charsets.ISO_8859_1)
}
