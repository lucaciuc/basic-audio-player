package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.Features
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.library.FileTagWriter
import com.ferhatozcelik.jetpackcomposetemplate.library.SongEdit
import com.ferhatozcelik.jetpackcomposetemplate.library.SongEdits
import com.ferhatozcelik.jetpackcomposetemplate.library.Track
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.TagChanges
import com.ferhatozcelik.jetpackcomposetemplate.library.tags.write.TagWriter

/**
 * Edits the tags and labels of one or more songs. With several, a field shows a value only if
 * all of them share it; left empty, each song keeps its own. Saving keeps the changes in the
 * app; "Also write into the file" also puts the tag fields into the files.
 */
object EditTagsDialog {

    /**
     * @param tracks the songs as shown (with earlier edits applied).
     * @param onSave the new edits by song id, and the songs whose files to write with what.
     */
    fun show(
        context: Context,
        tracks: List<Track>,
        edits: Map<String, SongEdit>,
        allLabels: List<String>,
        onSave: (Map<String, SongEdit>, List<Pair<Track, TagChanges>>) -> Unit,
    ) {
        if (tracks.isEmpty()) return
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_edit_tags, null)
        val many = tracks.size > 1
        val editFields = Features.EDIT_TAGS
        val editLabels = Features.LABELS

