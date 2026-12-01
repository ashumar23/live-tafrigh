package com.tafrigh.live

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

/** الألوان والأشكال (ستايل نيلي/أزرق متل التصميم) */
object Ui {
    val NAVY = Color.parseColor("#1F2670")
    val NAVY_2 = Color.parseColor("#3442B8")
    val ACCENT = Color.parseColor("#4B5CF0")
    val ACCENT_SOFT = Color.parseColor("#E6E9FF")
    val BG = Color.parseColor("#F3F4F9")
    val CARD = Color.WHITE
    val TEXT = Color.parseColor("#141A3C")
    val MUTED = Color.parseColor("#8A8FA8")
    val BORDER = Color.parseColor("#E6E8F0")

    val TEXT_COLORS = listOf(
        Color.WHITE, Color.parseColor("#141A3C"), Color.parseColor("#FFE066"), Color.parseColor("#80FFAB"),
        Color.parseColor("#7DD3FC"), Color.parseColor("#FF8A80"), Color.parseColor("#C4B5FD"),
        Color.parseColor("#FDBA74"), Color.parseColor("#4B5CF0"),
    )
    val BG_COLORS = listOf(
        Color.parseColor("#1F2670"), Color.parseColor("#0F1238"), Color.parseColor("#4B5CF0"),
        Color.BLACK, Color.parseColor("#1B4332"), Color.parseColor("#4A1942"),
        Color.parseColor("#7F1D1D"), Color.parseColor("#E6E9FF"), Color.WHITE,
    )

    val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    val black: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun dp(ctx: Context, v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    fun round(color: Int, radiusPx: Float, stroke: Int = 0, strokeW: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radiusPx
        if (strokeW > 0) setStroke(strokeW, stroke)
    }

    fun icon(ctx: Context, res: Int, color: Int, sizeDp: Int = 22) = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = ViewGroup.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
    }

    /** تسمية صغيرة رمادية متل "MUSCLES INVOLVED" */
    fun caps(ctx: Context, t: String, color: Int = MUTED) = TextView(ctx).apply {
        text = t
        textSize = 11f
        letterSpacing = 0.08f
        typeface = medium
        setTextColor(color)
    }

    fun chip(ctx: Context, t: String, selected: Boolean, iconRes: Int? = null) = TextView(ctx).apply {
        text = t
        textSize = 14f
        typeface = medium
        gravity = Gravity.CENTER
        setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10))
        styleChip(this, selected)
        if (iconRes != null) {
            setCompoundDrawablesRelativeWithIntrinsicBounds(iconRes, 0, 0, 0)
            compoundDrawablePadding = dp(ctx, 6)
        }
    }

    fun styleChip(v: TextView, selected: Boolean) {
        val fg = if (selected) Color.WHITE else ACCENT
        v.setTextColor(fg)
        v.compoundDrawableTintList = ColorStateList.valueOf(fg)
        v.background = round(if (selected) ACCENT else ACCENT_SOFT, dp(v.context, 12).toFloat())
    }
}

/** بيرصّ العناصر جنب بعض وبينزل سطر لما يخلص العرض */
class FlowLayout(ctx: Context) : ViewGroup(ctx) {
    private val gap = Ui.dp(ctx, 8)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = View.MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == View.GONE) continue
            c.measure(View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            x += c.measuredWidth + gap
            rowH = maxOf(rowH, c.measuredHeight)
        }
        setMeasuredDimension(View.MeasureSpec.getSize(widthMeasureSpec), y + rowH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == View.GONE) continue
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            val left = if (rtl) (r - l - paddingRight - x - c.measuredWidth) else (paddingLeft + x)
            c.layout(left, paddingTop + y, left + c.measuredWidth, paddingTop + y + c.measuredHeight)
            x += c.measuredWidth + gap
            rowH = maxOf(rowH, c.measuredHeight)
        }
    }
}
