package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.R

/**
 * The audio info screen: the phone's outputs, what the audio chip can decode, USB DAC
 * formats, Android's decoders, and what the player did for the last songs. Read again
 * every time the screen is shown.
 */
class InfoActivity : Activity() {

    private lateinit var sections: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_info)
        sections = findViewById(R.id.sections)
        findViewById<View>(R.id.back).setOnClickListener { finish() }

        val bar = findViewById<View>(R.id.bar)
        val scroll = findViewById<View>(R.id.scroll)
        val gutter = (16 * resources.displayMetrics.density).toInt()
        findViewById<View>(R.id.info_root).setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            bar.setPadding(bars.left + gutter / 2, bars.top, bars.right + gutter, 0)
            scroll.setPadding(bars.left + gutter, 0, bars.right + gutter, bars.bottom + gutter)
            WindowInsets.CONSUMED
        }
    }

    override fun onResume() {
        super.onResume()
        val report = AudioReport(applicationContext)
        Thread {
            val result = runCatching { report.build() }
                .getOrElse { listOf(AudioReport.Section(getString(R.string.info_title), it.toString())) }
            runOnUiThread { if (!isDestroyed) show(result) }
        }.start()
    }

    private fun show(result: List<AudioReport.Section>) {
        sections.removeAllViews()
        for (section in result) {
            val view = layoutInflater.inflate(R.layout.item_info_section, sections, false)
            view.findViewById<TextView>(R.id.section_title).text = section.title
            view.findViewById<TextView>(R.id.section_body).text = section.body
            sections.addView(view)
        }
    }
}
