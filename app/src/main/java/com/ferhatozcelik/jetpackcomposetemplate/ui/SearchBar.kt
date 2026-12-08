package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.Activity
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.ferhatozcelik.jetpackcomposetemplate.R

/**
 * The library's search bar (layout search_bar): filters as you type, after a short pause.
 * With nothing typed it offers the labels in use as chips. Back closes it.
 */
class SearchBar(
    private val activity: Activity,
    private val bar: View,
    private val onQuery: (String) -> Unit,
    private val onShownOrHidden: () -> Unit,
) {
    private val input: EditText = bar.findViewById(R.id.search_input)
    private val labelsScroll: View = bar.findViewById(R.id.search_labels_scroll)
    private val labelsRow: LinearLayout = bar.findViewById(R.id.search_labels)
    private val density = activity.resources.displayMetrics.density
    private val back = OnBackInvokedCallback { close() }
    private val send = Runnable { onQuery(input.text.toString()) }
    private var labels: List<Pair<String, Int>> = emptyList()

    val isOpen: Boolean get() = bar.visibility == View.VISIBLE

    init {
        bar.findViewById<View>(R.id.search_close).setOnClickListener { close() }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                bar.removeCallbacks(send)
                bar.postDelayed(send, DELAY_MS)
                showLabels()
            }
        })
        input.setOnEditorActionListener { _, _, _ ->
            input.windowInsetsController?.hide(WindowInsets.Type.ime())
            true
        }
    }

    fun open() {
        if (!isOpen) {
            bar.visibility = View.VISIBLE
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
            showLabels()
            onShownOrHidden()
        }
        input.requestFocus()
        input.windowInsetsController?.show(WindowInsets.Type.ime())
    }

    fun close() {
        if (!isOpen) return
        input.windowInsetsController?.hide(WindowInsets.Type.ime())
        bar.removeCallbacks(send)
        input.setText("")
        bar.removeCallbacks(send)
        bar.visibility = View.GONE
        activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        onQuery("")
        onShownOrHidden()
    }

    /** The labels in use, with how many songs have each. */
    fun setLabels(labels: List<Pair<String, Int>>) {
        if (labels == this.labels) return
        this.labels = labels
        labelsRow.removeAllViews()
        for ((label, count) in labels) {
            labelsRow.addView(
                TextView(activity, null, 0, R.style.Text_LabelMedium).apply {
                    text = "#$label  $count"
                    setBackgroundResource(R.drawable.bg_label_chip)
                    setTextColor(activity.getColor(R.color.on_secondary_container))
                    val h = (12 * density).toInt()
                    val v = (8 * density).toInt()
                    setPadding(h, v, h, v)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginEnd = (8 * density).toInt() }
                    setOnClickListener {
                        // Quoted, so labels with spaces work.
                        val query = if (label.contains(' ')) "#\"$label\" " else "#$label "
                        input.setText(query)
                        input.setSelection(query.length)
                    }
                },
            )
        }
        showLabels()
    }

    private fun showLabels() {
        labelsScroll.visibility = if (labels.isNotEmpty() && input.text.isBlank()) View.VISIBLE else View.GONE
    }

    private companion object {
        const val DELAY_MS = 150L
    }
}
