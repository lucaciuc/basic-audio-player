package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.FileInfo
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.TagReader
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.bin
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.comments
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.id3Frame
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.id3Tag
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.mp3Frames
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.streamInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagWriterTest {

    private class MemoryFile(var bytes: ByteArray) : FileIO {
        override fun size() = bytes.size.toLong()

        override fun read(offset: Long, length: Int): ByteArray =
            if (offset >= bytes.size) ByteArray(0) else bytes.copyOfRange(offset.toInt(), minOf(bytes.size.toLong(), offset + length).toInt())

        override fun write(offset: Long, bytes: ByteArray) {
            val end = offset.toInt() + bytes.size
            if (end > this.bytes.size) this.bytes = this.bytes.copyOf(end)
            bytes.copyInto(this.bytes, offset.toInt())
        }

        override fun truncate(size: Long) {
            bytes = bytes.copyOf(size.toInt())
        }
    }

    private fun write(original: ByteArray, name: String, changes: TagChanges): Pair<TagWriter.Result, ByteArray> {
        val file = MemoryFile(original.copyOf())
        val result = TagWriter.write(file, MemoryFile(original.copyOf()), name, changes)
        return result to file.bytes
    }

    private fun info(b: ByteArray, name: String): FileInfo = TagReader.read(MemoryFile(b).asSource(), b.size.toLong(), name)!!

    private fun ByteArray.contains(text: String): Boolean = String(this, Charsets.ISO_8859_1).contains(text)

    private fun ByteArray.endsWith(tail: ByteArray) = size >= tail.size && copyOfRange(size - tail.size, size).contentEquals(tail)

    private val picture = ByteArray(3000) { (it % 251).toByte() }

    private fun mp3(padding: Int): ByteArray = id3Tag(
        3,
        id3Frame("TIT2", 0, "Old".toByteArray()),
        id3Frame("TPE1", 0, "Old Artist".toByteArray()),
        id3Frame("APIC", 0, "image/jpeg\u0000\u0003\u0000".toByteArray(Charsets.ISO_8859_1) + picture),
        padding = padding,
    ) + mp3Frames()

    @Test
    fun mp3InPlaceKeepsOtherFramesAndAudio() {
        val original = mp3(padding = 1000)
        val changes = TagChanges(title = "New Title", artist = "Ünïcødé Ärtist ✓", year = 2020, genre = "Rock", track = 7)
        val (result, written) = write(original, "a.mp3", changes)
        assertEquals(TagWriter.Result.WRITTEN, result)
        assertEquals(original.size, written.size) // Fitted in the old tag's padding
        val i = info(written, "a.mp3")
        assertEquals("New Title", i.title)
        assertEquals("Ünïcødé Ärtist ✓", i.artist)
        assertEquals(2020, i.year)
        assertEquals("Rock", i.genre)
        assertEquals(7, i.track)
        assertTrue(written.contains("APIC"))
        assertTrue(written.endsWith(mp3Frames()))
    }

    @Test
    fun mp3GrowsWhenTheTagNoLongerFits() {
        val original = mp3(padding = 0)
        val longAlbum = "Album ".repeat(400)
        val (result, written) = write(original, "a.mp3", TagChanges(album = longAlbum))
        assertEquals(TagWriter.Result.WRITTEN, result)
        assertTrue(written.size > original.size)
        assertEquals(longAlbum.trim(), info(written, "a.mp3").album)
        assertEquals("Old", info(written, "a.mp3").title) // Untouched fields stay
        assertTrue(written.endsWith(mp3Frames()))
    }

    @Test
    fun mp3WithoutATagGetsOne() {
        val (result, written) = write(mp3Frames(), "a.mp3", TagChanges(title = "Fresh"))
        assertEquals(TagWriter.Result.WRITTEN, result)
        assertEquals("Fresh", info(written, "a.mp3").title)
        assertTrue(written.endsWith(mp3Frames()))
    }

    @Test
    fun mp3ClearingAFieldAlsoClearsTheV1Tag() {
        val v1 = bin {
            ascii("TAG"); ascii("V1 Title".padEnd(30, '\u0000')); ascii("V1 Artist".padEnd(30, '\u0000'))
            zeros(30); ascii("1999"); zeros(30); u8(255)
        }
        val (result, written) = write(mp3(padding = 200) + v1, "a.mp3", TagChanges(artist = "", year = 0))
        assertEquals(TagWriter.Result.WRITTEN, result)
        val i = info(written, "a.mp3")
        assertNull(i.artist)
        assertEquals(0, i.year)
        assertEquals("Old", i.title)
    }

    @Test
    fun oldId3VersionsAreLeftAlone() {
        val v22 = bin { ascii("ID3"); u8(2); u8(0); u8(0); u8(0); u8(0); u8(0); u8(16); zeros(16) } + mp3Frames()
        val (result, written) = write(v22, "a.mp3", TagChanges(title = "X"))
        assertEquals(TagWriter.Result.UNSUPPORTED, result)
        assertArrayEquals(v22, written)
    }

    private val audio = ByteArray(5000) { (it * 31).toByte() }

    private fun flac(padding: Int?): ByteArray {
        val comment = comments("TITLE=Old", "ARTIST=A", "artist=B", "REPLAYGAIN_TRACK_GAIN=-3.0 dB", "GENRE=Rock")
        val pictureBlock = bin { be32(3); be32(10); ascii("image/jpeg"); be32(0); zeros(16); be32(picture.size.toLong()); bytes(picture) }
        return bin {
            ascii("fLaC")
            u8(0); u8(0); u8(0); u8(34); bytes(streamInfo(48_000, 2, 24, 480_000))
            u8(4); u8(comment.size shr 16); u8(comment.size shr 8); u8(comment.size); bytes(comment)
            val last = if (padding == null) 0x80 else 0
            u8(6 or last); u8(pictureBlock.size shr 16); u8(pictureBlock.size shr 8); u8(pictureBlock.size); bytes(pictureBlock)
            if (padding != null) { u8(0x81); u8(padding shr 16); u8(padding shr 8); u8(padding); zeros(padding) }
            bytes(audio)
        }
    }

    @Test
    fun flacInPlaceUsesThePadding() {
        val original = flac(padding = 4096)
        val (result, written) = write(original, "a.flac", TagChanges(artist = "Solo", album = "New", genre = ""))
        assertEquals(TagWriter.Result.WRITTEN, result)
        assertEquals(original.size, written.size)
        val i = info(written, "a.flac")
        assertEquals("Solo", i.artist) // Both old ARTIST entries replaced
        assertEquals("New", i.album)
        assertEquals("Old", i.title)
        assertNull(i.genre)
        assertEquals(24, i.bitsPerSample)
        assertTrue(written.contains("REPLAYGAIN_TRACK_GAIN=-3.0 dB"))
        assertTrue(written.contains("image/jpeg"))
        assertTrue(written.endsWith(audio))
    }

    @Test
    fun flacGrowsWithoutPadding() {
        val original = flac(padding = null)
        val (result, written) = write(original, "a.flac", TagChanges(title = "A much longer title than before"))
        assertEquals(TagWriter.Result.WRITTEN, result)
        assertTrue(written.size > original.size)
        assertEquals("A much longer title than before", info(written, "a.flac").title)
        assertTrue(written.contains("image/jpeg"))
        assertTrue(written.endsWith(audio))
    }

    @Test
    fun otherFormatsAreNotWritten() {
        val wav = bin { ascii("RIFF"); zeros(4); ascii("WAVE"); zeros(100) }
        assertEquals(TagWriter.Result.UNSUPPORTED, write(wav, "a.wav", TagChanges(title = "X")).first)
    }
}
