package com.ferhatozcelik.jetpackcomposetemplate.library

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Changes the listener made to a song inside the app: tag fields (null: not changed; "" or
 * 0: cleared) and the song's own labels ("workout", "calm"). They show on top of what the
 * file and Android's index say, and never touch the file unless written to it on purpose.
 */
data class SongEdit(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val track: Int? = null,
    val disc: Int? = null,
    val labels: List<String> = emptyList(),
) {
    val hasFieldEdits: Boolean
        get() = listOf(title, artist, album, albumArtist, genre, year, track, disc).any { it != null }

    val isEmpty: Boolean get() = !hasFieldEdits && labels.isEmpty()

    /** Only the labels, with every field back to what the file says. */
    fun labelsOnly() = SongEdit(labels = labels)
}

/**
 * The saved [SongEdit]s, by song URI, in one small JSON file in the app's private storage.
 * Read once, then served from memory; every change rewrites the file. Reads from any thread.
 */
object SongEdits {

    private const val FILE = "edits.json"

    @Volatile
    private var loaded: Map<String, SongEdit>? = null

    fun all(context: Context): Map<String, SongEdit> {
        loaded?.let { return it }
        synchronized(this) {
            return loaded ?: read(context).also { loaded = it }
        }
    }

    fun get(context: Context, id: String): SongEdit? = all(context)[id]

    /** Sets the edits of the songs in [changes]; an empty edit removes a song's entry. Blocking (small file). */
    @Synchronized
    fun put(context: Context, changes: Map<String, SongEdit>) {
        val updated = HashMap(all(context))
        for ((id, edit) in changes) if (edit.isEmpty) updated.remove(id) else updated[id] = edit
        loaded = updated
        write(context, updated)
    }

    /** Every label in use, with how many songs have it, in alphabetical order. */
    fun labels(context: Context): List<Pair<String, Int>> =
        all(context).values.flatMap { it.labels }
            .groupingBy { it }.eachCount()
            .toList()
            .sortedBy { it.first.lowercase() }

    /** [tracks] with their edits applied. */
    fun apply(tracks: List<Track>, edits: Map<String, SongEdit>): List<Track> =
        if (edits.isEmpty()) tracks else tracks.map { t -> edits[t.id]?.let(t::withEdit) ?: t }

    /** "workout, #Calm,  car" → [workout, Calm, car]: trimmed, without "#", no repeats (ignoring case). */
    fun parseLabels(text: String): List<String> =
        text.split(',')
            .map { it.trim().trimStart('#').trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }

    private fun read(context: Context): Map<String, SongEdit> = runCatching {
        val json = JSONObject(String(AtomicFile(File(context.filesDir, FILE)).readFully(), Charsets.UTF_8))
        val songs = json.getJSONObject("songs")
        val result = HashMap<String, SongEdit>()
        for (id in songs.keys()) {
            val o = songs.getJSONObject(id)
            fun text(key: String) = if (o.has(key)) o.getString(key) else null
            fun number(key: String) = if (o.has(key)) o.getInt(key) else null
            val labels = o.optJSONArray("labels")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
            result[id] = SongEdit(
                text("title"), text("artist"), text("album"), text("albumArtist"), text("genre"),
                number("year"), number("track"), number("disc"), labels,
            )
        }
        result
    }.getOrDefault(emptyMap())

    private fun write(context: Context, edits: Map<String, SongEdit>) {
        val songs = JSONObject()
        for ((id, e) in edits) {
            songs.put(
                id,
                JSONObject().apply {
                    e.title?.let { put("title", it) }
                    e.artist?.let { put("artist", it) }
                    e.album?.let { put("album", it) }
                    e.albumArtist?.let { put("albumArtist", it) }
                    e.genre?.let { put("genre", it) }
                    e.year?.let { put("year", it) }
                    e.track?.let { put("track", it) }
                    e.disc?.let { put("disc", it) }
                    if (e.labels.isNotEmpty()) put("labels", JSONArray(e.labels))
                },
            )
        }
        val text = JSONObject().put("version", 1).put("songs", songs).toString()
        val file = AtomicFile(File(context.filesDir, FILE))
        val out = file.startWrite()
        try {
            out.write(text.toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
