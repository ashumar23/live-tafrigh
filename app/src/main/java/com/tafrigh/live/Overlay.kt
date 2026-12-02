package com.tafrigh.live

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.content.res.ColorStateList
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

interface OverlayActions {
    fun onLangPicked(id: String)
    fun onSummary()
    fun onPauseToggle(): Boolean   // بيرجّع true إذا صار موقّف
    fun onClose()
    fun onOpenSettings()
}

/** النافذة العايمة يلي بتبيّن فوق كل البرامج (متل Live Captions) */
class Overlay(private val ctx: Context, private val p: Prefs, private val actions: OverlayActions) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val screenW = ctx.resources.displayMetrics.widthPixels
    private val screenH = ctx.resources.displayMetrics.heightPixels

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private lateinit var card: LinearLayout
    private lateinit var bubble: ImageView
    private lateinit var langChip: TextView
    private lateinit var detected: TextView
    private lateinit var providerChip: TextView
    private lateinit var closeBtn: ImageView
    private lateinit var statusRow: LinearLayout
    private lateinit var langRow: HorizontalScrollView
    private lateinit var scroll: ScrollView
    private lateinit var captionView: TextView
    private lateinit var summaryBtn: ImageView
    private lateinit var pauseBtn: ImageView
    private val headerButtons = mutableListOf<ImageView>()
    private val langChips = mutableListOf<TextView>()
    private lateinit var handleBar: View
    private lateinit var styleRow: LinearLayout
    private val styleTexts = mutableListOf<TextView>()
    private val swatchViews = mutableListOf<Triple<View, Int, Boolean>>()  // view, color, isText

    private var attached: View? = null
    private var summaryMode = false
    private var lastFinal = ""
    private var lastPartial = ""

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    // ------------------------------------------------------------------ build

    fun show() {
        buildViews()
        params.x = if (p.posX >= 0) p.posX else (screenW - cardWidth()) / 2
        params.y = if (p.posY >= 0) p.posY else (screenH * 0.55).toInt()
        attach(card, cardWidth())
        applyStyle()
    }

    private fun cardWidth() = screenW * p.widthPct.coerceIn(40, 100) / 100

    private fun headerButton(res: Int, onClick: () -> Unit) = ImageView(ctx).apply {
        setImageResource(res)
        setPadding(dp(7), dp(7), dp(7), dp(7))
        layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
        setOnClickListener { onClick() }
        headerButtons.add(this)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildViews() {
        // ---------- الراس
        langChip = TextView(ctx).apply {
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(12), dp(6))
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_globe, 0, 0, 0)
            compoundDrawablePadding = dp(6)
            setOnClickListener {
                langRow.visibility = if (langRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        detected = TextView(ctx).apply {
            textSize = 11f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(4), dp(4), dp(4), 0)
        }
        langChip.maxLines = 1
        val spacer = View(ctx)
        summaryBtn = headerButton(R.drawable.ic_sparkle) { actions.onSummary() }
        pauseBtn = headerButton(R.drawable.ic_pause) {
            val paused = actions.onPauseToggle()
            pauseBtn.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        }
        val minBtn = headerButton(R.drawable.ic_minimize) { minimize() }
        val setBtn = headerButton(R.drawable.ic_tune) { actions.onOpenSettings() }
        val paletteBtn = headerButton(R.drawable.ic_palette) {
            styleRow.visibility = if (styleRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            langRow.visibility = View.GONE
        }
        // زر الخروج: دايرة حمرا واضحة، بيسكّر النافذة وبيوقّف كل شي
        closeBtn = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_power)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#E5484D")) }
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(4) }
            contentDescription = "خروج"
            setOnClickListener { actions.onClose() }
        }

        // اختيار Groq أو Gemini بكبسة
        providerChip = TextView(ctx).apply {
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10), dp(3), dp(10), dp(3))
            setOnClickListener {
                p.provider = if (p.provider == "gemini") "groq" else "gemini"
                applyStyle()
            }
        }
        statusRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
            addView(providerChip)
            addView(detected, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(langChip)
            addView(spacer, LinearLayout.LayoutParams(0, dp(30), 1f))
            addView(summaryBtn); addView(paletteBtn); addView(pauseBtn); addView(minBtn); addView(setBtn); addView(closeBtn)
        }
        header.setOnTouchListener(dragListener(null))
        spacer.setOnTouchListener(dragListener(null))
        detected.setOnTouchListener(dragListener(null))

        // ---------- اختيار اللغة
        val chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for (l in Langs.all) {
            val c = TextView(ctx).apply {
                text = l.label
                textSize = 13f
                setPadding(dp(12), dp(6), dp(12), dp(6))
                tag = l.id
                setOnClickListener {
                    actions.onLangPicked(l.id)
                    langRow.visibility = View.GONE
                    applyStyle()
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(6)
            chips.addView(c, lp)
            langChips.add(c)
        }
        langRow = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            setPadding(0, dp(6), 0, dp(2))
            addView(chips)
        }

        buildStyleRow()

        // ---------- النص
        captionView = TextView(ctx).apply {
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setLineSpacing(0f, 1.15f)
            text = "عم يسمع…"
        }
        scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(captionView)
        }

        // ---------- مقبض السحب تحت (متل سامسونغ)
        handleBar = View(ctx)
        val handleWrap = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(2))
            addView(handleBar, LinearLayout.LayoutParams(dp(44), dp(4)))
            setOnTouchListener(dragListener(null))
        }

        card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(header, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(statusRow)
            addView(langRow)
            addView(styleRow)
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(80)))
            addView(handleWrap, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        // ---------- الفقاعة الصغيرة لما تصغّر
        bubble = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_cc)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        bubble.setOnTouchListener(dragListener { expand() })
    }

    /** لوحة الألوان السريعة جوّا النافذة */
    private fun buildStyleRow() {
        styleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, dp(4))
        }
        fun swRow(label: String, colors: List<Int>, isText: Boolean) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
            }
            val t = TextView(ctx).apply { text = label; textSize = 11f; setPadding(0, 0, dp(8), 0) }
            styleTexts.add(t)
            row.addView(t, LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.WRAP_CONTENT))
            for (c in colors) {
                val v = View(ctx)
                v.setOnClickListener {
                    if (isText) p.textColor = c else p.bgColor = c
                }
                row.addView(v, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(7) })
                swatchViews.add(Triple(v, c, isText))
            }
            styleRow.addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false; addView(row)
            })
        }
        swRow("الخط", Ui.TEXT_COLORS, true)
        swRow("الخلفية", Ui.BG_COLORS, false)

        val ctrl = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        fun btn(label: String, onClick: () -> Unit) = TextView(ctx).apply {
            text = label; textSize = 13f; setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { onClick() }
            styleTexts.add(this)
        }
        ctrl.addView(btn("A−") { p.textSize = (p.textSize - 2).coerceAtLeast(12) })
        ctrl.addView(btn("A+") { p.textSize = (p.textSize + 2).coerceAtMost(40) })
        ctrl.addView(btn("◐−") { p.opacity = (p.opacity - 10).coerceAtLeast(15) })
        ctrl.addView(btn("◐+") { p.opacity = (p.opacity + 10).coerceAtMost(100) })
        ctrl.addView(btn("↕−") { p.lines = (p.lines - 1).coerceAtLeast(1) })
        ctrl.addView(btn("↕+") { p.lines = (p.lines + 1).coerceAtMost(12) })
        ctrl.addView(btn("↔−") { p.widthPct = (p.widthPct - 8).coerceAtLeast(40) })
        ctrl.addView(btn("↔+") { p.widthPct = (p.widthPct + 8).coerceAtMost(100) })
        styleRow.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false; addView(ctrl)
        })
    }

    // ------------------------------------------------------------------ style

    fun applyStyle() {
        if (!::card.isInitialized) return
        val alpha = (p.opacity.coerceIn(15, 100) * 255 / 100)
        val bg = Color.argb(alpha, Color.red(p.bgColor), Color.green(p.bgColor), Color.blue(p.bgColor))
        val fg = p.textColor
        val dim = Color.argb(150, Color.red(fg), Color.green(fg), Color.blue(fg))

        card.background = GradientDrawable().apply {
            setColor(bg); cornerRadius = dp(22).toFloat()
        }
        bubble.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(bg)
            setStroke(dp(2), dim)
        }
        bubble.imageTintList = ColorStateList.valueOf(fg)

        captionView.setTextColor(fg)
        captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, p.textSize.toFloat())
        headerButtons.forEach { it.imageTintList = ColorStateList.valueOf(fg) }
        detected.setTextColor(dim)
        providerChip.text = if (p.provider == "gemini") "Gemini ⇄" else "Groq ⇄"
        providerChip.setTextColor(fg)
        providerChip.background = GradientDrawable().apply {
            setColor(Color.argb(60, Color.red(fg), Color.green(fg), Color.blue(fg))); cornerRadius = dp(10).toFloat()
        }
        handleBar.background = GradientDrawable().apply {
            setColor(dim); cornerRadius = dp(2).toFloat()
        }

        val chipBg = Color.argb(60, Color.red(fg), Color.green(fg), Color.blue(fg))
        langChip.text = Langs.byId(p.lang).label
        langChip.setTextColor(fg)
        langChip.compoundDrawableTintList = ColorStateList.valueOf(fg)
        langChip.background = GradientDrawable().apply { setColor(chipBg); cornerRadius = dp(14).toFloat() }
        for (c in langChips) {
            val selected = c.tag == p.lang
            c.setTextColor(fg)
            c.background = GradientDrawable().apply {
                setColor(if (selected) Color.argb(120, Color.red(fg), Color.green(fg), Color.blue(fg)) else chipBg)
                cornerRadius = dp(14).toFloat()
            }
        }

        styleTexts.forEach { t ->
            t.setTextColor(fg)
            if (t.text.length <= 2) t.background = GradientDrawable().apply { setColor(chipBg); cornerRadius = dp(10).toFloat() }
        }
        for ((v, c, isText) in swatchViews) {
            val sel = if (isText) c == p.textColor else c == p.bgColor
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(c)
                setStroke(if (sel) dp(3) else dp(1), if (sel) Ui.ACCENT else dim)
            }
        }

        updateScrollHeight()
        if (attached === card) {
            params.width = cardWidth()
            try { wm.updateViewLayout(card, params) } catch (_: Exception) {}
        }
    }

    private fun updateScrollHeight() {
        val lines = if (summaryMode) (p.lines * 2).coerceAtLeast(8) else p.lines.coerceIn(1, 12)
        val h = captionView.lineHeight * lines + captionView.paddingTop + captionView.paddingBottom
        val lp = scroll.layoutParams
        lp.height = h
        scroll.layoutParams = lp
    }

    // ------------------------------------------------------------------ content

    fun setCaption(finalText: String, partial: String) {
        lastFinal = finalText; lastPartial = partial
        if (summaryMode) return
        renderCaption()
    }

    private fun renderCaption() {
        val sb = SpannableStringBuilder(lastFinal.ifEmpty { if (lastPartial.isEmpty()) "عم يسمع…" else "" })
        if (lastPartial.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append("\n")
            val start = sb.length
            sb.append(lastPartial)
            val fg = p.textColor
            sb.setSpan(ForegroundColorSpan(Color.argb(170, Color.red(fg), Color.green(fg), Color.blue(fg))),
                start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        captionView.text = sb
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    fun setDetected(text: String) {
        detected.text = text
    }

    fun showSummary(text: String) {
        summaryMode = true
        summaryBtn.setImageResource(R.drawable.ic_close)
        summaryBtn.setOnClickListener { hideSummary() }
        captionView.text = "الملخص\n\n$text"
        updateScrollHeight()
        scroll.post { scroll.scrollTo(0, 0) }
        if (attached !== card) expand()
    }

    private fun hideSummary() {
        summaryMode = false
        summaryBtn.setImageResource(R.drawable.ic_sparkle)
        summaryBtn.setOnClickListener { actions.onSummary() }
        updateScrollHeight()
        renderCaption()
    }

    // ------------------------------------------------------------------ window

    private fun attach(v: View, width: Int) {
        attached?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        params.width = width
        wm.addView(v, params)
        attached = v
    }

    private fun minimize() = attach(bubble, dp(56)).also { params.height = WindowManager.LayoutParams.WRAP_CONTENT }

    private fun expand() {
        attach(card, cardWidth())
        applyStyle()
    }

    fun remove() {
        attached?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        attached = null
    }

    private fun dragListener(onTap: (() -> Unit)?): View.OnTouchListener {
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        return View.OnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = params.x; sy = params.y; tx = e.rawX; ty = e.rawY; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - tx; val dy = e.rawY - ty
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved) {
                        params.x = (sx + dx).toInt()
                        params.y = (sy + dy).toInt().coerceAtLeast(0)
                        attached?.let { try { wm.updateViewLayout(it, params) } catch (_: Exception) {} }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onTap?.invoke()
                    else { p.posX = params.x; p.posY = params.y }
                }
            }
            true
        }
    }
}
