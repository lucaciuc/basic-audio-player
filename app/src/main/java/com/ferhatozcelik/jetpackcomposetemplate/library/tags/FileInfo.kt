package com.ferhatozcelik.jetpackcomposetemplate.library.tags

/**
 * What a file says about itself. Text fields are null and numbers 0 when the file doesn't
 * say. [bitsPerSample] is 0 for lossy formats; [codec] is a short label such as "FLAC".
 */
data class FileInfo(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: Int = 0,
    val track: Int = 0,
    val disc: Int = 0,
    val durationMs: Long = 0,
    val sampleRate: Int = 0,
    val bitsPerSample: Int = 0,
    val channels: Int = 0,
    val bitrate: Int = 0,
    val codec: String? = null,
)

/**
 * Tag values gathered under Vorbis comment names (TITLE, ARTIST, ALBUM, ALBUMARTIST,
 * GENRE, DATE, TRACKNUMBER, DISCNUMBER), whatever the file format called them.
 */
internal class TagValues {
    val map = LinkedHashMap<String, String>()

    fun isEmpty() = map.isEmpty()

    /** Repeated keys (several artists) are joined, as most players show them. */
    fun add(key: String, value: String) {
        val v = value.replace("\u0000", "").trim()
        if (v.isEmpty()) return
        val k = key.uppercase()
        val old = map[k]
        map[k] = if (old == null || old == v) v else "$old, $v"
    }

    fun addIfMissing(key: String, value: String) {
        if (key.uppercase() !in map) add(key, value)
    }

    fun toInfo(base: FileInfo): FileInfo = base.copy(
        title = map["TITLE"] ?: base.title,
        artist = map["ARTIST"] ?: base.artist,
        album = map["ALBUM"] ?: base.album,
        albumArtist = map["ALBUMARTIST"] ?: map["ALBUM ARTIST"] ?: base.albumArtist,
        genre = map["GENRE"]?.let(Genres::name) ?: base.genre,
        year = TagNumbers.year(map["DATE"] ?: map["YEAR"] ?: map["ORIGINALDATE"]).takeIf { it > 0 } ?: base.year,
        track = TagNumbers.first(map["TRACKNUMBER"]).takeIf { it > 0 } ?: base.track,
        disc = TagNumbers.first(map["DISCNUMBER"]).takeIf { it > 0 } ?: base.disc,
    )
}

internal object TagNumbers {
    private val YEAR = Regex("""(?<!\d)(\d{4})(?!\d)|^(\d{4})""")
    private val LEADING = Regex("""^\s*(\d+)""")

    /** The year in "2019", "2019-05-03", "20190503T000000" or "2019, 2019-05-03"; 0 if none. */
    fun year(text: String?): Int {
        val match = YEAR.find(text ?: return 0) ?: return 0
        val year = (match.groups[1] ?: match.groups[2])!!.value.toInt()
        return if (year in 1000..2999) year else 0
    }

    /** The number in "3", "3/12" or "03"; 0 if none. */
    fun first(text: String?): Int {
        if (text == null) return 0
        return LEADING.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}

/** ID3 genres, which may be stored as numbers: "17", "(17)" or "(17)Rock" all mean Rock. */
internal object Genres {
    private val NUMBERED = Regex("""^\((\d+)\)(.*)$""")

    fun name(raw: String): String? {
        val text = raw.trim()
        NUMBERED.find(text)?.let { m ->
            val rest = m.groupValues[2].trim()
            return rest.ifEmpty { byNumber(m.groupValues[1].toInt()) ?: text }
        }
        text.toIntOrNull()?.let { return byNumber(it) ?: text }
        return text.ifEmpty { null }
    }

    private fun byNumber(n: Int): String? = NAMES.getOrNull(n)

    /** The ID3v1 number of a genre name, or null if it has none. */
    fun number(name: String): Int? = NAMES.indexOfFirst { it.equals(name.trim(), ignoreCase = true) }.takeIf { it >= 0 }

    private val NAMES = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal",
        "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial",
        "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk",
        "Fusion", "Trance", "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
        "Alternative Rock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic",
        "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta",
        "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret", "New Wave", "Psychedelic", "Rave", "Showtunes",
        "Trailer", "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
        "Folk", "Folk-Rock", "National Folk", "Swing", "Fast Fusion", "Bebop", "Latin", "Revival", "Celtic", "Bluegrass",
        "Avantgarde", "Gothic Rock", "Progressive Rock", "Psychedelic Rock", "Symphonic Rock", "Slow Rock", "Big Band", "Chorus", "Easy Listening", "Acoustic",
        "Humour", "Speech", "Chanson", "Opera", "Chamber Music", "Sonata", "Symphony", "Booty Bass", "Primus", "Porn Groove",
        "Satire", "Slow Jam", "Club", "Tango", "Samba", "Folklore", "Ballad", "Power Ballad", "Rhythmic Soul", "Freestyle",
        "Duet", "Punk Rock", "Drum Solo", "A Cappella", "Euro-House", "Dance Hall",
    )
}

/** Average bitrate in bits per second from a size in bytes and a length in milliseconds. */
internal fun averageBitrate(bytes: Long, durationMs: Long): Int =
    if (bytes > 0 && durationMs > 0) (bytes * 8 * 1000 / durationMs).toInt() else 0