        view.findViewById<View>(R.id.edit_summary).visibility = if (many) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.edit_tag_fields).visibility = if (editFields) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.edit_labels_section).visibility = if (editLabels) View.VISIBLE else View.GONE
        // A title or track number shared by several songs makes no sense.
        for (id in intArrayOf(R.id.edit_title_label, R.id.edit_title, R.id.edit_track_column)) {
            view.findViewById<View>(id).visibility = if (many) View.GONE else View.VISIBLE
        }

        val fields = listOf(
            TextField(view.findViewById(R.id.edit_title), tracks, { it.title }) { e, v -> e.copy(title = v) },
            TextField(view.findViewById(R.id.edit_artist), tracks, { it.artist }) { e, v -> e.copy(artist = v) },
            TextField(view.findViewById(R.id.edit_album), tracks, { it.album }) { e, v -> e.copy(album = v) },
            TextField(view.findViewById(R.id.edit_album_artist), tracks, { it.albumArtist }) { e, v -> e.copy(albumArtist = v) },
            TextField(view.findViewById(R.id.edit_genre), tracks, { it.genre }) { e, v -> e.copy(genre = v) },
            NumberField(view.findViewById(R.id.edit_year), tracks, { it.year }) { e, v -> e.copy(year = v) },
            NumberField(view.findViewById(R.id.edit_track), tracks, { it.trackNumber }) { e, v -> e.copy(track = v) },
            NumberField(view.findViewById(R.id.edit_disc), tracks, { it.discNumber }) { e, v -> e.copy(disc = v) },
        ).filter { editFields && (!many || it.view.id !in setOf(R.id.edit_title, R.id.edit_track)) }
        fields.forEach { it.show(context) }

        // Labels: the ones every song has; adding or removing applies to all of them.
        val labelsInput: EditText = view.findViewById(R.id.edit_labels)
        val shared = tracks.map { t -> t.labels.map { it.lowercase() }.toSet() }.reduce { a, b -> a intersect b }
        val sharedLabels = tracks.first().labels.filter { it.lowercase() in shared }
        labelsInput.setText(sharedLabels.joinToString(", "))
        labelChips(context, view.findViewById(R.id.edit_label_chips), allLabels, labelsInput)
        view.findViewById<View>(R.id.edit_label_chips_scroll).visibility = if (allLabels.isEmpty()) View.GONE else View.VISIBLE

        val writable = Features.WRITE_TAGS && editFields && tracks.any { TagWriter.supports(it.fileName) }
        val write: CheckBox = view.findViewById(R.id.edit_write)
        write.visibility = if (writable) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.edit_write_note).visibility = if (writable) View.VISIBLE else View.GONE

        val title = if (editFields) context.resources.getQuantityString(R.plurals.edit_title, tracks.size, tracks.size)
        else context.getString(R.string.detail_labels)
        val builder = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(view)
            .setPositiveButton(R.string.save, null) // Set below, so a bad number keeps the dialog open
            .setNegativeButton(R.string.cancel, null)
        val hasFieldEdits = tracks.any { edits[it.id]?.hasFieldEdits == true }
        if (editFields && hasFieldEdits) {
            builder.setNeutralButton(R.string.edit_undo) { _, _ ->
                onSave(tracks.associate { it.id to (edits[it.id]?.labelsOnly() ?: SongEdit()) }, emptyList())
            }
        }
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (fields.any { !it.valid(context) }) return@setOnClickListener
                val newLabels = SongEdits.parseLabels(labelsInput.text.toString())
                val removed = sharedLabels.map { it.lowercase() }.toSet() - newLabels.map { it.lowercase() }.toSet()
                val result = LinkedHashMap<String, SongEdit>()
                for (t in tracks) {
                    var edit = edits[t.id] ?: SongEdit()
                    for (field in fields) edit = field.applyTo(edit)
                    if (editLabels) {
                        val labels = (t.labels.filter { it.lowercase() !in removed } + newLabels).distinctBy { it.lowercase() }
                        edit = edit.copy(labels = labels)
                    }
                    result[t.id] = edit
                }
                val toWrite = if (write.isChecked) {
                    tracks.filter { TagWriter.supports(it.fileName) }
                        .map { it to FileTagWriter.changesOf(result.getValue(it.id)) }
                        .filter { !it.second.isEmpty }
                } else {
                    emptyList()
                }
                onSave(result, toWrite)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    /** One field in the dialog. Unchanged text leaves the songs' values as they are. */
    private abstract class Field(val view: EditText, private val common: String?) {
        fun show(context: Context) {
            if (common == null) view.hint = context.getString(R.string.edit_mixed) else view.setText(common)
        }

        /** The text, if the listener changed it. */
        protected fun changed(): String? {
            val text = view.text.toString().trim()
            return when {
                common == null && text.isEmpty() -> null // Mixed, left empty: each keeps its own
                text == common -> null
                else -> text
            }
        }

        open fun valid(context: Context) = true

        abstract fun applyTo(edit: SongEdit): SongEdit
    }

    private class TextField(
        view: EditText,
        tracks: List<Track>,
        get: (Track) -> String?,
        private val set: (SongEdit, String) -> SongEdit,
    ) : Field(view, EditTagsDialog.commonValue(tracks) { get(it).orEmpty() }) {
        override fun applyTo(edit: SongEdit) = changed()?.let { set(edit, it) } ?: edit
    }

    private class NumberField(
        view: EditText,
        tracks: List<Track>,
        get: (Track) -> Int,
        private val set: (SongEdit, Int) -> SongEdit,
    ) : Field(view, EditTagsDialog.commonValue(tracks) { t -> get(t).takeIf { it > 0 }?.toString().orEmpty() }) {
        override fun valid(context: Context): Boolean {
            val text = changed() ?: return true
            if (text.isEmpty() || text.toIntOrNull() != null) return true
            view.error = context.getString(R.string.edit_bad_number)
            return false
        }

        override fun applyTo(edit: SongEdit) = changed()?.let { set(edit, it.toIntOrNull() ?: 0) } ?: edit
    }

    /** The value all the songs share, or null if they differ. */
    private fun commonValue(tracks: List<Track>, get: (Track) -> String): String? =
        tracks.map(get).distinct().singleOrNull()

    /** Existing labels as chips: a tap adds one to the field. */
    private fun labelChips(context: Context, row: LinearLayout, labels: List<String>, input: EditText) {
        val density = context.resources.displayMetrics.density
        for (label in labels) {
            row.addView(
                TextView(context, null, 0, R.style.Text_LabelMedium).apply {
                    text = "#$label"
                    setBackgroundResource(R.drawable.bg_label_chip)
                    setTextColor(context.getColor(R.color.on_secondary_container))
                    setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginEnd = (6 * density).toInt() }
                    setOnClickListener {
                        val current = SongEdits.parseLabels(input.text.toString())
                        if (current.none { it.equals(label, ignoreCase = true) }) {
                            input.setText((current + label).joinToString(", "))
                            input.setSelection(input.text.length)
                        }
                    }
                },
            )
        }
    }
}
