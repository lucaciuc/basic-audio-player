package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import com.ferhatozcelik.jetpackcomposetemplate.R
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The Pixel "squiggly" seek bar: the played part is a wave that flows while music plays and
 * flattens when paused, with a vertical handle as on the Material 3 Expressive slider.
 *
 * While playing it redraws itself about 30 times a second, reading the position straight
 * from the player each time; nothing else in the window is redrawn. The loop needs no
 * stopping: a view that isn't drawn (app in the background, screen off) never schedules its
 * next frame, and drawing resumes when the window is shown again.
 */
class WaveSeekBar(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    /** Current position in milliseconds. Called on every frame, so it must be cheap. */
    var positionProvider: () -> Long = { 0L }

    var durationMs = 0L
        set(value) {
            field = value
            invalidate()
        }

    /** Called with the drawn position on every frame, for the elapsed-time label. */
    var onPositionDrawn: ((Long) -> Unit)? = null

    var onSeek: ((Float) -> Unit)? = null

    private var playing = false
    private var amplitude = 0f // 0 = flat, 1 = full wave
    private var amplitudeAnimator: ValueAnimator? = null
    private var dragFraction = -1f // While a finger is down
    private var framePosted = false

    private val density = resources.displayMetrics.density
    private val inset = 6 * density
    private val gap = 6 * density
    private val waveHeight = 3 * density
    private val wavelength = 32 * density
    private val handleHalf = 10 * density
    private val step = 2 * density
    private val wave = Path()

    private val activePaint = strokePaint(context.getColor(R.color.primary))
    private val inactivePaint = strokePaint(context.getColor(R.color.outline_variant))

    private val nextFrame = Runnable {
        framePosted = false
        invalidate()
    }

    init {
        isFocusable = true
        contentDescription = context.getString(R.string.seek)
    }

    fun setPlaying(isPlaying: Boolean) {
        if (isPlaying == playing) return
        playing = isPlaying
        amplitudeAnimator?.cancel()
        amplitudeAnimator = ValueAnimator.ofFloat(amplitude, if (isPlaying) 1f else 0f).apply {
            duration = 400
            addUpdateListener {
                amplitude = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun fraction(): Float {
        if (dragFraction >= 0f) return dragFraction
        if (durationMs <= 0) return 0f
        return (positionProvider().toFloat() / durationMs).coerceIn(0f, 1f)
    }

    override fun onDraw(canvas: Canvas) {
        val position = if (dragFraction >= 0f) (dragFraction * durationMs).toLong() else positionProvider()
        onPositionDrawn?.invoke(position)
        val p = fraction()

        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        if (rtl) canvas.scale(-1f, 1f, width / 2f, 0f)
        val start = inset
        val end = width - inset
        val x = start + (end - start) * p
        val cy = height / 2f

        if (x + gap < end) canvas.drawLine(x + gap, cy, end, cy, inactivePaint)
        if (x - gap > start) {
            val amp = waveHeight * amplitude
            val k = TWO_PI / wavelength
            val shift = (position * WAVES_PER_MS % 1f) * TWO_PI
            val waveEnd = x - gap
            wave.rewind()
            wave.moveTo(start, cy - amp * sin(shift))
            var px = start
            while (px < waveEnd) {
                px = min(px + step, waveEnd)
                wave.lineTo(px, cy + amp * sin((px - start) * k - shift))
            }
            canvas.drawPath(wave, activePaint)
        }
        canvas.drawLine(x, cy - handleHalf, x, cy + handleHalf, activePaint)

        if (playing && !framePosted) {
            framePosted = true
            postOnAnimationDelayed(nextFrame, FRAME_MS)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || durationMs <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragFraction = fractionAt(event.x)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                dragFraction = fractionAt(event.x)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                onSeek?.invoke(fractionAt(event.x))
                dragFraction = -1f
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragFraction = -1f
                invalidate()
            }
        }
        return true
    }

    private fun fractionAt(x: Float): Float {
        val f = ((x - inset) / (width - 2 * inset)).coerceIn(0f, 1f)
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) 1f - f else f
    }

    // Read by TalkBack as a slider; it can also set the position.

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = SeekBar::class.java.name
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, (fraction() * 100).roundToInt().toFloat(),
        )
        if (durationMs > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action == android.R.id.accessibilityActionSetProgress && arguments != null) {
            val percent = arguments.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)
            onSeek?.invoke((percent / 100f).coerceIn(0f, 1f))
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    private fun strokePaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 4 * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private companion object {
        const val TWO_PI = (2 * PI).toFloat()
        const val FRAME_MS = 33L // About 30 frames a second
        const val WAVES_PER_MS = 0.6f / 1000f
    }
}
