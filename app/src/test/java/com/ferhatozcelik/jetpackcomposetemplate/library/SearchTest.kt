package com.ferhatozcelik.jetpackcomposetemplate.library

import com.ferhatozcelik.jetpackcomposetemplate.library.Search.Field
import com.ferhatozcelik.jetpackcomposetemplate.library.Search.Term
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTest {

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

    private val songs = listOf(
        Song("MATADORA", artist = "Karol G", album = "Tropicoqueta", genre = "Reggaeton", year = 2025, codec = "FLAC", labels = listOf("workout")),
        Song("Nosebleed", artist = "Charli XCX", year = 2024, codec = "MP3", labels = listOf("calm", "night drive")),
        Song("Oxygène, Pt. 1", artist = "Jean-Michel Jarre", album = "Oxygène", year = 1976, codec = "FLAC", fileName = "01 Oxygene.flac"),
        Song("Space Debris", codec = "MOD", folder = "Music/Mods", fileName = "debris.mod"),
    )

    private fun find(query: String) = Search.filter(songs, query).map { it.title }

    @Test
    fun parses() {
        assertEquals(
            listOf(Term(null, "karol"), Term(Field.ARTIST, "jean michel"), Term(Field.LABEL, "workout"), Term(Field.YEAR, "2025")),
            Search.parse("Karol  artist:\"Jean Michel\" #Workout year:2025"),
        )
        assertEquals(listOf(Term(null, "nofield:x")), Search.parse("nofield:x")) // Unknown field: plain text
        assertEquals(emptyList<Term>(), Search.parse("   "))
    }

    @Test
    fun findsAcrossFieldsIgnoringCaseAndAccents() {
        assertEquals(listOf("MATADORA"), find("karol"))
        assertEquals(listOf("Oxygène, Pt. 1"), find("oxygene"))
        assertEquals(listOf("MATADORA"), find("reggaeton 2025"))
        assertEquals(listOf("MATADORA", "Oxygène, Pt. 1"), find("flac"))
        assertEquals(emptyList<String>(), find("karol nosebleed")) // Every word must match
    }

    @Test
    fun fieldWords() {
        assertEquals(listOf("MATADORA"), find("#workout"))
        assertEquals(listOf("Nosebleed"), find("label:\"night drive\""))
        assertEquals(listOf("Oxygène, Pt. 1"), find("year:1976"))
        assertEquals(listOf("Space Debris"), find("folder:mods"))
        assertEquals(emptyList<String>(), find("title:karol"))
        assertEquals(listOf("Space Debris"), find("format:mod"))
    }

    @Test
    fun emptyQueryKeepsEverything() {
        assertEquals(songs.size, find("").size)
    }

    @Test
    fun labelsAreTidied() {
        assertEquals(listOf("workout", "Calm", "night drive"), SongEdits.parseLabels(" workout, #Calm,, night   drive, WORKOUT "))
    }
}
