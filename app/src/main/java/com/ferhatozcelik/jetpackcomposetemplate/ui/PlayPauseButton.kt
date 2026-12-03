package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Button
import com.ferhatozcelik.jetpackcomposetemplate.R

/** A circle while paused that morphs into a rounded square while playing, as on Pixel. */
class PlayPauseButton(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private var showPlay = true
    private var cornerFraction = CIRCLE // Corner radius as a fraction of the size
    private var animator: ValueAnimator? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.primary) }
    private val iconSize = (24 * resources.displayMetrics.density).toInt()
    private val playIcon = icon(R.drawable.ic_play)
    private val pauseIcon = icon(R.drawable.ic_pause)

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.play)
        // The ripple is clipped to the same morphing shape.
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerFraction * view.width)
            }
        }
        foreground = RippleDrawable(
            ColorStateList.valueOf(context.getColor(R.color.on_primary) and 0x33FFFFFF), null, ColorDrawable(-1),
        )
    }

    fun setShowPlay(play: Boolean) {
        if (play == showPlay) return
        showPlay = play
        contentDescription = context.getString(if (play) R.string.play else R.string.pause)
        animator?.cancel()
        animator = ValueAnimator.ofFloat(cornerFraction, if (play) CIRCLE else SQUARE).apply {
            duration = 250
            addUpdateListener {
                cornerFraction = it.animatedValue as Float
                invalidateOutline()
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val radius = cornerFraction * width
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, fill)
        val icon = if (showPlay) playIcon else pauseIcon
        val left = (width - iconSize) / 2
        val top = (height - iconSize) / 2
        icon.setBounds(left, top, left + iconSize, top + iconSize)
        icon.draw(canvas)
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    private fun icon(id: Int): Drawable = context.getDrawable(id)!!.mutate().apply {
        setTint(context.getColor(R.color.on_primary))
    }

    private companion object {
        const val CIRCLE = 0.5f
        const val SQUARE = 0.3f
    }
}
