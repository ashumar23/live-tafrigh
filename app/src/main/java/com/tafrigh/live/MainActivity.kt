package com.tafrigh.live

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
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
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var p: Prefs
    private lateinit var startBtn: Button
    private lateinit var preview: TextView
    private lateinit var col: LinearLayout

    private val textColors = listOf(
        Color.WHITE, Color.BLACK, Color.parseColor("#FFEB3B"), Color.parseColor("#80FFAB"),
        Color.parseColor("#4DD0E1"), Color.parseColor("#FF8A80"), Color.parseColor("#B388FF"),
    )
    private val bgColors = listOf(
        Color.BLACK, Color.parseColor("#1E1E2A"), Color.parseColor("#0D3B66"),
        Color.parseColor("#1B4332"), Color.parseColor("#4A1942"), Color.parseColor("#E3E4EA"), Color.WHITE,
    )

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        p = Prefs(this)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL

        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(40))
        }
        val root = ScrollView(this).apply {
            fitsSystemWindows = true
            addView(col)
        }
        setContentView(root)
        build()
    }

    override fun onResume() {
        super.onResume()
        updateStartBtn()
    }

    // ------------------------------------------------------------------ UI

    private fun build() {
        col.addView(TextView(this).apply {
            text = "تفريغ مباشر"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "نافذة عايمة بتسمع أي صوت عالتليفون (ريلز، يوتيوب، فيديوهات…) وبتكتبو مباشرة، مع ملخص بالعربي."
            setPadding(0, dp(4), 0, dp(14))
        })

        startBtn = Button(this).apply {
            textSize = 18f
            setOnClickListener { startFlow() }
        }
        col.addView(startBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(60)))

        // ---------- المصدر
        title("بيسمع من وين؟")
        radios(listOf("phone" to "صوت البرامج (ريلز، يوتيوب…)", "mic" to "الميكروفون (حكي حواليك)"),
            p.source) { p.source = it }
        hint("لما يسألك تشارك الشاشة اختار «الشاشة كلها». الأبليكيشن بياخد الصوت بس، ما بيصوّر الشاشة.")

        // ---------- اللغة
        title("اللغة")
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            Langs.all.map { it.label })
        spinner.setSelection(Langs.all.indexOfFirst { it.id == p.lang }.coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                p.lang = Langs.all[pos].id
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        col.addView(spinner)
        hint("«تلقائي» بيكتشف اللغة لحالو. فيك تغيّرها كمان من النافذة العايمة 🌐")

        // ---------- المحرّك
        title("التفريغ")
        radios(listOf("online" to "أونلاين (أدق)", "offline" to "أوفلاين على التليفون (Android 13+)"),
            p.engine) { p.engine = it }
        hint("إذا ما في نت، بيتحوّل لحالو أوفلاين. الأوفلاين بيستعمل محرّك التليفون نفسو، وأول مرة بينزّل اللغة.")

        title("مزوّد الأونلاين")
        radios(listOf("groq" to "Groq: أسرع (مباشر أكتر)", "gemini" to "Gemini: أدق باللبناني، أبطأ شوي"),
            p.provider) { p.provider = it }
        input("Groq API key (مجاني: console.groq.com/keys)", p.groqKey, true) { p.groqKey = it }
        input("Gemini API key (مجاني: aistudio.google.com/apikey)", p.geminiKey, true) { p.geminiKey = it }
        hint("الملخص بيستعمل Gemini إذا في مفتاحو، وإلا بيستعمل Groq.")

        seek("طول المقطع الأقصى (ثواني)", 2, 10, p.chunkSec) { p.chunkSec = it }
        hint("رقم أصغر يعني الكتابة بتطلع أسرع، بس الدقة أقل شوي.")

        // ---------- الشكل
        title("الشكل")
        preview = TextView(this).apply {
            text = "هيك بيبيّن النص 👋\nThis is how captions look."
            setPadding(dp(16), dp(12), dp(16), dp(12))
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        col.addView(preview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        label("لون الخط")
        swatches(textColors, { p.textColor }) { p.textColor = it }
        label("لون الخلفية")
        swatches(bgColors, { p.bgColor }) { p.bgColor = it }
        seek("حجم الخط", 12, 34, p.textSize) { p.textSize = it }
        seek("الشفافية %", 15, 100, p.opacity) { p.opacity = it }
        seek("عدد السطور", 1, 10, p.lines) { p.lines = it }
        seek("عرض النافذة %", 50, 100, p.widthPct) { p.widthPct = it }
        hint("كل التغييرات بتنطبق فوراً حتى لو النافذة شغّالة. فيك تسحب النافذة من راسها أو من الخط يلي تحت.")

        refreshPreview()
    }

    private fun title(t: String) = col.addView(TextView(this).apply {
        text = t
        textSize = 17f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(22), 0, dp(6))
    })

    private fun label(t: String) = col.addView(TextView(this).apply {
        text = t
        setPadding(0, dp(8), 0, dp(4))
    })

    private fun hint(t: String) = col.addView(TextView(this).apply {
        text = t
        textSize = 12f
        alpha = 0.7f
        setPadding(0, dp(2), 0, dp(4))
    })

    private fun radios(opts: List<Pair<String, String>>, sel: String, onPick: (String) -> Unit) {
        val g = RadioGroup(this)
        opts.forEach { (id, lbl) ->
            val rb = RadioButton(this).apply {
                text = lbl
                this.id = View.generateViewId()
                tag = id
            }
            g.addView(rb)
            if (id == sel) g.check(rb.id)
        }
        g.setOnCheckedChangeListener { group, checkedId ->
            group.findViewById<RadioButton>(checkedId)?.let { onPick(it.tag as String) }
        }
        col.addView(g)
    }

    private fun input(h: String, v: String, secret: Boolean, onChange: (String) -> Unit) {
        val e = EditText(this).apply {
            hint = h
            setText(v)
            textSize = 14f
            isSingleLine = true
            textDirection = View.TEXT_DIRECTION_LTR
            inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                        else InputType.TYPE_CLASS_TEXT
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { onChange(s?.toString() ?: "") }
            })
        }
        col.addView(e)
    }

    private fun seek(lbl: String, min: Int, max: Int, v: Int, onChange: (Int) -> Unit) {
        val t = TextView(this).apply { setPadding(0, dp(10), 0, 0) }
        fun show(x: Int) { t.text = "$lbl: $x" }
        show(v)
        val sb = SeekBar(this).apply {
            this.max = max - min
            progress = (v - min).coerceIn(0, max - min)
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
        col.addView(t)
        col.addView(sb)
    }

    private fun swatches(colors: List<Int>, current: () -> Int, onPick: (Int) -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val views = mutableListOf<View>()
        fun paint() {
            views.forEachIndexed { i, v ->
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colors[i])
                    setStroke(if (colors[i] == current()) dp(4) else dp(1),
                        if (colors[i] == current()) Color.parseColor("#2196F3") else Color.GRAY)
                }
            }
        }
        colors.forEach { c ->
            val v = View(this)
            v.setOnClickListener { onPick(c); paint(); refreshPreview() }
            row.addView(v, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })
            views.add(v)
        }
        paint()
        col.addView(HorizontalScrollView(this).apply { addView(row) })
    }

    private fun refreshPreview() {
        if (!::preview.isInitialized) return
        val a = p.opacity * 255 / 100
        preview.background = GradientDrawable().apply {
            setColor(Color.argb(a, Color.red(p.bgColor), Color.green(p.bgColor), Color.blue(p.bgColor)))
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), Color.GRAY)
        }
        preview.setTextColor(p.textColor)
        preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, p.textSize.toFloat())
    }

    private fun updateStartBtn() {
        startBtn.text = if (CaptionService.running) "⏹  وقّف التفريغ" else "▶  شغّل التفريغ المباشر"
    }

    // ------------------------------------------------------------------ start / stop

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
        updateStartBtn()
        // رجّعك عالشي يلي كنت فاتحو
        startBtn.postDelayed({ updateStartBtn(); moveTaskToBack(true) }, 400)
    }
}
