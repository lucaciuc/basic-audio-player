package com.ferhatozcelik.jetpackcomposetemplate.repeat

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Saved playlists, kept in one small JSON file in the app's private storage. Read once,
 * then served from memory; every change rewrites the file atomically. Main thread only:
 * the file is a few kilobytes.
 */
object Playlists {

    private const val FILE = "playlists.json"
    private var cache: MutableList<Playlist>? = null

    fun all(context: Context): List<Playlist> = load(context).toList()

    fun get(context: Context, id: String): Playlist? = load(context).firstOrNull { it.id == id }

    fun create(context: Context, name: String, entries: List<Entry> = emptyList()): Playlist {
        val playlist = Playlist(UUID.randomUUID().toString(), name, entries)
        load(context) += playlist
        write(context)
        return playlist
    }

    /** Replaces the playlist with the same id. */
    fun save(context: Context, playlist: Playlist) {
        val list = load(context)
        val index = list.indexOfFirst { it.id == playlist.id }
        if (index < 0) list += playlist else list[index] = playlist
        write(context)
    }

    fun delete(context: Context, id: String) {
        load(context).removeAll { it.id == id }
        write(context)
    }

    private fun load(context: Context): MutableList<Playlist> {
        cache?.let { return it }
        val file = AtomicFile(File(context.filesDir, FILE))
        val loaded = runCatching { parse(String(file.readFully(), Charsets.UTF_8)) }.getOrDefault(mutableListOf())
        cache = loaded
        return loaded
    }

    private fun write(context: Context) {
        val file = AtomicFile(File(context.filesDir, FILE))
        val out = file.startWrite()
        try {
            out.write(toJson(load(context)).toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /** Entries as JSON text, e.g. to keep an unsaved list across a screen rotation. */
    fun encode(entries: List<Entry>): String = entriesToJson(entries).toString()

    fun decode(json: String): List<Entry> = runCatching { entriesFromJson(JSONArray(json)) }.getOrDefault(emptyList())

    private fun toJson(playlists: List<Playlist>): String {
        val array = JSONArray()
        for (p in playlists) {
            array.put(JSONObject().put("id", p.id).put("name", p.name).put("entries", entriesToJson(p.entries)))
        }
        return JSONObject().put("version", 1).put("playlists", array).toString()
    }

    private fun parse(json: String): MutableList<Playlist> {
        val array = JSONObject(json).getJSONArray("playlists")
        return MutableList(array.length()) { i ->
            val p = array.getJSONObject(i)
            Playlist(p.getString("id"), p.getString("name"), entriesFromJson(p.getJSONArray("entries")))
        }
    }

    private fun entriesToJson(entries: List<Entry>): JSONArray {
        val array = JSONArray()
        for (e in entries) {
            array.put(
                JSONObject().apply {
                    put("uri", e.uri)
                    put("title", e.title)
                    e.artist?.let { put("artist", it) }
                    e.part?.let { part ->
                        put("start", part.startMs)
                        part.endMs?.let { put("end", it) }
                    }
                    if (e.times != 1) put("times", e.times)
                },
            )
        }
        return array
    }

    private fun entriesFromJson(items: JSONArray): List<Entry> = (0 until items.length()).mapNotNull { j ->
        val e = items.getJSONObject(j)
        // A damaged entry is dropped rather than losing the whole playlist.
        runCatching {
            val part = if (e.has("start")) Part(e.getLong("start"), if (e.has("end")) e.getLong("end") else null) else null
            Entry.of(
                uri = e.getString("uri"),
                title = e.getString("title"),
                artist = if (e.has("artist")) e.getString("artist") else null,
                part = part,
                times = e.optInt("times", 1).coerceIn(1, Entry.MAX_TIMES),
            )
        }.getOrNull()
    }
}
