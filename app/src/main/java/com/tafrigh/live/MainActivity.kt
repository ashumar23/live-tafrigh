package com.tafrigh.live

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var p: Prefs
    private lateinit var col: LinearLayout
    private lateinit var header: LinearLayout
    private lateinit var startBtn: LinearLayout
    private lateinit var startIcon: android.widget.ImageView
    private lateinit var startText: TextView
    private lateinit var preview: TextView
    private lateinit var previewCard: LinearLayout
    private val statValues = mutableMapOf<String, TextView>()

    private val textColors = Ui.TEXT_COLORS
    private val bgColors = Ui.BG_COLORS

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        p = Prefs(this)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        window.decorView.setBackgroundColor(Ui.BG)
        if (Build.VERSION.SDK_INT >= 30) {
            // أيقونات الشريط فوق بيضا (فوق النيلي)
            window.insetsController?.setSystemBarsAppearance(0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        }
        @Suppress("DEPRECATION")
        window.statusBarColor = Ui.NAVY

        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(40))
        }
        val root = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(col)
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            val top = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val bottom = insets.systemWindowInsetBottom
            header.setPadding(dp(22), top + dp(18), dp(22), dp(48))
            col.setPadding(0, 0, 0, bottom + dp(40))
            insets
        }
        setContentView(root)
        build()
    }

    override fun onResume() {
        super.onResume()
        updateStartBtn()
    }

    // ================================================================== UI

    private fun build() {
        buildHeader()
        buildStats()

        // ---------- المصدر
        section("SOURCE · بيسمع من وين؟") { box ->
            box.addView(chips(listOf(
                Triple("phone", "صوت البرامج", R.drawable.ic_phone),
                Triple("mic", "الميكروفون", R.drawable.ic_mic),
            ), { p.source }) { p.source = it; refreshStats() })
            box.addView(hint("لما يسألك تشارك الشاشة اختار «الشاشة كلها». بياخد الصوت بس."))
        }

        // ---------- اللغة
        section("LANGUAGE · اللغة") { box ->
            box.addView(chips(Langs.all.map { Triple(it.id, it.label, null as Int?) }, { p.lang }) {
                p.lang = it; refreshStats()
            })
        }

        // ---------- التفريغ
        section("ENGINE · التفريغ") { box ->
            box.addView(chips(listOf(
                Triple("online", "أونلاين (أدق)", R.drawable.ic_cloud),
                Triple("offline", "محرّك التليفون", R.drawable.ic_phone),
            ), { p.engine }) { p.engine = it; refreshStats() })
            box.addView(hint("«محرّك التليفون» ما بدو مفتاح. إذا اللغة مش موجودة أوفلاين، بيستعمل Google عبر النت."))
            box.addView(space(14))
            box.addView(Ui.caps(this, "ONLINE PROVIDER"))
            box.addView(space(8))
            box.addView(chips(listOf(
                Triple("groq", "Groq · أسرع", null),
                Triple("gemini", "Gemini · أدق باللبناني", null),
            ), { p.provider }) { p.provider = it; refreshStats() })
            box.addView(space(12))
            box.addView(input("Groq API key", "فاضي = المفتاح المدمج", p.groqKeyUser) { p.groqKeyUser = it; refreshStats() })
            box.addView(space(10))
            box.addView(input("Gemini API key", "فاضي = المفتاح المدمج", p.geminiKeyUser) { p.geminiKeyUser = it; refreshStats() })
            box.addView(space(6))
            box.addView(seek("أقصى طول للمقطع", "ث", 2, 10, p.chunkSec) { p.chunkSec = it })
            box.addView(hint("هيدا مش طول الفويس: التفريغ بيضل شغّال طول ما في صوت، والرقم بس قديش بيستنى قبل ما يكتب."))
        }

        // ---------- الشكل
        section("APPEARANCE · الشكل") { box ->
            previewCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(14), dp(18), dp(16))
            }
            val ph = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            ph.addView(Ui.icon(this, R.drawable.ic_cc, Color.WHITE, 18))
            ph.addView(TextView(this).apply {
                text = "  Live"
                textSize = 12f; typeface = Ui.medium
                setTextColor(Color.argb(180, 255, 255, 255))
            })
            preview = TextView(this).apply {
                text = "هيك بيبيّن النص 👋\nThis is how captions look."
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                setPadding(0, dp(8), 0, 0)
                setLineSpacing(0f, 1.15f)
            }
            previewCard.addView(ph)
            previewCard.addView(preview)
            box.addView(previewCard)
            box.addView(space(16))
            box.addView(Ui.caps(this, "TEXT COLOR · لون الخط"))
            box.addView(space(8))
            box.addView(swatches(textColors, { p.textColor }) { p.textColor = it })
            box.addView(space(14))
            box.addView(Ui.caps(this, "BACKGROUND · لون الخلفية"))
            box.addView(space(8))
            box.addView(swatches(bgColors, { p.bgColor }) { p.bgColor = it })
            box.addView(seek("حجم الخط", "sp", 12, 34, p.textSize) { p.textSize = it })
            box.addView(seek("الشفافية", "%", 15, 100, p.opacity) { p.opacity = it })
            box.addView(seek("عدد السطور", "", 1, 10, p.lines) { p.lines = it })
            box.addView(seek("عرض النافذة", "%", 50, 100, p.widthPct) { p.widthPct = it })
            box.addView(hint("التغييرات بتنطبق فوراً. اسحب النافذة من راسها أو من الخط يلي تحت."))
        }

        refreshPreview()
        refreshStats()
    }

    private fun buildHeader() {
        header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Ui.NAVY, Ui.NAVY_2)).apply {
                cornerRadii = floatArrayOf(0f, 0f, 0f, 0f,
                    dp(32).toFloat(), dp(32).toFloat(), dp(32).toFloat(), dp(32).toFloat())
            }
            setPadding(dp(22), dp(40), dp(22), dp(48))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(Ui.caps(this, "LIVE CAPTIONS", Color.argb(170, 255, 255, 255)),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val tile = FrameLayout(this).apply {
            background = Ui.round(Ui.ACCENT, dp(10).toFloat())
            val ic = Ui.icon(context, R.drawable.ic_cc, Color.WHITE, 22)
            addView(ic, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        top.addView(tile, LinearLayout.LayoutParams(dp(40), dp(40)))
        header.addView(top)

        header.addView(TextView(this).apply {
            text = "تفريغ\nمباشر"
            textSize = 38f
            typeface = Ui.black
            setTextColor(Color.WHITE)
            setLineSpacing(0f, 0.95f)
            setPadding(0, dp(14), 0, dp(6))
        })
        header.addView(TextView(this).apply {
            text = "نافذة عايمة بتكتب أي صوت عالتليفون، مع ملخص بالعربي."
            textSize = 14f
            setTextColor(Color.argb(190, 255, 255, 255))
        })

        startIcon = Ui.icon(this, R.drawable.ic_play, Ui.ACCENT, 24)
        startText = TextView(this).apply {
            textSize = 17f; typeface = Ui.bold
            setTextColor(Ui.NAVY)
            setPadding(dp(10), 0, 0, 0)
        }
        startBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Ui.round(Color.WHITE, dp(16).toFloat())
            elevation = dp(4).toFloat()
            addView(startIcon); addView(startText)
            setOnClickListener { startFlow() }
        }
        header.addView(startBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(58)).apply { topMargin = dp(22) })

        // زر تاني: فرّغ ملف (فويس، تسجيل، فيديو)
        val fileBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = Ui.round(Color.argb(40, 255, 255, 255), dp(16).toFloat(), Color.argb(90, 255, 255, 255), dp(1))
            addView(Ui.icon(context, R.drawable.ic_wave, Color.WHITE, 20))
            addView(TextView(context).apply {
                text = "فرّغ فويس أو ملف"; textSize = 15f; typeface = Ui.bold
                setTextColor(Color.WHITE); setPadding(dp(10), 0, 0, 0)
            })
            setOnClickListener {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*", "application/ogg"))
                }
                @Suppress("DEPRECATION")
                startActivityForResult(i, 30)
            }
        }
        header.addView(fileBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(10) })
        col.addView(header)
    }

    /** 3 كروت متل لوحة الإحصائيات */
    private fun buildStats() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(16), 0)
        }
        for ((key, label, icon) in listOf(
            Triple("lang", "LANGUAGE", R.drawable.ic_globe),
            Triple("engine", "ENGINE", R.drawable.ic_cloud),
            Triple("source", "SOURCE", R.drawable.ic_wave),
        )) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.round(Ui.CARD, dp(18).toFloat())
                elevation = dp(3).toFloat()
                setPadding(dp(12), dp(12), dp(12), dp(12))
            }
            card.addView(Ui.icon(this, icon, Ui.ACCENT, 20))
            val v = TextView(this).apply {
                textSize = 16f; typeface = Ui.bold
                setTextColor(Ui.TEXT)
                setPadding(0, dp(8), 0, dp(2))
                maxLines = 1
            }
            statValues[key] = v
            card.addView(v)
            card.addView(Ui.caps(this, label))
            row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(5); marginEnd = dp(5)
            })
        }
        col.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = -dp(34)
        })
    }

    private fun refreshStats() {
        statValues["lang"]?.text = Langs.byId(p.lang).label
        statValues["engine"]?.text = when {
            p.engine == "offline" -> "التليفون"
            !p.hasOnlineKey -> "التليفون"
            p.provider == "gemini" || p.groqKey.isBlank() -> "Gemini"
            else -> "Groq"
        }
        statValues["source"]?.text = if (p.source == "phone") "البرامج" else "المايك"
    }

    // ------------------------------------------------------------------ building blocks

    private fun section(title: String, fill: (LinearLayout) -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(Ui.CARD, dp(22).toFloat())
            elevation = dp(2).toFloat()
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        card.addView(Ui.caps(this, title))
        card.addView(space(12))
        fill(card)
        col.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(16), dp(16), 0)
        })
    }

    private fun space(h: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(h))
    }

    private fun hint(t: String) = TextView(this).apply {
        text = t
        textSize = 12f
        setTextColor(Ui.MUTED)
        setPadding(0, dp(10), 0, 0)
    }

    private fun chips(opts: List<Triple<String, String, Int?>>, current: () -> String, onPick: (String) -> Unit): View {
        val flow = FlowLayout(this)
        val views = mutableListOf<Pair<String, TextView>>()
        for ((id, label, icon) in opts) {
            val c = Ui.chip(this, label, id == current(), icon)
            c.setOnClickListener {
                onPick(id)
                views.forEach { (vid, v) -> Ui.styleChip(v, vid == current()) }
            }
            views.add(id to c)
            flow.addView(c)
        }
        return flow
    }

    private fun input(label: String, help: String, v: String, onChange: (String) -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.round(Ui.BG, dp(14).toFloat(), Ui.BORDER, dp(1))
            setPadding(dp(14), dp(4), dp(14), dp(4))
        }
        box.addView(Ui.icon(this, R.drawable.ic_key, Ui.ACCENT, 20))
        val e = EditText(this).apply {
            hint = "$label  ·  $help"
            setHintTextColor(Ui.MUTED)
            setTextColor(Ui.TEXT)
            setText(v)
            textSize = 14f
            isSingleLine = true
            background = null
            textDirection = View.TEXT_DIRECTION_LTR
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(dp(10), dp(10), 0, dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { onChange(s?.toString() ?: "") }
            })
        }
        box.addView(e, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return box
    }

    /** سطر فيه اسم صغير ورقم كبير، متل "130 kg" */
    private fun seek(label: String, unit: String, min: Int, max: Int, v: Int, onChange: (Int) -> Unit): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        top.addView(TextView(this).apply {
            text = label; textSize = 14f; typeface = Ui.medium
            setTextColor(Ui.TEXT)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val num = TextView(this).apply {
            textSize = 22f; typeface = Ui.bold
            setTextColor(Ui.NAVY)
        }
        val u = TextView(this).apply {
            text = " $unit"; textSize = 12f
            setTextColor(Ui.MUTED)
        }
        top.addView(num); top.addView(u)
        fun show(x: Int) { num.text = "$x" }
        show(v)
        val sb = SeekBar(this).apply {
            this.max = max - min
            progress = (v - min).coerceIn(0, max - min)
            progressTintList = ColorStateList.valueOf(Ui.ACCENT)
            thumbTintList = ColorStateList.valueOf(Ui.ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(Ui.ACCENT_SOFT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, prog: Int, fromUser: Boolean) {
                    val x = prog + min
                    show(x)
                    if (fromUser) { onChange(x); refreshPreview() }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        wrap.addView(top)
        wrap.addView(sb, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
        return wrap
    }

    private fun swatches(colors: List<Int>, current: () -> Int, onPick: (Int) -> Unit): View {
        val flow = FlowLayout(this)
        val views = mutableListOf<View>()
        fun paint() {
            views.forEachIndexed { i, v ->
                val sel = colors[i] == current()
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colors[i])
                    setStroke(if (sel) dp(4) else dp(1), if (sel) Ui.ACCENT else Ui.BORDER)
                }
            }
        }
        colors.forEach { c ->
            val v = View(this)
            v.layoutParams = android.view.ViewGroup.LayoutParams(dp(38), dp(38))
            v.setOnClickListener { onPick(c); paint(); refreshPreview() }
            flow.addView(v)
            views.add(v)
        }
        paint()
        return flow
    }

    private fun refreshPreview() {
        if (!::preview.isInitialized) return
        val a = p.opacity * 255 / 100
        previewCard.background = Ui.round(
            Color.argb(a, Color.red(p.bgColor), Color.green(p.bgColor), Color.blue(p.bgColor)),
            dp(22).toFloat(), Ui.BORDER, dp(1))
        preview.setTextColor(p.textColor)
        preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, p.textSize.toFloat())
    }

    private fun updateStartBtn() {
        if (!::startBtn.isInitialized) return
        if (CaptionService.running) {
            startText.text = "وقّف التفريغ"
            startText.setTextColor(Color.WHITE)
            startIcon.setImageResource(R.drawable.ic_stop)
            startIcon.imageTintList = ColorStateList.valueOf(Color.WHITE)
            startBtn.background = Ui.round(Ui.ACCENT, dp(16).toFloat())
        } else {
            startText.text = "شغّل التفريغ المباشر"
            startText.setTextColor(Ui.NAVY)
            startIcon.setImageResource(R.drawable.ic_play)
            startIcon.imageTintList = ColorStateList.valueOf(Ui.ACCENT)
            startBtn.background = Ui.round(Color.WHITE, dp(16).toFloat())
        }
    }

    // ================================================================== start / stop

    private fun startFlow() {
        if (CaptionService.running) {
            stopService(Intent(this, CaptionService::class.java))
            startBtn.postDelayed({ updateStartBtn() }, 300)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "اسمح لـ «تفريغ مباشر» يبيّن فوق البرامج التانية، وارجع كبوس شغّل", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val need = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 10)
            return
        }
        if (p.source == "phone") {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), 20)
        } else {
            launch(null, 0)
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startFlow()
        } else {
            Toast.makeText(this, "بدو إذن الصوت ليقدر يسمع", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 30 && resultCode == RESULT_OK && data?.data != null) {
            startActivity(Intent(this, ShareActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(data.data, contentResolver.getType(data.data!!) ?: "audio/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            return
        }
        if (requestCode == 20) {
            if (resultCode == RESULT_OK && data != null) launch(data, resultCode)
            else Toast.makeText(this, "لازم توافق ليقدر يسمع صوت البرامج", Toast.LENGTH_LONG).show()
        }
    }

    private fun launch(data: Intent?, code: Int) {
        val i = Intent(this, CaptionService::class.java)
        if (data != null) {
            i.putExtra(CaptionService.EXTRA_DATA, data)
            i.putExtra(CaptionService.EXTRA_CODE, code)
        }
        startForegroundService(i)
        startBtn.postDelayed({ updateStartBtn(); moveTaskToBack(true) }, 400)
    }
}
