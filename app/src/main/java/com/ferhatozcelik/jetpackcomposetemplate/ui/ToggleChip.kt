package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.widget.Button
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.R

/** A small pill button with an icon and optional text that is tinted while switched on. */
class ToggleChip(context: Context, attrs: AttributeSet?) : TextView(context, attrs) {

    private val shape = GradientDrawable().apply { cornerRadius = 20 * resources.displayMetrics.density }
    private val onBackground = context.getColor(R.color.secondary_container)
    private val onContent = context.getColor(R.color.on_secondary_container)
    private val offContent = context.getColor(R.color.on_surface_variant)

    init {
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        background = RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.on_surface) and 0x1FFFFFFF), shape, null)
        setOn(false)
    }

    fun setIcon(resId: Int) = setCompoundDrawablesRelativeWithIntrinsicBounds(resId, 0, 0, 0)

    fun setOn(on: Boolean) {
        shape.setColor(if (on) onBackground else Color.TRANSPARENT)
        val content = if (on) onContent else offContent
        setTextColor(content)
        compoundDrawableTintList = ColorStateList.valueOf(content)
        stateDescription = context.getString(if (on) R.string.state_on else R.string.state_off)
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
}
