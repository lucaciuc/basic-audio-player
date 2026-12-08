package com.ferhatozcelik.jetpackcomposetemplate.library

import java.text.Collator

/** The song fields the library sorts by. [Track] has them; tests use a plain stand-in. */
interface SongFields {
    val title: String
    val artist: String?
    val album: String?
    val albumArtist: String?
    val genre: String?
    val year: Int
    val trackNumber: Int
    val discNumber: Int
    val durationMs: Long
    val codec: String?
    val sampleRate: Int
    val bitsPerSample: Int
    val bitrate: Int
    val sizeBytes: Long
    val addedSec: Long
    val fileName: String
    val folder: String

    /** The listener's own labels for the song (see [SongEdit]). */
    val labels: List<String>
}

enum class SortKey { TITLE, ARTIST, ALBUM, YEAR, GENRE, DURATION, DATE_ADDED, FILE_NAME, FOLDER, FORMAT, QUALITY, BITRATE, SIZE }

/** A sort key and its direction. Newest, longest, best and biggest come first unless [reversed]. */
data class SortOrder(val key: SortKey = SortKey.TITLE, val reversed: Boolean = false)

/**
 * How the library is ordered. Text compares the way the phone's language sorts (accents,
 * case); file and folder names compare numbers by value ("Track 2" before "Track 10").
 * Songs missing the value sorted by go last, in either direction, ordered by title.
 */
object Sorting {

    fun comparator(order: SortOrder, collator: Collator): Comparator<SongFields> {
        val text = { pick: (SongFields) -> String? ->
            Comparator<SongFields> { a, b -> collator.compare(pick(a).orEmpty(), pick(b).orEmpty()) }
        }
        val natural = { pick: (SongFields) -> String ->
            Comparator<SongFields> { a, b -> naturalCompare(pick(a), pick(b), collator) }
        }
        val artistOf = { s: SongFields -> s.albumArtist ?: s.artist }
        val byTitle = text { it.title }.then(text { it.artist })
        val byAlbumTracks = text { it.album }
            .thenBy { it.discNumber }
            .thenBy { it.trackNumber }
            .then(byTitle)
        val byQuality = compareByDescending<SongFields> { it.bitsPerSample }
            .thenByDescending { it.sampleRate }
            .thenByDescending { it.bitrate }

        // What the key looks at, whether a song has it, and the tie-breakers after it.
        val (has, primary, rest) = when (order.key) {
            SortKey.TITLE -> Triple({ _: SongFields -> true }, byTitle, byAlbumTracks)
            SortKey.ARTIST -> Triple({ s: SongFields -> artistOf(s) != null }, text(artistOf), byAlbumTracks)
            SortKey.ALBUM -> Triple({ s: SongFields -> s.album != null }, byAlbumTracks, text(artistOf))
            SortKey.YEAR -> Triple({ s: SongFields -> s.year > 0 }, compareByDescending<SongFields> { it.year }, byAlbumTracks)
            SortKey.GENRE -> Triple({ s: SongFields -> s.genre != null }, text { it.genre }, text(artistOf).then(byAlbumTracks))
            SortKey.DURATION -> Triple({ s: SongFields -> s.durationMs > 0 }, compareByDescending<SongFields> { it.durationMs }, byTitle)
            SortKey.DATE_ADDED -> Triple({ s: SongFields -> s.addedSec > 0 }, compareByDescending<SongFields> { it.addedSec }, byTitle)
            SortKey.FILE_NAME -> Triple({ s: SongFields -> s.fileName.isNotEmpty() }, natural { it.fileName }, byTitle)
            SortKey.FOLDER -> Triple({ s: SongFields -> s.folder.isNotEmpty() }, natural { it.folder }, natural { it.fileName })
            SortKey.FORMAT -> Triple({ s: SongFields -> s.codec != null }, text { it.codec }.then(byQuality), byTitle)
            SortKey.QUALITY -> Triple({ s: SongFields -> s.bitsPerSample > 0 || s.sampleRate > 0 }, byQuality, byTitle)
            SortKey.BITRATE -> Triple({ s: SongFields -> s.bitrate > 0 }, compareByDescending<SongFields> { it.bitrate }, byTitle)
            SortKey.SIZE -> Triple({ s: SongFields -> s.sizeBytes > 0 }, compareByDescending<SongFields> { it.sizeBytes }, byTitle)
        }
        val main = if (order.reversed) primary.reversed() else primary
        return Comparator { a, b ->
            val hasA = has(a)
            val hasB = has(b)
            when {
                hasA != hasB -> if (hasA) -1 else 1
                !hasA -> byTitle.compare(a, b)
                else -> main.compare(a, b).takeIf { it != 0 } ?: rest.compare(a, b)
            }
        }
    }

    /** Text by [collator], but runs of digits by their value. */
    fun naturalCompare(a: String, b: String, collator: Collator): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val digits = a[i].isDigit() && b[j].isDigit()
            var ei = i
            var ej = j
            while (ei < a.length && a[ei].isDigit() == digits) ei++
            while (ej < b.length && b[ej].isDigit() == digits) ej++
            val c = if (digits) {
                val na = a.substring(i, ei).trimStart('0')
                val nb = b.substring(j, ej).trimStart('0')
                if (na.length != nb.length) na.length - nb.length else na.compareTo(nb)
            } else {
                collator.compare(a.substring(i, ei), b.substring(j, ej))
            }
            if (c != 0) return c
            if (ei == i && ej == j) break // Nothing consumed: avoid looping forever
            i = ei
            j = ej
        }
        return (a.length - i) - (b.length - j)
    }
}
