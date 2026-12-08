package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.Activity
import android.view.View
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.repeat.OrderedSelection

/**
 * Picking several rows of a list, in order, with the selection bar (layout selection_bar)
 * showing the count and the actions. Back clears the selection. Used by the library and
 * the playlist editor; each adds its own actions with [action].
 *
 * @param keys every row's key, in list order (for ranges).
 * @param onChanged redraws the list (the rows show the pick order).
 */
class ListSelection<K>(
    private val activity: Activity,
    private val bar: View,
    private val keys: () -> List<K>,
    private val onChanged: () -> Unit,
) {
    val selection = OrderedSelection<K>()
    val isActive: Boolean get() = selection.isActive

    private val count: TextView = bar.findViewById(R.id.selection_count)
    private val range: View = bar.findViewById(R.id.selection_range)
    private var backRegistered = false
    private val actions = mutableListOf<Pair<View, (Int) -> Boolean>>()
    private val back = OnBackInvokedCallback { clear() }

    init {
        bar.findViewById<View>(R.id.selection_close).setOnClickListener { clear() }
        range.setOnClickListener {
            selection.selectRange(keys())
            update()
        }
        bar.visibility = View.GONE // Not update(): the caller is still being set up.
    }

    /**
     * Shows the bar button [viewId] and runs [run] with the picked keys, in pick order.
     * [enabledFor] says, from the number picked, whether the button can be used. With
     * [clears] false the selection stays (for a button that opens a menu).
     */
    fun action(viewId: Int, enabledFor: (Int) -> Boolean = { true }, clears: Boolean = true, run: (List<K>) -> Unit) {
        val button = bar.findViewById<View>(viewId).apply {
            visibility = View.VISIBLE
            setOnClickListener {
                val picked = selection.items
                if (clears) clear()
                run(picked)
            }
        }
        actions += button to enabledFor
    }

    fun toggle(key: K) {
        selection.toggle(key)
        update()
    }

    fun retain(present: Collection<K>) {
        selection.retainAll(present)
        update()
    }

    fun clear() {
        selection.clear()
        update()
    }

    private fun update() {
        val active = selection.isActive
        bar.visibility = if (active) View.VISIBLE else View.GONE
        count.text = activity.resources.getQuantityString(R.plurals.selected_count, selection.size, selection.size)
        // A range runs from the first pick to the last, so it needs two.
        range.isEnabled = selection.size >= 2
        range.alpha = if (range.isEnabled) 1f else 0.38f
        for ((button, enabledFor) in actions) {
            button.isEnabled = enabledFor(selection.size)
            button.alpha = if (button.isEnabled) 1f else 0.38f
        }
        if (active != backRegistered) {
            val dispatcher = activity.onBackInvokedDispatcher
            if (active) dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
            else dispatcher.unregisterOnBackInvokedCallback(back)
            backRegistered = active
        }
        onChanged()
    }
}
