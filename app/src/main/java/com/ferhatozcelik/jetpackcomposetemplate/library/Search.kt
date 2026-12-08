package com.ferhatozcelik.jetpackcomposetemplate.library

import java.text.Normalizer
import java.util.Locale

/**
 * Library search. Every word must be found (ignoring case and accents) in the title, artist,
 * album artist, album, genre, year, file name, format or labels. A word can be tied to one
 * field: "artist:karol", "album:\"night drive\"", "year:2019", "genre:rock", "label:workout"
 * or "#workout", "file:", "folder:", "format:flac".
 */
object Search {

    enum class Field(vararg val names: String) {
        TITLE("title"), ARTIST("artist"), ALBUM("album"), GENRE("genre"), YEAR("year"),
        LABEL("label", "tag"), FILE("file"), FOLDER("folder"), FORMAT("format"),
    }

    data class Term(val field: Field?, val text: String)

    private val MARKS = Regex("\\p{Mn}+")

    /** Lower case without accents, so "Beyoncé" is found by "beyonce". */
    fun normalize(s: String): String = MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

    fun parse(query: String): List<Term> {
        val terms = ArrayList<Term>()
        var i = 0
        while (i < query.length) {
            if (query[i].isWhitespace()) {
                i++
                continue
            }
            var field: Field? = null
            if (query[i] == '#') {
                field = Field.LABEL
                i++
            } else {
                var end = i
                while (end < query.length && query[end].isLetter()) end++
                if (end < query.length && query[end] == ':' && end > i) {
                    val name = query.substring(i, end).lowercase(Locale.ROOT)
                    Field.entries.firstOrNull { name in it.names }?.let {
                        field = it
                        i = end + 1
                    }
                }
            }
            val text: String
            if (i < query.length && query[i] == '"') {
                val close = query.indexOf('"', i + 1).let { if (it < 0) query.length else it }
                text = query.substring(i + 1, close)
                i = close + 1
            } else {
                var end = i
                while (end < query.length && !query[end].isWhitespace()) end++
                text = query.substring(i, end)
                i = end
            }
            val normalized = normalize(text.trim())
            if (normalized.isNotEmpty()) terms += Term(field, normalized)
        }
        return terms
    }

    fun <T : SongFields> filter(songs: List<T>, query: String): List<T> {
        val terms = parse(query)
        return if (terms.isEmpty()) songs else songs.filter { song -> terms.all { matches(song, it) } }
    }

    fun matches(s: SongFields, term: Term): Boolean {
        val year = s.year.takeIf { it > 0 }?.toString()
        val values: List<String?> = when (term.field) {
            null -> listOf(s.title, s.artist, s.albumArtist, s.album, s.genre, year, s.fileName, s.codec) + s.labels
            Field.TITLE -> listOf(s.title)
            Field.ARTIST -> listOf(s.artist, s.albumArtist)
            Field.ALBUM -> listOf(s.album)
            Field.GENRE -> listOf(s.genre)
            Field.YEAR -> listOf(year)
            Field.LABEL -> s.labels
            Field.FILE -> listOf(s.fileName)
            Field.FOLDER -> listOf(s.folder)
            Field.FORMAT -> listOf(s.codec)
        }
        return values.any { it != null && normalize(it).contains(term.text) }
    }
}
