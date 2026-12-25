package com.dragony.bitkibakimi.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.dragony.bitkibakimi.R

/**
 * A slim progress ring with optional centered text (e.g. "3" over "days"), drawn over a faint
 * track. Size comes from layout params; the stroke scales with the size.
 */
class BitkiCareRing @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    private var shown = 0f
    private var target = 0f
    private var anim: ValueAnimator? = null

    /** Ring color (default the theme accent). */
    var color: Int = context.bitkiColor(R.attr.bitki_accent, Color.GREEN)
        set(v) { field = v; invalidate() }

    /** Big text in the middle ("3", "✓", ""). */
    var centerText: String = ""
        set(v) { field = v; invalidate() }

    /** Small text under it ("days"), "" for none. */
    var subText: String = ""
        set(v) { field = v; invalidate() }

    init {
        big.typeface = context.bitkiFont(R.font.inter_semibold)
        small.typeface = context.bitkiFont(R.font.inter_medium)
    }

    /** 0..1. Animates from the current value unless [animate] is false. */
    fun setProgress(value: Float, animate: Boolean = true) {
        target = value.coerceIn(0f, 1f)
        anim?.cancel()
        if (!animate || !isAttachedToWindow) {
            shown = target
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(shown, target).apply {
            duration = 650
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom).toFloat()
        if (size <= 0f) return
        val stroke = (size * 0.09f).coerceAtLeast(context.bitkiDpf(3f))
        val cx = paddingLeft + (width - paddingLeft - paddingRight) / 2f
        val cy = paddingTop + (height - paddingTop - paddingBottom) / 2f
        val r = size / 2f - stroke / 2f
        rect.set(cx - r, cy - r, cx + r, cy + r)

        track.strokeWidth = stroke
        track.color = context.bitkiColor(R.attr.bitki_trackFill, 0x22000000)
        canvas.drawArc(rect, 0f, 360f, false, track)

        arc.strokeWidth = stroke
        arc.color = color
        if (shown > 0.001f) canvas.drawArc(rect, -90f, 360f * shown, false, arc)

        val textColor = context.bitkiColor(R.attr.bitki_textPrimary, Color.BLACK)
        if (centerText.isNotEmpty()) {
            big.color = textColor
            big.textSize = size * (if (subText.isEmpty()) 0.34f else 0.30f)
            val bigY = if (subText.isEmpty()) cy - (big.descent() + big.ascent()) / 2f else cy + big.textSize * 0.18f
            canvas.drawText(centerText, cx, bigY, big)
            if (subText.isNotEmpty()) {
                small.color = context.bitkiColor(R.attr.bitki_textMuted, Color.GRAY)
                small.textSize = size * 0.13f
                canvas.drawText(subText, cx, bigY + small.textSize * 1.35f, small)
            }
        }
    }
}
