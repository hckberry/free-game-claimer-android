package com.fgc.steamclaimer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView

/** Tiny hand-rolled UI kit: ink on cool paper, status colour only where it means something. */
object Theme {
    val PAPER = 0xFFF1F3F6.toInt()
    val INK = 0xFF12161D.toInt()
    val MUTED = 0xFF646B78.toInt()
    val LINE = 0xFFD6DAE1.toInt()
    val OK = 0xFF17803D.toInt()
    val WARN = 0xFFB45309.toInt()
    val IDLE = 0xFF9AA1AD.toInt()
    val TRACK_OFF = 0xFFC3C8D1.toInt()

    val HEADLINE: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.rect(fill: Int, radiusDp: Int, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radiusDp).toFloat()
    if (stroke != 0) setStroke(dp(1), stroke)
}

fun Context.withRipple(base: Drawable, radiusDp: Int, tint: Int = 0x22000000): Drawable =
    RippleDrawable(ColorStateList.valueOf(tint), base, rect(Color.WHITE, radiusDp))

fun Context.button(label: String, filled: Boolean, heightDp: Int = 52, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label
    gravity = Gravity.CENTER
    textSize = 16f
    typeface = Theme.MEDIUM
    minHeight = dp(heightDp)
    setPadding(dp(20), 0, dp(20), 0)
    if (filled) {
        setTextColor(Color.WHITE)
        background = withRipple(rect(Theme.INK, 14), 14, 0x33FFFFFF)
    } else {
        setTextColor(Theme.INK)
        background = withRipple(rect(Color.TRANSPARENT, 14, Theme.LINE), 14)
    }
    setOnClickListener { onClick() }
}

/** Plain two-state switch. Drawn by hand: no animation, no theme tinting surprises. */
class Toggle(c: Context) : View(c) {
    var checked = false
        set(v) { field = v; invalidate() }
    var onChange: ((Boolean) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = c.resources.displayMetrics.density

    init { setOnClickListener { checked = !checked; onChange?.invoke(checked) } }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((50 * d).toInt(), (30 * d).toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.color = if (checked) Theme.INK else Theme.TRACK_OFF
        c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
        p.color = Color.WHITE
        c.drawCircle(if (checked) w - h / 2 else h / 2, h / 2, h / 2 - 3 * d, p)
    }
}
