package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.NumberPicker
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Entry
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Part
import com.ferhatozcelik.jetpackcomposetemplate.repeat.PartTime

/**
 * Edits which part of a song an entry plays, and how many times in a row. Times are typed
 * (1:02.5) or taken from the playing position with "Now".
 */
object PartDialog {

    /**
     * @param position where the song is playing now, in ms from its start, or null if it
     *   isn't the song playing.
     */
    fun show(context: Context, title: Int, entry: Entry, position: () -> Long?, onSave: (Entry) -> Unit) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_part, null)
        val song: TextView = view.findViewById(R.id.part_song)
        val start: EditText = view.findViewById(R.id.part_start)
        val end: EditText = view.findViewById(R.id.part_end)
        val startNow: Button = view.findViewById(R.id.part_start_now)
        val endNow: Button = view.findViewById(R.id.part_end_now)
        val times: NumberPicker = view.findViewById(R.id.part_times)

        song.text = entry.title
        start.setText(entry.part?.let { PartTime.format(it.startMs) }.orEmpty())
        end.setText(entry.part?.endMs?.let(PartTime::format).orEmpty())
        times.minValue = 1
        times.maxValue = Entry.MAX_TIMES
        times.wrapSelectorWheel = false
        times.value = entry.times

        val playing = position() != null
        startNow.isEnabled = playing
        endNow.isEnabled = playing
        startNow.setOnClickListener { position()?.let { start.setText(PartTime.format(it)) } }
        endNow.setOnClickListener { position()?.let { end.setText(PartTime.format(it)) } }
        view.findViewById<Button>(R.id.part_whole).setOnClickListener {
            start.setText("")
            end.setText("")
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(view)
            .setPositiveButton(R.string.save, null) // Set below, so bad input keeps the dialog open
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val startMs = if (start.text.isBlank()) 0L else PartTime.parse(start.text.toString())
                val endMs = if (end.text.isBlank()) null else PartTime.parse(end.text.toString())
                if (startMs == null) {
                    start.error = context.getString(R.string.part_bad_time)
                    return@setOnClickListener
                }
                if (end.text.isNotBlank() && endMs == null) {
                    end.error = context.getString(R.string.part_bad_time)
                    return@setOnClickListener
                }
                if (endMs != null && endMs <= startMs) {
                    end.error = context.getString(R.string.part_end_before_start)
                    return@setOnClickListener
                }
                times.clearFocus() // Commits a typed number
                onSave(Entry.of(entry.uri, entry.title, entry.artist, Part(startMs, endMs), times.value))
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}
