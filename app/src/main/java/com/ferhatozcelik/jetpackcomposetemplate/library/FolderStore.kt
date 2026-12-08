package com.ferhatozcelik.jetpackcomposetemplate.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Folders the user added through the system folder picker. Android keeps the access
 * across restarts once it is taken as persistable; this remembers which folders they are.
 */
class FolderStore(context: Context) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    fun folders(): List<Uri> =
        prefs.getStringSet(KEY, emptySet()).orEmpty().map(Uri::parse).sortedBy { label(it) }

    fun add(tree: Uri) {
        // Write access too, so edited tags can be written into the files; read-only if that's all Android gave.
        runCatching { resolver.takePersistableUriPermission(tree, READ_WRITE) }
            .onFailure { resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        save(folders() + tree)
    }

    fun remove(tree: Uri) {
        runCatching { resolver.releasePersistableUriPermission(tree, READ_WRITE) }
            .onFailure { runCatching { resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        save(folders() - tree)
    }

    private fun save(folders: List<Uri>) {
        prefs.edit().putStringSet(KEY, folders.mapTo(HashSet()) { it.toString() }).apply()
    }

    companion object {
        private const val KEY = "folders"
        private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** "Music/Games" for a folder in internal storage, the storage's own name otherwise. */
        fun label(tree: Uri): String {
            val id = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return tree.toString()
            val path = id.substringAfter(':', "")
            return path.ifEmpty { id.substringBefore(':') }
        }
    }
}
