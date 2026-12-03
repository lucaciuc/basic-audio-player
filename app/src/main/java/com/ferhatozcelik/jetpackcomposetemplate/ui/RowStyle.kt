package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import com.ferhatozcelik.jetpackcomposetemplate.R

/**
 * The look shared by the song list and the playlist editor: rows grouped into one rounded
 * block as in Android 16 settings (large corners outside the group, small ones between
 * rows), and the colors for normal, playing and selected rows.
 */
class RowStyle(context: Context) {

    private val density = context.resources.displayMetrics.density
    private val outer = 24 * density
    private val inner = 4 * density

    val primary = context.getColor(R.color.primary)
    val onPrimary = context.getColor(R.color.on_primary)
    val primaryContainer = context.getColor(R.color.primary_container)
    val onPrimaryContainer = context.getColor(R.color.on_primary_container)
    val secondaryContainer = context.getColor(R.color.secondary_container)
    val onSecondaryContainer = context.getColor(R.color.on_secondary_container)
    val surfaceContainer = context.getColor(R.color.surface_container)
    val surfaceContainerHigh = context.getColor(R.color.surface_container_high)
    val onSurface = context.getColor(R.color.on_surface)
    val onSurfaceVariant = context.getColor(R.color.on_surface_variant)
    private val ripple = onSurface and 0x1FFFFFFF

    enum class State { NORMAL, PLAYING, SELECTED }

    /** Gives [row] its own background (a ripple keeps per-view state, so it can't be shared). */
    fun install(row: View): GradientDrawable {
        val shape = GradientDrawable()
        row.background = RippleDrawable(ColorStateList.valueOf(ripple), shape, null)
        return shape
    }

    fun bind(shape: GradientDrawable, position: Int, count: Int, state: State) {
        val top = if (position == 0) outer else inner
        val bottom = if (position == count - 1) outer else inner
        shape.cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        shape.setColor(
            when (state) {
                State.NORMAL -> surfaceContainer
                State.PLAYING -> primaryContainer
                State.SELECTED -> surfaceContainerHigh
            },
        )
    }

    /** Text color on a row in [state]: main and secondary. */
    fun text(state: State) = if (state == State.PLAYING) onPrimaryContainer else onSurface
    fun secondaryText(state: State) = if (state == State.PLAYING) onPrimaryContainer else onSurfaceVariant
}
