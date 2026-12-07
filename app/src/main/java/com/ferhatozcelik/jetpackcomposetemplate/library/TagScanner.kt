package com.ferhatozcelik.jetpackcomposetemplate.library

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.FileInfo
import kotlin.concurrent.thread

/**
 * Reads, in the background, the files whose tags Android's index lacks (see
 * [Library.needsFile]) and haven't been read before. Hands back the updated library now and
 * then while it works, and once at the end, then saves what it read. Starting again, or
 * [cancel], stops a scan in progress at the next file.
 */
class TagScanner(context: Context) {

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var generation = 0

    /**
     * @param cache what [TagCache.load] returned for this library load; the scanner adds to it.
     * @param sorted puts a list in the current sort order (called on the scanner's thread).
     * @param onUpdate gets the updated library on the main thread.
     */
    fun start(
        tracks: List<Track>,
        cache: HashMap<String, TagCache.Item>,
        sorted: (List<Track>) -> List<Track>,
        onUpdate: (List<Track>) -> Unit,
    ) {
        val run = ++generation
        val pending = tracks.filter { t -> Library.needsFile(t) && cache[t.id]?.matches(t) != true }
        if (pending.isEmpty()) return
        thread(name = "tag-scanner") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            var lastUpdate = SystemClock.uptimeMillis()
            for ((n, t) in pending.withIndex()) {
                if (run != generation) break
                // A file that can't be read is remembered too, so it isn't tried on every start.
                val info = Library.readFile(app, t) ?: FileInfo()
                cache[t.id] = TagCache.Item(t.sizeBytes, t.modified, info)
                val now = SystemClock.uptimeMillis()
                if (now - lastUpdate > UPDATE_MS && n < pending.size - 1) {
                    lastUpdate = now
                    post(run, sorted(Library.applyCache(tracks, cache)), onUpdate)
                }
            }
            TagCache.save(app, cache, tracks.mapTo(HashSet()) { it.id })
            if (run == generation) post(run, sorted(Library.applyCache(tracks, cache)), onUpdate)
        }
    }

    fun cancel() {
        generation++
    }

    private fun post(run: Int, list: List<Track>, onUpdate: (List<Track>) -> Unit) {
        main.post { if (run == generation) onUpdate(list) }
    }

    private companion object {
        /** A big first scan shows its progress every few seconds instead of only at the end. */
        const val UPDATE_MS = 3000L
    }
}
