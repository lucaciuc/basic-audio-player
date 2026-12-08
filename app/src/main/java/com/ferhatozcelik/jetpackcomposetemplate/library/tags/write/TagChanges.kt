package com.ferhatozcelik.jetpackcomposetemplate.library.tags.write

/** Tag fields to write: null leaves a field as it is, "" (or 0) removes it from the file. */
data class TagChanges(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val track: Int? = null,
    val disc: Int? = null,
) {
    val isEmpty: Boolean get() = listOf(title, artist, album, albumArtist, genre, year, track, disc).all { it == null }

    /** Without spaces around the text, as tags are read back. */
    fun trimmed() = copy(
        title = title?.trim(), artist = artist?.trim(), album = album?.trim(),
        albumArtist = albumArtist?.trim(), genre = genre?.trim(),
    )

    /** The fields as text, by their Vorbis comment names, for formats that store text. */
    fun asText(): Map<String, String?> = mapOf(
        "TITLE" to title,
        "ARTIST" to artist,
        "ALBUM" to album,
        "ALBUMARTIST" to albumArtist,
        "GENRE" to genre,
        "DATE" to year?.let { if (it > 0) it.toString() else "" },
        "TRACKNUMBER" to track?.let { if (it > 0) it.toString() else "" },
        "DISCNUMBER" to disc?.let { if (it > 0) it.toString() else "" },
    ).filterValues { it != null }
}

/**
 * How to build the new file: pieces laid end to end from offset 0. A [Copy] takes bytes from
 * the original (kept as a backup while writing); one that lands where it came from is
 * skipped, so a tag that fits in the old one's space rewrites only the tag.
 */
sealed interface Piece {
    val length: Long

    class Data(val bytes: ByteArray) : Piece {
        override val length get() = bytes.size.toLong()
    }

    class Copy(val from: Long, override val length: Long) : Piece
}

/**
 * The pieces, and where the audio is before and after, to check it came through unchanged.
 * [audioCheck], if set, replaces that byte comparison: it gets the new file and the backup.
 */
class Plan(
    val pieces: List<Piece>,
    val oldAudioStart: Long,
    val newAudioStart: Long,
    val audioLength: Long,
    val audioCheck: ((written: FileIO, original: FileIO) -> Boolean)? = null,
)
