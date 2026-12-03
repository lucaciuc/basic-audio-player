package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.repeat.Entry
import com.ferhatozcelik.jetpackcomposetemplate.repeat.PartTime

/**
 * The rows of the playlist editor: position (or pick order while selecting), song, part,
 * play count and a drag handle.
 */
class EntryAdapter(
    context: Context,
    private val entries: List<Entry>,
    private val onDragStart: (row: View, position: Int) -> Unit,
) : BaseAdapter() {

    /** The entry playing now, or -1. */
    var current = -1
        set(value) {
            if (value == field) return
            field = value
            notifyDataSetChanged()
        }

    /** The entry being dragged, drawn dimmed in its new place; -1 when not dragging. */
    var dragging = -1
        set(value) {
            if (value == field) return
            field = value
            notifyDataSetChanged()
        }

    /** The pick order of a selected entry (1, 2, …), or 0. */
    var selectionOrder: (Int) -> Int = { 0 }
    var selecting = false

    private val inflater = LayoutInflater.from(context)
    private val style = RowStyle(context)
    private val density = context.resources.displayMetrics.density
    private val unknownArtist = context.getString(R.string.unknown_artist)
    private val wholeSong = context.getString(R.string.whole_song)
    private val endOfSong = context.getString(R.string.end_of_song)

    override fun getCount() = entries.size
    override fun getItem(position: Int) = entries[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: inflater.inflate(R.layout.item_entry, parent, false).also { it.tag = Holder(it) }
        val holder = view.tag as Holder
        holder.position = position
        val entry = entries[position]
        val order = selectionOrder(position)
        val state = when {
            order > 0 -> RowStyle.State.SELECTED
            position == current -> RowStyle.State.PLAYING
            else -> RowStyle.State.NORMAL
        }
        style.bind(holder.shape, position, entries.size, state)
        view.alpha = if (position == dragging) 0.4f else 1f

        holder.number.text = (if (order > 0) order else position + 1).toString()
        holder.numberBackground.setColor(if (order > 0) style.primary else style.secondaryContainer)
        holder.number.setTextColor(if (order > 0) style.onPrimary else style.onSecondaryContainer)

        holder.title.text = entry.title
        holder.title.setTextColor(style.text(state))
        val part = entry.part?.let { PartTime.label(it, endOfSong) } ?: wholeSong
        holder.detail.text = "${entry.artist ?: unknownArtist} · $part"
        holder.detail.setTextColor(style.secondaryText(state))

        holder.times.visibility = if (entry.times > 1) View.VISIBLE else View.GONE
        holder.times.text = view.context.getString(R.string.times_badge, entry.times)
        holder.handle.visibility = if (selecting) View.GONE else View.VISIBLE
        holder.handle.imageTintList = ColorStateList.valueOf(style.secondaryText(state))
        return view
    }

    @SuppressLint("ClickableViewAccessibility") // The row menu offers Move up / Move down.
    private inner class Holder(val row: View) {
        var position = 0
        val number: TextView = row.findViewById(R.id.number)
        val title: TextView = row.findViewById(R.id.title)
        val detail: TextView = row.findViewById(R.id.detail)
        val times: TextView = row.findViewById(R.id.times)
        val handle: ImageView = row.findViewById(R.id.handle)
        val shape: GradientDrawable = style.install(row)
        val numberBackground = GradientDrawable().apply { cornerRadius = 12 * density }

        init {
            number.background = numberBackground
            times.background = GradientDrawable().apply {
                cornerRadius = 8 * density
                setColor(style.secondaryContainer)
            }
            times.setTextColor(style.onSecondaryContainer)
            handle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) onDragStart(row, position)
                true
            }
        }
    }
}
