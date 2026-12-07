package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.AlertDialog
import android.content.Context
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.library.SortKey
import com.ferhatozcelik.jetpackcomposetemplate.library.SortOrder

/** Picks how the library is sorted: tap a key to sort by it, or flip the direction. */
object SortDialog {

    fun label(key: SortKey): Int = when (key) {
        SortKey.TITLE -> R.string.sort_title
        SortKey.ARTIST -> R.string.sort_artist
        SortKey.ALBUM -> R.string.sort_album
        SortKey.YEAR -> R.string.sort_year
        SortKey.GENRE -> R.string.sort_genre
        SortKey.DURATION -> R.string.sort_duration
        SortKey.DATE_ADDED -> R.string.sort_added
        SortKey.FILE_NAME -> R.string.sort_file_name
        SortKey.FOLDER -> R.string.sort_folder
        SortKey.FORMAT -> R.string.sort_format
        SortKey.QUALITY -> R.string.sort_quality
        SortKey.BITRATE -> R.string.sort_bitrate
        SortKey.SIZE -> R.string.sort_size
    }

    fun show(context: Context, current: SortOrder, onPick: (SortOrder) -> Unit) {
        val labels = SortKey.entries.map { context.getString(label(it)) }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(R.string.sort_by)
            .setSingleChoiceItems(labels, current.key.ordinal) { dialog, which ->
                onPick(current.copy(key = SortKey.entries[which]))
                dialog.dismiss()
            }
            .setNeutralButton(if (current.reversed) R.string.sort_normal else R.string.sort_reverse) { _, _ ->
                onPick(current.copy(reversed = !current.reversed))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
