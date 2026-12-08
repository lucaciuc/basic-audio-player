package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.library.Track

/** Everything known about one song, from its tags, its stream and its file. Values can be copied. */
object TrackDetails {

    /** [onEdit]: shows an Edit button that calls it. */
    fun show(context: Context, t: Track, onEdit: (() -> Unit)? = null) {
        val rows = listOfNotNull(
            row(R.string.detail_title, t.title.ifEmpty { null }),
            row(R.string.detail_artist, t.artist),
            row(R.string.detail_album, t.album),
            row(R.string.detail_album_artist, t.albumArtist),
            row(R.string.detail_track, t.trackNumber.takeIf { it > 0 }?.toString()),
            row(R.string.detail_disc, t.discNumber.takeIf { it > 0 }?.toString()),
            row(R.string.detail_year, t.year.takeIf { it > 0 }?.toString()),
            row(R.string.detail_genre, t.genre),
            row(R.string.detail_length, t.durationMs.takeIf { it > 0 }?.let(::formatTime)),
            row(R.string.detail_format, t.codec),
            row(R.string.detail_sample_rate, t.sampleRate.takeIf { it > 0 }?.let(TrackText::rate)),
            row(R.string.detail_bits, t.bitsPerSample.takeIf { it > 0 }?.let(TrackText::bits)),
            row(R.string.detail_channels, t.channels.takeIf { it > 0 }?.let { TrackText.channels(context, it) }),
            row(R.string.detail_bitrate, t.bitrate.takeIf { it > 0 }?.let(TrackText::bitrate)),
            row(R.string.detail_size, t.sizeBytes.takeIf { it > 0 }?.let { TrackText.size(context, it) }),
            row(R.string.detail_added, t.addedSec.takeIf { it > 0 }?.let(TrackText::date)),
            row(R.string.detail_file, t.fileName.ifEmpty { null }),
            row(R.string.detail_folder, t.folder.ifEmpty { null }),
            row(R.string.detail_labels, t.labels.joinToString(", ").ifEmpty { null }),
        )
        val density = context.resources.displayMetrics.density
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = (24 * density).toInt()
            setPadding(side, (8 * density).toInt(), side, 0)
        }
        for ((label, value) in rows) {
            list.addView(
                TextView(context, null, 0, R.style.Text_LabelMedium).apply {
                    setText(label)
                    setPadding(0, (12 * density).toInt(), 0, 0)
                },
            )
            list.addView(
                TextView(context, null, 0, R.style.Text_BodyLarge).apply {
                    text = value
                    setTextIsSelectable(true)
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                },
            )
        }
        val builder = AlertDialog.Builder(context)
            .setTitle(R.string.song_details)
            .setView(ScrollView(context).apply { addView(list) })
            .setPositiveButton(R.string.close, null)
        if (onEdit != null) builder.setNeutralButton(R.string.edit) { _, _ -> onEdit() }
        builder.show()
    }

    private fun row(label: Int, value: String?): Pair<Int, String>? = value?.let { label to it }
}
