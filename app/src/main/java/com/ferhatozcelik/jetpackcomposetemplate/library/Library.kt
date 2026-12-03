package com.ferhatozcelik.jetpackcomposetemplate.library

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Entry
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import java.text.Collator

/** A playable file. [durationMs] is 0 when unknown (files from added folders). */
data class Track(val uri: Uri, val title: String, val artist: String?, val durationMs: Long) {
    val id: String get() = uri.toString()

    /** The whole song, once, as a queue or playlist entry. */
    fun toEntry(): Entry = Entry.of(id, title, artist)
}

/**
 * The music list: everything Android has indexed, plus the files in folders added in the
 * app. Android doesn't index tracker modules (.xm, .mod) or .spx files, so adding the folder
 * that holds them is how they show up.
 */
object Library {

    /** Extensions picked up from added folders. */
    val PLAYABLE_EXTENSIONS = setOf(
        "mp3", "m4a", "m4b", "aac", "wav", "flac", "ogg", "oga", "opus", "spx",
        "xm", "mod", "s3m", "it", "mptm",
    )

    /** Reads the whole library. Blocking: call off the main thread. */
    fun load(context: Context): List<Track> {
        val resolver = context.contentResolver
        val indexed = queryMediaStore(resolver)
        val seen = indexed.mapTo(HashSet()) { it.key }
        val fromFolders = FolderStore(context).folders()
            .flatMap { scanFolder(resolver, it) }
            .filter { seen.add(it.key) } // Skip files Android already listed, and duplicates.
        val collator = Collator.getInstance() // Sorts accents and case the way the user's language does.
        return (indexed + fromFolders).map { it.track }.sortedWith { a, b -> collator.compare(a.title, b.title) }
    }

    /**
     * A single file another app asked to open. Only its name is known up front; ExoPlayer
     * reads the title, artist and length from the file's own tags once it plays. Blocking.
     */
    fun single(context: Context, uri: Uri): Track {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: uri.toString()
        return Track(uri, name.substringBeforeLast('.'), artist = null, durationMs = 0)
    }

    /** A file's name and size: enough to spot the same file reached two ways. */
    private class Found(val track: Track, val key: String)

    private fun queryMediaStore(resolver: ContentResolver): List<Found> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
        )
        val result = ArrayList<Found>()
        resolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                val artist = c.getString(2)?.takeUnless { it == MediaStore.UNKNOWN_STRING }
                val track = Track(uri, c.getString(1).orEmpty(), artist, c.getLong(3))
                result += Found(track, "${c.getString(4)}|${c.getLong(5)}")
            }
        }
        return result
    }

    private fun scanFolder(resolver: ContentResolver, tree: Uri): List<Found> {
        val result = ArrayList<Found>()
        val pending = ArrayDeque<String>()
        pending += runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return result
        val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        while (pending.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, pending.removeFirst())
            // A folder that was deleted or whose access was revoked is skipped.
            val cursor = runCatching { resolver.query(children, projection, null, null, null) }.getOrNull() ?: continue
            cursor.use { c ->
                while (c.moveToNext()) {
                    val documentId = c.getString(0)
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == Document.MIME_TYPE_DIR) {
                        pending += documentId
                        continue
                    }
                    val extension = name.substringAfterLast('.', "").lowercase()
                    if (extension !in PLAYABLE_EXTENSIONS) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
                    val track = Track(uri, name.substringBeforeLast('.'), artist = null, durationMs = 0)
                    result += Found(track, "$name|${c.getLong(3)}")
                }
            }
        }
        return result
    }
}
