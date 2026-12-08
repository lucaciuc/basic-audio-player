package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

import com.ferhatozcelik.jetpackcomposetemplate.library.tags.FileInfo
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.TagReader
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.be32
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.bin
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.box
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.comments
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.le32
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.oggPage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** WAV, Ogg and M4A writing: tags read back right, audio untouched (or moved with its offsets). */
class MoreWritersTest {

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

    private fun write(original: ByteArray, name: String, changes: TagChanges): ByteArray {
        val file = MemoryFile(original.copyOf())
        assertEquals(TagWriter.Result.WRITTEN, TagWriter.write(file, MemoryFile(original.copyOf()), name, changes))
        return file.bytes
    }

    private fun info(b: ByteArray, name: String): FileInfo = TagReader.read(MemoryFile(b).asSource(), b.size.toLong(), name)!!

    private fun ByteArray.indexOf(text: String, from: Int = 0) = String(this, Charsets.ISO_8859_1).indexOf(text, from)

    private val audio = ByteArray(4000) { (it * 31 + 7).toByte() }

    // WAV

    private fun wav(listBeforeData: Boolean): ByteArray {
        val info = bin { ascii("INFO"); ascii("INAM"); le32(4); ascii("Old"); u8(0); ascii("IART"); le32(4); ascii("Art"); u8(0) }
        val list = bin { ascii("LIST"); le32(info.size.toLong()); bytes(info) }
        val fmt = bin { ascii("fmt "); le32(16); le16(1); le16(2); le32(44_100); le32(44_100L * 4); le16(4); le16(16) }
        val data = bin { ascii("data"); le32(audio.size.toLong()); bytes(audio) }
        val body = bin { ascii("WAVE"); bytes(fmt); if (listBeforeData) bytes(list); bytes(data); if (!listBeforeData) bytes(list) }
        return bin { ascii("RIFF"); le32(body.size.toLong()); bytes(body) }
    }

    private fun checkWav(original: ByteArray) {
        val written = write(original, "a.wav", TagChanges(title = "New", albumArtist = "Band", disc = 2))
        val i = info(written, "a.wav")
        assertEquals("New", i.title)
        assertEquals("Art", i.artist)
        assertEquals("Band", i.albumArtist)
        assertEquals(2, i.disc)
        assertEquals(written.size - 8L, written.le32(4))
        val dataAt = original.indexOf("data")
        assertEquals(dataAt, written.indexOf("data")) // The audio didn't move
        assertArrayEquals(audio, written.copyOfRange(dataAt + 8, dataAt + 8 + audio.size))
    }

    @Test
    fun wavWithTagsAfterTheAudio() = checkWav(wav(listBeforeData = false))

    @Test
    fun wavWithTagsBeforeTheAudio() = checkWav(wav(listBeforeData = true))

    // Ogg

    private val audioPages = listOf(ByteArray(900) { it.toByte() }, ByteArray(700) { (it * 3).toByte() }, ByteArray(500) { (it * 5).toByte() })

    private fun opus(): ByteArray {
        val head = bin { ascii("OpusHead"); u8(1); u8(2); le16(312); le32(48_000); le16(0); u8(0) }
        val tags = bin { ascii("OpusTags") } + comments("TITLE=Old", "ARTIST=Band")
        return oggPage(5, 0, 0, 2, head) + oggPage(5, 1, 0, 0, tags) +
            oggPage(5, 2, 48_000, 0, audioPages[0]) + oggPage(5, 3, 96_000, 0, audioPages[1]) +
            oggPage(5, 4, 312 + 48_000L * 3, 4, audioPages[2])
    }

    @Test
    fun opusSamePageCount() {
        val original = opus()
        val written = write(original, "a.opus", TagChanges(title = "New", year = 2024))
        val i = info(written, "a.opus")
        assertEquals("New", i.title)
        assertEquals("Band", i.artist)
        assertEquals(2024, i.year)
        assertEquals(3000L, i.durationMs)
        val audioAt = original.indexOf("OggS", original.indexOf("OpusTags"))
        val tail = original.copyOfRange(audioAt, original.size)
        assertArrayEquals(tail, written.copyOfRange(written.size - tail.size, written.size))
    }

    @Test
    fun opusWithACommentTooBigForOnePageRenumbersTheAudioPages() {
        val original = opus()
        val longAlbum = "x".repeat(70_000)
        val written = write(original, "a.opus", TagChanges(album = longAlbum))
        val i = info(written, "a.opus")
        assertEquals(longAlbum, i.album)
        assertEquals(3000L, i.durationMs)
        // Each audio page: same body, sequence number one higher (2, 3, 4 become 3, 4, 5), a valid checksum.
        fun header(body: ByteArray) = 27 + body.size / 255 + 1
        var at = written.size - audioPages.sumOf { header(it) + it.size }
        for ((k, body) in audioPages.withIndex()) {
            assertTrue(written.copyOfRange(at, at + 4).contentEquals("OggS".toByteArray()))
            assertEquals(3L + k, written.le32(at + 18))
            val pageLength = header(body) + body.size
            val page = written.copyOfRange(at, at + pageLength)
            assertArrayEquals(body, page.copyOfRange(header(body), pageLength))
            val crc = page.le32(22)
            for (b in 22..25) page[b] = 0
            assertEquals(crc, OggCrc.of(page))
            at += pageLength
        }
    }

