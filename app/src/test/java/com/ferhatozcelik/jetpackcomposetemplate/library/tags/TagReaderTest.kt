package com.ferhatozcelik.jetpackcomposetemplate.library.tags

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagReaderTest {

    /** Two MPEG-1 Layer III frames, 128 kbps, 44.1 kHz, joint stereo; the first carries a Xing header. */
    private fun mp3Frames(xingFrames: Long?): ByteArray {
        val frameLength = 144 * 128_000 / 44_100 // 417
        val first = bin {
            u8(0xFF); u8(0xFB); u8(0x90); u8(0x64)
            zeros(32) // Side information
            if (xingFrames != null) { ascii("Xing"); be32(1); be32(xingFrames) }
        }
        return first + ByteArray(frameLength - first.size) + bin { u8(0xFF); u8(0xFB); u8(0x90); u8(0x64) } + ByteArray(frameLength - 4)
    }

    @Test
    fun mp3WithId3v23AndXing() {
        val tag = id3Tag(
            3,
            id3Frame("TIT2", 0, "Blue Hour".toByteArray(Charsets.ISO_8859_1)),
            id3Frame("TPE1", 1, "Mira Sånd".toByteArray(Charsets.UTF_16)), // With a byte-order mark
            id3Frame("TALB", 0, "Night".toByteArray()),
            id3Frame("TRCK", 0, "3/12".toByteArray()),
            id3Frame("TYER", 0, "2019".toByteArray()),
            id3Frame("TCON", 0, "(17)".toByteArray()),
        )
        val info = read(tag + mp3Frames(xingFrames = 1000), "song.mp3")!!
        assertEquals("Blue Hour", info.title)
        assertEquals("Mira Sånd", info.artist)
        assertEquals("Night", info.album)
        assertEquals(3, info.track)
        assertEquals(2019, info.year)
        assertEquals("Rock", info.genre)
        assertEquals("MP3", info.codec)
        assertEquals(44_100, info.sampleRate)
        assertEquals(2, info.channels)
        assertEquals(0, info.bitsPerSample)
        assertEquals(1000L * 1152 * 1000 / 44_100, info.durationMs)
    }

    @Test
    fun mp3ConstantBitrateLengthFromSize() {
        val audio = mp3Frames(xingFrames = null)
        val info = read(audio, "cbr.mp3")!!
        assertEquals(audio.size.toLong() * 8 / 128, info.durationMs)
        assertEquals(128_000, info.bitrate)
    }

    @Test
    fun id3v24Utf8WithSeveralValuesAndV1Fallback() {
        val tag = id3Tag(4, id3Frame("TPE1", 3, "A\u0000B".toByteArray(), version = 4))
        val v1 = bin {
            ascii("TAG")
            ascii("Old Title".padEnd(30, '\u0000')); ascii("Old Artist".padEnd(30, '\u0000')); ascii("Old Album".padEnd(30, '\u0000'))
            ascii("1999"); zeros(28); u8(0); u8(7); u8(13)
        }
        val info = read(tag + mp3Frames(null) + v1, "a.mp3")!!
        assertEquals("A, B", info.artist) // Version 2 wins
        assertEquals("Old Title", info.title) // Version 1 fills the gaps
        assertEquals("Old Album", info.album)
        assertEquals(1999, info.year)
        assertEquals(7, info.track)
        assertEquals("Pop", info.genre)
    }

    @Test
    fun flac() {
        val comment = comments("TITLE=Driftwood", "ARTIST=Ola Venn", "ARTIST=Guest", "DATE=2021-04-02", "TRACKNUMBER=4", "GENRE=Ambient")
        val file = bin {
            ascii("fLaC")
            u8(0); u8(0); u8(0); u8(34); bytes(streamInfo(96_000, 2, 24, 960_000))
            u8(0x84); u8(comment.size shr 16); u8(comment.size shr 8); u8(comment.size); bytes(comment)
            zeros(1000)
        }
        val info = read(file, "a.flac")!!
        assertEquals("Driftwood", info.title)
        assertEquals("Ola Venn, Guest", info.artist)
        assertEquals(2021, info.year)
        assertEquals(4, info.track)
        assertEquals("FLAC", info.codec)
        assertEquals(96_000, info.sampleRate)
        assertEquals(24, info.bitsPerSample)
        assertEquals(2, info.channels)
        assertEquals(10_000L, info.durationMs)
    }

    @Test
    fun flacBehindAnId3Tag() {
        val tag = id3Tag(3, id3Frame("TIT2", 0, "From ID3".toByteArray()))
        val file = tag + bin { ascii("fLaC"); u8(0x80); u8(0); u8(0); u8(34); bytes(streamInfo(44_100, 2, 16, 441_000)) }
        val info = read(file, "a.flac")!!
        assertEquals("From ID3", info.title)
        assertEquals(16, info.bitsPerSample)
        assertEquals(10_000L, info.durationMs)
    }

    @Test
    fun oggOpus() {
        val head = bin { ascii("OpusHead"); u8(1); u8(2); le16(312); le32(44_100); le16(0); u8(0) }
        val tags = bin { ascii("OpusTags") } + comments("title=Song", "artist=Band")
        val file = oggPage(7, 0, 0, 2, head) + oggPage(7, 1, 0, 0, tags) +
            oggPage(7, 2, 312 + 48_000L * 5, 4, ByteArray(100))
        val info = read(file, "a.opus")!!
        assertEquals("Opus", info.codec)
        assertEquals("Song", info.title)
        assertEquals("Band", info.artist)
        assertEquals(48_000, info.sampleRate)
        assertEquals(2, info.channels)
        assertEquals(5000L, info.durationMs)
    }

    @Test
    fun oggVorbisWithACommentPacketOverSeveralSegments() {
        val ident = bin { u8(1); ascii("vorbis"); le32(0); u8(2); le32(44_100); le32(0); le32(128_000); le32(0); u8(0xB8); u8(1) }
        val long = "x".repeat(600)
        val comment = bin { u8(3); ascii("vorbis") } + comments("TITLE=Long one", "COMMENT=$long") + byteArrayOf(1)
        val file = oggPage(1, 0, 0, 2, ident) + oggPage(1, 1, 0, 0, comment) + oggPage(1, 2, 44_100L * 3, 4, ByteArray(10))
        val info = read(file, "a.ogg")!!
        assertEquals("Vorbis", info.codec)
        assertEquals("Long one", info.title)
        assertEquals(44_100, info.sampleRate)
        assertEquals(3000L, info.durationMs)
    }

    @Test
    fun oggSpeex() {
        val header = bin {
            ascii("Speex   "); ascii("1.2".padEnd(20, '\u0000')); le32(1); le32(80); le32(16_000); le32(1); le32(4)
            le32(1); le32(-1); le32(320); le32(0); le32(1); le32(0); le32(0); le32(0)
        }
        val file = oggPage(3, 0, 0, 2, header) + oggPage(3, 1, 0, 0, comments("TITLE=Voice")) +
            oggPage(3, 2, 16_000L * 2, 4, ByteArray(10))
        val info = read(file, "a.spx")!!
        assertEquals("Speex", info.codec)
        assertEquals("Voice", info.title)
        assertEquals(16_000, info.sampleRate)
        assertEquals(1, info.channels)
        assertEquals(2000L, info.durationMs)
    }

    @Test
    fun wavWithInfoTags() {
        val info = bin {
            ascii("INFO")
            ascii("INAM"); le32(6); ascii("Title"); u8(0)
            ascii("IART"); le32(5); ascii("Band"); u8(0); u8(0) // Padded to even
        }
        val frames = 4800
        val file = bin {
            ascii("RIFF"); le32(0); ascii("WAVE")
            ascii("fmt "); le32(16); le16(1); le16(2); le32(48_000); le32(48_000L * 6); le16(6); le16(24)
            ascii("data"); le32(frames * 6L); zeros(frames * 6)
            ascii("LIST"); le32(info.size.toLong()); bytes(info)
        }
        val result = read(file, "a.wav")!!
        assertEquals("WAV", result.codec)
        assertEquals("Title", result.title)
        assertEquals("Band", result.artist)
        assertEquals(48_000, result.sampleRate)
        assertEquals(24, result.bitsPerSample)
        assertEquals(2, result.channels)
        assertEquals(100L, result.durationMs)
    }

    @Test
    fun m4a() {
        fun data(value: ByteArray, type: Int = 1) = box("data", bin { be32(type.toLong()); be32(0); bytes(value) })
        val sampleEntry = bin {
            be32(36); ascii("mp4a"); zeros(6); be16(1); be16(0); be16(0); be32(0)
            be16(2); be16(16); be16(0); be16(0); be32(44_100L shl 16)
        }
        val moov = box(
            "moov",
            box("mvhd", bin { be32(0); be32(0); be32(0); be32(1000); be32(5000) }),
            box(
                "trak",
                box(
                    "mdia",
                    box("mdhd", bin { be32(0); be32(0); be32(0); be32(44_100); be32(44_100L * 5) }),
                    box("hdlr", bin { be32(0); be32(0); ascii("soun"); zeros(12) }),
                    box("minf", box("stbl", box("stsd", bin { be32(0); be32(1) }, sampleEntry))),
                ),
            ),
            box(
                "udta",
                box(
                    "meta",
                    bin { be32(0) },
                    box("hdlr", bin { be32(0); be32(0); ascii("mdir"); zeros(12) }),
                    box(
                        "ilst",
                        box("©nam", data("Title".toByteArray())),
                        box("©ART", data("Artist".toByteArray())),
                        box("trkn", data(bin { be16(0); be16(3); be16(12); be16(0) }, type = 0)),
                        box("gnre", data(bin { be16(18) }, type = 0)),
                    ),
                ),
            ),
        )
        val file = box("ftyp", bin { ascii("M4A "); be32(0) }) + box("mdat", ByteArray(500)) + moov
        val info = read(file, "a.m4a")!!
        assertEquals("AAC", info.codec)
        assertEquals("Title", info.title)
        assertEquals("Artist", info.artist)
        assertEquals(3, info.track)
        assertEquals("Rock", info.genre)
        assertEquals(44_100, info.sampleRate)
        assertEquals(2, info.channels)
        assertEquals(0, info.bitsPerSample)
        assertEquals(5000L, info.durationMs)
    }

    @Test
    fun moduleTitles() {
        val xm = bin { ascii("Extended Module: "); ascii("Space Debris".padEnd(20, ' ')); u8(0x1A); zeros(30) }
        assertEquals(FileInfo(title = "Space Debris", codec = "XM"), read(xm, "a.xm"))
        val impulse = bin { ascii("IMPM"); ascii("Trip".padEnd(26, '\u0000')); zeros(40) }
        assertEquals("Trip", read(impulse, "a.it")!!.title)
        assertEquals("MPTM", read(impulse, "a.mptm")!!.codec)
        val s3m = bin { ascii("Second Reality".padEnd(28, '\u0000')); zeros(16); ascii("SCRM"); zeros(16) }
        assertEquals(FileInfo(title = "Second Reality", codec = "S3M"), read(s3m, "a.s3m"))
        val mod = bin { ascii("enigma".padEnd(20, '\u0000')); zeros(60) }
        assertEquals(FileInfo(title = "enigma", codec = "MOD"), read(mod, "a.mod"))
        assertNull(read(bin { zeros(64) }, "a.mod")!!.title) // No title: the file name is used
    }

    @Test
    fun unknownOrDamagedFilesGiveNothing() {
        assertNull(read(bin { ascii("hello, not audio at all") ; zeros(100) }, "a.mp3"))
        assertNull(read(ByteArray(0), "a.flac"))
    }

    @Test
    fun numbersAndGenres() {
        assertEquals(2019, TagNumbers.year("2019-05-03"))
        assertEquals(2019, TagNumbers.year("20190503T000000"))
        assertEquals(0, TagNumbers.year("n/a"))
        assertEquals(3, TagNumbers.first("03/12"))
        assertEquals("Rock", Genres.name("(17)"))
        assertEquals("Rock", Genres.name("17"))
        assertEquals("Hard Rock", Genres.name("(79)Hard Rock"))
        assertEquals("Synthwave", Genres.name("Synthwave"))
    }
}
