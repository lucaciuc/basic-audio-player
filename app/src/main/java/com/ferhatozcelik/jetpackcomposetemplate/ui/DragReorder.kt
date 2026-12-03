package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.view.DragEvent
import android.view.View
import android.widget.ListView

/**
 * Drag-to-reorder for a ListView, with the platform's drag and drop (no extra library).
 * The row under the finger swaps places as the finger moves, and the list scrolls when the
 * finger nears its top or bottom edge.
 *
 * @param move moves the item at `from` to `to` in the data, and redraws.
 * @param onDragging tells the adapter which row is being dragged (-1 when done), to dim it.
 */
class DragReorder(
    private val list: ListView,
    private val move: (from: Int, to: Int) -> Unit,
    private val onDragging: (Int) -> Unit,
) {
    private var from = -1
    private var x = 0f
    private var y = 0f
    private var scrolling = false
    private val density = list.resources.displayMetrics.density
    private val edge = 72 * density
    private val step = (10 * density).toInt()

    private val autoScroll = object : Runnable {
        override fun run() {
            val dy = when {
                from < 0 -> 0
                y < edge -> -step
                y > list.height - edge -> step
                else -> 0
            }
            if (dy == 0) {
                scrolling = false
                return
            }
            list.scrollListBy(dy)
            retarget()
            list.postOnAnimation(this)
        }
    }

    init {
        list.setOnDragListener { _, event -> onDrag(event) }
    }

    /** Starts dragging [row], the view of item [position]; call on touch down on its handle. */
    fun start(row: View, position: Int) {
        from = position
        onDragging(from)
        if (!row.startDragAndDrop(null, View.DragShadowBuilder(row), null, 0)) {
            from = -1
            onDragging(-1)
        }
    }

    private fun onDrag(event: DragEvent): Boolean {
        when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> return from >= 0
            DragEvent.ACTION_DRAG_LOCATION -> {
                x = event.x
                y = event.y
                retarget()
                if (!scrolling && (y < edge || y > list.height - edge)) {
                    scrolling = true
                    list.postOnAnimation(autoScroll)
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                from = -1
                onDragging(-1)
            }
        }
        return true
    }

    private fun retarget() {
        if (from < 0) return
        val to = list.pointToPosition(x.toInt(), y.toInt()) - list.headerViewsCount
        if (to < 0 || to == from || to >= list.count - list.headerViewsCount - list.footerViewsCount) return
        move(from, to)
        from = to
        onDragging(from)
    }
}
