package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Entry
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Playlists

/** The playlist list, "add to playlist" and naming dialogs. */
object PlaylistDialogs {

    /** All playlists: tap one to open it, or make a new one. */
    fun showPlaylists(activity: Activity) {
        val playlists = Playlists.all(activity)
        val builder = AlertDialog.Builder(activity)
            .setTitle(R.string.playlists)
            .setPositiveButton(R.string.new_playlist) { _, _ ->
                askName(activity, R.string.new_playlist, "") { name -> open(activity, Playlists.create(activity, name).id) }
            }
            .setNegativeButton(R.string.close, null)
        if (playlists.isEmpty()) {
            builder.setMessage(R.string.playlists_empty)
        } else {
            val labels = playlists.map { p ->
                "${p.name} · ${activity.resources.getQuantityString(R.plurals.entry_count, p.entries.size, p.entries.size)}"
            }
            builder.setItems(labels.toTypedArray()) { _, which -> open(activity, playlists[which].id) }
        }
        builder.show()
    }

    /** Opens the editor for a saved playlist, or for the queue when [id] is null. */
    fun open(activity: Activity, id: String?) {
        activity.startActivity(Intent(activity, PlaylistActivity::class.java).putExtra(PlaylistActivity.EXTRA_ID, id))
    }

    /** Appends [entries] to a playlist the user picks, or to a new one. */
    fun addToPlaylist(activity: Activity, entries: List<Entry>, exceptId: String? = null) {
        if (entries.isEmpty()) return
        val playlists = Playlists.all(activity).filter { it.id != exceptId }
        val labels = (playlists.map { it.name } + activity.getString(R.string.new_playlist_ellipsis)).toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle(R.string.add_to_playlist)
            .setItems(labels) { _, which ->
                if (which < playlists.size) {
                    val p = playlists[which]
                    Playlists.save(activity, p.copy(entries = p.entries + entries))
                    added(activity, entries.size, p.name)
                } else {
                    askName(activity, R.string.new_playlist, "") { name ->
                        Playlists.create(activity, name, entries)
                        added(activity, entries.size, name)
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun askName(activity: Activity, title: Int, initial: String, onName: (String) -> Unit) {
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(initial)
            setSelection(initial.length)
            hint = activity.getString(R.string.playlist_name)
        }
        val padding = (24 * activity.resources.displayMetrics.density).toInt()
        val frame = FrameLayout(activity).apply {
            setPadding(padding, padding / 2, padding, 0)
            addView(input)
        }
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(frame)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString().trim()
                onName(name.ifEmpty { activity.getString(R.string.untitled_playlist) })
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        input.requestFocus()
    }

    private fun added(activity: Activity, count: Int, name: String) {
        val text = activity.resources.getQuantityString(R.plurals.added_to_playlist, count, count, name)
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }
}
