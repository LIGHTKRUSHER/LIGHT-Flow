package com.lightkrusher.flow

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.color(id: Int): Int = ContextCompat.getColor(this, id)

fun withAlpha(color: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
}

fun shapeBg(
    ctx: Context,
    color: Int,
    radiusDp: Int,
    strokeColor: Int? = null,
    strokeDp: Int = 1
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = ctx.dp(radiusDp).toFloat()
    setColor(color)
    if (strokeColor != null) setStroke(ctx.dp(strokeDp).coerceAtLeast(1), strokeColor)
}

fun gradientBg(
    ctx: Context,
    colors: IntArray,
    radiusDp: Int,
    orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR,
    strokeColor: Int? = null,
    strokeDp: Int = 1
): GradientDrawable = GradientDrawable(orientation, colors).apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = ctx.dp(radiusDp).toFloat()
    if (strokeColor != null) setStroke(ctx.dp(strokeDp).coerceAtLeast(1), strokeColor)
}

fun ripple(content: Drawable, rippleColor: Int = Color.argb(70, 255, 255, 255)): RippleDrawable {
    val mask = content.constantState?.newDrawable()?.mutate()
    return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
}

fun Context.makeText(
    text: String,
    sizeSp: Float,
    color: Int,
    bold: Boolean = false,
    medium: Boolean = false
): TextView = TextView(this).apply {
    this.text = L.tr(text)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    typeface = when {
        bold -> Typeface.create("sans-serif", Typeface.BOLD)
        medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else -> Typeface.create("sans-serif", Typeface.NORMAL)
    }
    includeFontPadding = false
    setLineSpacing(0f, 1.16f)
    gravity = Gravity.START
}

fun Context.chipView(label: String, selected: Boolean, onClick: () -> Unit): TextView {
    val ctx = this
    return TextView(ctx).apply {
        text = L.tr(label)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTextColor(if (selected) ctx.color(R.color.flow_ink) else ctx.color(R.color.flow_text_dim))
        typeface = Typeface.create("sans-serif", if (selected) Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding = false
        gravity = Gravity.CENTER
        setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(8))
        background = if (selected) {
            ripple(
                gradientBg(
                    ctx,
                    intArrayOf(ctx.color(R.color.flow_cyan), ctx.color(R.color.flow_blue)),
                    50
                ),
                withAlpha(ctx.color(R.color.flow_ink), 0.2f)
            )
        } else {
            ripple(shapeBg(ctx, ctx.color(R.color.flow_cell), 50, ctx.color(R.color.flow_border), 1))
        }
        setOnClickListener { onClick() }
    }
}

fun Context.styledSwitch(checked: Boolean): SwitchCompat = SwitchCompat(this).apply {
    isChecked = checked
    thumbTintList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(color(R.color.flow_cyan), Color.parseColor("#7C8CA6"))
    )
    trackTintList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(withAlpha(color(R.color.flow_cyan), 0.45f), Color.parseColor("#1E2C46"))
    )
}
