package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.library.Track

/**
 * The track rows, grouped into one rounded block as in Android 16 settings: large corners on
 * the outside of the group, small ones between rows. The playing track is highlighted.
 */
class TrackAdapter(context: Context) : BaseAdapter() {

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

    private val inflater = LayoutInflater.from(context)
    private val unknownArtist = context.getString(R.string.unknown_artist)
    private val density = context.resources.displayMetrics.density
    private val outer = 24 * density
    private val inner = 4 * density
    private val colors = Colors(context)

    override fun getCount() = tracks.size
    override fun getItem(position: Int) = tracks[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: inflater.inflate(R.layout.item_track, parent, false).also { it.tag = Holder(it) }
        val holder = view.tag as Holder
        val track = tracks[position]
        val selected = track.id == currentId

        val top = if (position == 0) outer else inner
        val bottom = if (position == tracks.size - 1) outer else inner
        holder.shape.cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        holder.shape.setColor(if (selected) colors.primaryContainer else colors.surfaceContainer)

        holder.icon.setImageResource(if (selected) R.drawable.ic_graphic_eq else R.drawable.ic_music_note)
        holder.icon.imageTintList = ColorStateList.valueOf(if (selected) colors.onPrimary else colors.onSecondaryContainer)
        holder.iconBackground.setColor(if (selected) colors.primary else colors.secondaryContainer)

        holder.title.text = track.title
        holder.artist.text = track.artist ?: unknownArtist
        holder.duration.text = if (track.durationMs > 0) formatTime(track.durationMs) else ""
        val text = if (selected) colors.onPrimaryContainer else colors.onSurface
        val secondary = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant
        holder.title.setTextColor(text)
        holder.artist.setTextColor(secondary)
        holder.duration.setTextColor(secondary)
        return view
    }

    private inner class Holder(view: View) {
        val icon: ImageView = view.findViewById(R.id.icon)
        val title: TextView = view.findViewById(R.id.title)
        val artist: TextView = view.findViewById(R.id.artist)
        val duration: TextView = view.findViewById(R.id.duration)
        val shape = GradientDrawable()
        val iconBackground = GradientDrawable().apply { cornerRadius = 12 * density }

        init {
            // Each row owns its drawables: a ripple keeps per-view state and can't be shared.
            view.background = RippleDrawable(ColorStateList.valueOf(colors.ripple), shape, null)
            icon.background = iconBackground
        }
    }

    private class Colors(context: Context) {
        val primary = context.getColor(R.color.primary)
        val onPrimary = context.getColor(R.color.on_primary)
        val primaryContainer = context.getColor(R.color.primary_container)
        val onPrimaryContainer = context.getColor(R.color.on_primary_container)
        val secondaryContainer = context.getColor(R.color.secondary_container)
        val onSecondaryContainer = context.getColor(R.color.on_secondary_container)
        val surfaceContainer = context.getColor(R.color.surface_container)
        val onSurface = context.getColor(R.color.on_surface)
        val onSurfaceVariant = context.getColor(R.color.on_surface_variant)
        val ripple = onSurface and 0x1FFFFFFF
    }
}
