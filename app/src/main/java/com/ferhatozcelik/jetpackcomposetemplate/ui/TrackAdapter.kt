package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.library.SortKey
import com.ferhatozcelik.jetpackcomposetemplate.library.Track

/**
 * The song rows. The playing song is highlighted; while selecting, selected songs show the
 * order they were picked in.
 */
class TrackAdapter(private val context: Context) : BaseAdapter() {

    var tracks: List<Track> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var currentId: String? = null
        set(value) {
            if (value == field) return
            field = value
            notifyDataSetChanged()
        }

    /** What the list is sorted by: the line under each title shows that value. Null: just the artist. */
    var sortKey: SortKey? = null
        set(value) {
            if (value == field) return
            field = value
            notifyDataSetChanged()
        }

    /** The pick order of a selected song (1, 2, …), or 0. */
    var selectionOrder: (Track) -> Int = { 0 }

    private val inflater = LayoutInflater.from(context)
    private val unknownArtist = context.getString(R.string.unknown_artist)
    private val density = context.resources.displayMetrics.density
    private val style = RowStyle(context)

    override fun getCount() = tracks.size
    override fun getItem(position: Int) = tracks[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: inflater.inflate(R.layout.item_track, parent, false).also { it.tag = Holder(it) }
        val holder = view.tag as Holder
        val track = tracks[position]
        val order = selectionOrder(track)
        val state = when {
            order > 0 -> RowStyle.State.SELECTED
            track.id == currentId -> RowStyle.State.PLAYING
            else -> RowStyle.State.NORMAL
        }
        style.bind(holder.shape, position, tracks.size, state)

        if (order > 0) {
            // The pick order replaces the icon.
            holder.icon.visibility = View.INVISIBLE
            holder.badge.visibility = View.VISIBLE
            holder.badge.text = order.toString()
            holder.iconBackground.setColor(style.primary)
        } else {
            val playing = state == RowStyle.State.PLAYING
            holder.badge.visibility = View.GONE
            holder.icon.visibility = View.VISIBLE
            holder.icon.setImageResource(if (playing) R.drawable.ic_graphic_eq else R.drawable.ic_music_note)
            holder.icon.imageTintList = ColorStateList.valueOf(if (playing) style.onPrimary else style.onSecondaryContainer)
            holder.iconBackground.setColor(if (playing) style.primary else style.secondaryContainer)
        }

        holder.title.text = track.title
        holder.artist.text = sortKey?.let { TrackText.detail(context, track, it, unknownArtist) } ?: track.artist ?: unknownArtist
        holder.duration.text = if (track.durationMs > 0) formatTime(track.durationMs) else ""
        holder.title.setTextColor(style.text(state))
        holder.artist.setTextColor(style.secondaryText(state))
        holder.duration.setTextColor(style.secondaryText(state))
        return view
    }

    private inner class Holder(view: View) {
        val icon: ImageView = view.findViewById(R.id.icon)
        val badge: TextView = view.findViewById(R.id.badge)
        val title: TextView = view.findViewById(R.id.title)
        val artist: TextView = view.findViewById(R.id.artist)
        val duration: TextView = view.findViewById(R.id.duration)
        val shape: GradientDrawable = style.install(view)
        val iconBackground = GradientDrawable().apply { cornerRadius = 12 * density }

        init {
            view.findViewById<View>(R.id.icon_frame).background = iconBackground
            badge.setTextColor(style.onPrimary)
        }
    }
}
