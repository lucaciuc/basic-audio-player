package com.ferhatozcelik.jetpackcomposetemplate.playback

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlacTagsTest {

    private fun source(bytes: ByteArray) = ByteSource { offset, length ->
        val start = offset.toInt().coerceAtMost(bytes.size)
        bytes.copyOfRange(start, (start + length).coerceAtMost(bytes.size))
    }

    private fun block(type: Int, body: ByteArray, last: Boolean = false): ByteArray =
        byteArrayOf(((if (last) 0x80 else 0) or type).toByte(), (body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte()) + body

    private fun comments(vararg entries: String): ByteArray {
        val out = ByteArrayOutputStream()
        fun int(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        val vendor = "reference libFLAC 1.5.0".toByteArray()
        int(vendor.size); out.write(vendor)
        int(entries.size)
        for (e in entries) { val b = e.toByteArray(); int(b.size); out.write(b) }
        return out.toByteArray()
    }

    private fun picture(type: Int, data: ByteArray, mime: String = "image/png"): ByteArray {
        val out = ByteArrayOutputStream()
        fun int(v: Int) = out.write(ByteBuffer.allocate(4).putInt(v).array())
        int(type)
        int(mime.length); out.write(mime.toByteArray())
        val description = "Cover".toByteArray()
        int(description.size); out.write(description)
        repeat(4) { int(0) } // width, height, depth, colors
        int(data.size); out.write(data)
        return out.toByteArray()
    }

    private val streamInfo = block(0, ByteArray(34))
    private fun flac(vararg blocks: ByteArray) = "fLaC".toByteArray() + blocks.reduce { a, b -> a + b } + ByteArray(100)

    @Test
    fun readsCommentsAndFrontCover() {
        val back = byteArrayOf(1, 2, 3)
        val front = byteArrayOf(9, 8, 7, 6)
        val file = flac(
            streamInfo,
            block(1, ByteArray(20)), // padding
            block(4, comments("title=Hate Me", "ARTIST=One", "Artist=Two", "ALBUM=Album", "EMPTY=")),
            block(6, picture(4, back)),
            block(6, picture(3, front), last = true),
        )
        val tags = FlacTags.read(source(file))!!
        assertEquals("Hate Me", tags.title)
        assertEquals("One, Two", tags.artist)
        assertEquals("Album", tags.album)
        assertArrayEquals(front, tags.picture)
    }

    @Test
    fun takesAnyPictureWithoutFrontCover() {
        val other = byteArrayOf(5, 5)
        val tags = FlacTags.read(source(flac(streamInfo, block(6, picture(0, other), last = true))))!!
        assertArrayEquals(other, tags.picture)
        assertNull(tags.title)
    }

    @Test
    fun skipsLinkedPictures() {
        val file = flac(streamInfo, block(6, picture(3, "http://x".toByteArray(), mime = "-->"), last = true))
        assertNull(FlacTags.read(source(file)))
    }

    @Test
    fun readsPastId3Tag() {
        val tag = ByteArray(10 + 200)
        "ID3".toByteArray().copyInto(tag)
        tag[3] = 4
        tag[8] = (200 ushr 7).toByte(); tag[9] = (200 and 0x7F).toByte()
        val file = tag + flac(streamInfo, block(4, comments("TITLE=After ID3"), last = true))
        assertEquals("After ID3", FlacTags.read(source(file))!!.title)
    }

    @Test
    fun nothingForOtherFilesOrUntaggedFlac() {
        assertNull(FlacTags.read(source("OggS".toByteArray() + ByteArray(60))))
        assertNull(FlacTags.read(source(flac(block(0, ByteArray(34), last = true)))))
    }

    @Test
    fun survivesTruncatedBlocks() {
        val broken = "fLaC".toByteArray() + block(0, ByteArray(34)) + byteArrayOf(4, 0, 1, 0) + ByteArray(10)
        assertNull(FlacTags.read(source(broken)))
    }
}
