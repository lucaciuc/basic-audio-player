package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.widget.NumberPicker
import android.widget.RadioGroup
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.repeat.RepeatController
import com.ferhatozcelik.jetpackcomposetemplate.repeat.RepeatPolicy

/** Long-press on the repeat button: what to repeat, and how many times. */
object RepeatDialog {

    fun show(context: Context, controller: RepeatController) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_repeat, null)
        val modes: RadioGroup = view.findViewById(R.id.repeat_mode)
        val count: NumberPicker = view.findViewById(R.id.repeat_count)

        // Position 0 is "forever"; position n is n + 1 plays.
        count.minValue = 0
        count.maxValue = RepeatPolicy.MAX_COUNT - 1
        count.displayedValues = Array(RepeatPolicy.MAX_COUNT) { i ->
            if (i == 0) context.getString(R.string.repeat_forever) else context.getString(R.string.repeat_times, i + 1)
        }
        count.wrapSelectorWheel = false
        val policy = controller.policy
        count.value = if (policy.count == 0) 0 else policy.count - 1
        modes.check(
            when (policy.mode) {
                RepeatPolicy.Mode.OFF -> R.id.repeat_mode_off
                RepeatPolicy.Mode.ALL -> R.id.repeat_mode_all
                RepeatPolicy.Mode.ONE -> R.id.repeat_mode_one
            },
        )
        count.isEnabled = policy.mode != RepeatPolicy.Mode.OFF
        modes.setOnCheckedChangeListener { _, id -> count.isEnabled = id != R.id.repeat_mode_off }

        AlertDialog.Builder(context)
            .setTitle(R.string.repeat)
            .setView(view)
            .setPositiveButton(R.string.done) { _, _ ->
                val mode = when (modes.checkedRadioButtonId) {
                    R.id.repeat_mode_all -> RepeatPolicy.Mode.ALL
                    R.id.repeat_mode_one -> RepeatPolicy.Mode.ONE
                    else -> RepeatPolicy.Mode.OFF
                }
                controller.set(mode, if (count.value == 0) 0 else count.value + 1)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