    @Test
    fun vorbisKeepsTheSetupPacket() {
        val ident = bin { u8(1); ascii("vorbis"); le32(0); u8(2); le32(44_100); le32(0); le32(128_000); le32(0); u8(0xB8); u8(1) }
        val comment = bin { u8(3); ascii("vorbis") } + comments("TITLE=Old") + byteArrayOf(1)
        val setup = bin { u8(5); ascii("vorbis"); bytes(ByteArray(600) { (it * 11).toByte() }) }
        val original = oggPage(9, 0, 0, 2, ident) + oggPage(9, 1, 0, 0, comment, setup) + oggPage(9, 2, 44_100L * 2, 4, audioPages[0])
        val written = write(original, "a.ogg", TagChanges(artist = "Someone"))
        val i = info(written, "a.ogg")
        assertEquals("Old", i.title)
        assertEquals("Someone", i.artist)
        assertEquals(2000L, i.durationMs)
        assertTrue(written.indexOf(String(setup, Charsets.ISO_8859_1)) > 0)
    }

    // M4A

    private fun data(value: ByteArray, type: Int = 1) = box("data", bin { be32(type.toLong()); be32(0); bytes(value) })

    private fun moov(chunkOffset: Long) = box(
        "moov",
        box("mvhd", bin { be32(0); be32(0); be32(0); be32(1000); be32(3000) }),
        box(
            "trak",
            box(
                "mdia",
                box("mdhd", bin { be32(0); be32(0); be32(0); be32(44_100); be32(44_100L * 3) }),
                box("hdlr", bin { be32(0); be32(0); ascii("soun"); zeros(12) }),
                box(
                    "minf",
                    box(
                        "stbl",
                        box("stsd", bin { be32(0); be32(1); be32(36); ascii("mp4a"); zeros(6); be16(1); zeros(8); be16(2); be16(16); zeros(4); be32(44_100L shl 16) }),
                        box("stco", bin { be32(0); be32(1); be32(chunkOffset) }),
                    ),
                ),
            ),
        ),
        box(
            "udta",
            box(
                "meta",
                bin { be32(0) },
                box("hdlr", bin { be32(0); be32(0); ascii("mdirappl"); zeros(9) }),
                box("ilst", box("©nam", data("Old".toByteArray())), box("trkn", data(bin { be16(0); be16(3); be16(12); be16(0) }, 0))),
            ),
        ),
    )

    private val ftyp = box("ftyp", bin { ascii("M4A "); be32(0) })

    private fun m4a(moovFirst: Boolean, free: Int? = null): ByteArray {
        if (!moovFirst) return ftyp + box("mdat", audio) + moov(ftyp.size + 8L)
        val freeBytes = free?.let { bin { be32(it.toLong()); ascii("free"); zeros(it - 8) } } ?: ByteArray(0)
        val offset = ftyp.size + moov(0).size + freeBytes.size + 8L
        return ftyp + moov(offset) + freeBytes + box("mdat", audio)
    }

    /** The bytes the file's (only) chunk offset points at. */
    private fun chunk(b: ByteArray): ByteArray {
        val at = b.be32(b.indexOf("stco") + 12).toInt()
        return b.copyOfRange(at, at + audio.size)
    }

    private fun checkM4a(original: ByteArray, changes: TagChanges): ByteArray {
        val written = write(original, "a.m4a", changes)
        assertArrayEquals(audio, chunk(written))
        return written
    }

    @Test
    fun m4aWithTagsAtTheEnd() {
        val written = checkM4a(m4a(moovFirst = false), TagChanges(title = "New", track = 5, genre = "Pop"))
        val i = info(written, "a.m4a")
        assertEquals("New", i.title)
        assertEquals(5, i.track)
        assertEquals("Pop", i.genre)
        assertEquals(3000L, i.durationMs)
    }

    @Test
    fun m4aInFrontWithFreeSpaceDoesNotMoveTheAudio() {
        val original = m4a(moovFirst = true, free = 2000)
        val written = checkM4a(original, TagChanges(artist = "Someone", album = "Album"))
        assertEquals(original.size, written.size)
        assertEquals(original.indexOf("mdat"), written.indexOf("mdat"))
        assertEquals("Someone", info(written, "a.m4a").artist)
    }

    @Test
    fun m4aInFrontWithoutFreeSpaceMovesTheChunkOffsets() {
        val original = m4a(moovFirst = true)
        val written = checkM4a(original, TagChanges(title = "A title long enough to grow the moov box"))
        assertTrue(written.size > original.size)
        assertEquals("A title long enough to grow the moov box", info(written, "a.m4a").title)
    }

    @Test
    fun m4aWithoutAnyTagsGetsThem() {
        val bare = box(
            "moov",
            box("mvhd", bin { be32(0); be32(0); be32(0); be32(1000); be32(3000) }),
        )
        val original = ftyp + box("mdat", audio) + bare
        val written = write(original, "a.m4a", TagChanges(title = "Fresh", artist = "New"))
        val i = info(written, "a.m4a")
        assertEquals("Fresh", i.title)
        assertEquals("New", i.artist)
    }
}
