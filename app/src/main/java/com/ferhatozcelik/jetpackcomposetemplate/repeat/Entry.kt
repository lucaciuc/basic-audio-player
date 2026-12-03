package com.ferhatozcelik.jetpackcomposetemplate.repeat

/**
 * A stretch of a song, in milliseconds from the start of the file. [endMs] null means to
 * the end of the song.
 */
data class Part(val startMs: Long, val endMs: Long?) {
    init {
        require(startMs >= 0) { "start before the song" }
        require(endMs == null || endMs > startMs) { "end not after start" }
    }

    val isWholeSong: Boolean get() = startMs == 0L && endMs == null
}

/**
 * One step of what plays: a song, or a [part] of it, played [times] times in a row.
 * Everything the app can repeat is a list of these: a song, part of it, several parts in
 * any order, the library, a range of it, chosen songs in a chosen order, parts of many songs.
 */
data class Entry(
    val uri: String,
    val title: String,
    val artist: String?,
    val part: Part? = null,
    val times: Int = 1,
) {
    init {
        require(times in 1..MAX_TIMES) { "times out of range" }
        require(part == null || !part.isWholeSong) { "a whole-song part is stored as null" }
    }

    companion object {
        const val MAX_TIMES = 99

        /** Builds an entry, storing a part that covers the whole song as no part. */
        fun of(uri: String, title: String, artist: String?, part: Part? = null, times: Int = 1) =
            Entry(uri, title, artist, part?.takeUnless { it.isWholeSong }, times)
    }
}

/** A saved, named list of entries. */
data class Playlist(val id: String, val name: String, val entries: List<Entry>)

/**
 * How a list of entries becomes the player's queue: an entry played 3 times is 3 queue
 * items in a row, so the repeats are gapless.
 */
object QueuePlan {

    /** For each queue item, the index of the entry it plays. */
    fun expand(entries: List<Entry>): List<Int> = entries.flatMapIndexed { i, e -> List(e.times) { i } }

    /** The first queue item of entry [entryIndex]. */
    fun firstItemOf(entries: List<Entry>, entryIndex: Int): Int = entries.take(entryIndex).sumOf { it.times }
}
