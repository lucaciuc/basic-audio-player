package com.ferhatozcelik.jetpackcomposetemplate.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Collator
import java.util.Locale

class SortingTest {

    private data class Song(
        override val title: String,
        override val artist: String? = null,
        override val album: String? = null,
        override val albumArtist: String? = null,
        override val genre: String? = null,
        override val year: Int = 0,
        override val trackNumber: Int = 0,
        override val discNumber: Int = 0,
        override val durationMs: Long = 0,
        override val codec: String? = null,
        override val sampleRate: Int = 0,
        override val bitsPerSample: Int = 0,
        override val bitrate: Int = 0,
        override val sizeBytes: Long = 0,
        override val addedSec: Long = 0,
        override val fileName: String = "",
        override val folder: String = "",
        override val labels: List<String> = emptyList(),
    ) : SongFields

    private val collator = Collator.getInstance(Locale.ENGLISH)

    private fun sort(songs: List<Song>, key: SortKey, reversed: Boolean = false) =
        songs.sortedWith(Sorting.comparator(SortOrder(key, reversed), collator)).map { it.title }

    @Test
    fun titleIgnoresCaseAndAccents() {
        assertEquals(listOf("apple", "Éclair", "zebra"), sort(listOf(Song("zebra"), Song("Éclair"), Song("apple")), SortKey.TITLE))
    }

    @Test
    fun albumThenDiscThenTrack() {
        val songs = listOf(
            Song("c", album = "B", discNumber = 1, trackNumber = 2),
            Song("a", album = "B", discNumber = 1, trackNumber = 1),
            Song("d", album = "B", discNumber = 2, trackNumber = 1),
            Song("x", album = "A", trackNumber = 9),
            Song("none"),
        )
        assertEquals(listOf("x", "a", "c", "d", "none"), sort(songs, SortKey.ALBUM))
    }

    @Test
    fun unknownValuesStayLastWhenReversed() {
        val songs = listOf(Song("old", year = 1990), Song("unknown"), Song("new", year = 2020))
        assertEquals(listOf("new", "old", "unknown"), sort(songs, SortKey.YEAR))
        assertEquals(listOf("old", "new", "unknown"), sort(songs, SortKey.YEAR, reversed = true))
    }

    @Test
    fun artistPrefersAlbumArtist() {
        val songs = listOf(Song("b", artist = "Zed", albumArtist = "Alpha"), Song("a", artist = "Beta"))
        assertEquals(listOf("b", "a"), sort(songs, SortKey.ARTIST))
    }

    @Test
    fun qualityBestFirst() {
        val songs = listOf(
            Song("mp3", codec = "MP3", sampleRate = 44_100, bitrate = 320_000),
            Song("hires", codec = "FLAC", sampleRate = 96_000, bitsPerSample = 24),
            Song("cd", codec = "FLAC", sampleRate = 44_100, bitsPerSample = 16),
            Song("unknown"),
        )
        assertEquals(listOf("hires", "cd", "mp3", "unknown"), sort(songs, SortKey.QUALITY))
    }

    @Test
    fun fileNamesCompareNumbersByValue() {
        val songs = listOf(Song("t10", fileName = "Track 10.mp3"), Song("t2", fileName = "Track 2.mp3"), Song("t1", fileName = "Track 01.mp3"))
        assertEquals(listOf("t1", "t2", "t10"), sort(songs, SortKey.FILE_NAME))
    }

    @Test
    fun naturalCompare() {
        assertTrue(Sorting.naturalCompare("a2", "a10", collator) < 0)
        assertTrue(Sorting.naturalCompare("a10", "a10b", collator) < 0)
        assertEquals(0, Sorting.naturalCompare("x007", "x7", collator))
        assertTrue(Sorting.naturalCompare("1abc", "abc", collator) < 0)
    }

    @Test
    fun newestAddedFirst() {
        val songs = listOf(Song("old", addedSec = 100), Song("new", addedSec = 200))
        assertEquals(listOf("new", "old"), sort(songs, SortKey.DATE_ADDED))
    }
}
