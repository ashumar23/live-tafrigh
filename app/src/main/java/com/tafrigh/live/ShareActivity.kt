package com.tafrigh.live

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * لما تعمل Share لفويس (واتساب، تلغرام…) أو تختار ملف من التطبيق:
 * بيطلع popup فوق المحادثة، بيفرّغ الملف كلو، وفيك تاخد ملخص.
 */
class ShareActivity : Activity() {

    private lateinit var p: Prefs
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var body: TextView
    private lateinit var summaryBox: TextView
    private lateinit var langChip: TextView
    private lateinit var langFlow: FlowLayout
    private val texts = mutableListOf<String>()
    private var uris: List<Uri> = emptyList()
    private var busy = false

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        p = Prefs(this)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        buildUi()
        uris = readUris(intent)
        if (uris.isEmpty()) { status.text = "ما وصل أي ملف صوتي."; progress.visibility = View.GONE }
        else run()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val u = readUris(intent)
        if (u.isNotEmpty() && !busy) { uris = u; texts.clear(); summaryBox.visibility = View.GONE; run() }
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(120, 0, 0, 0))
            setOnClickListener { finish() }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(Ui.CARD, dp(26).toFloat())
            elevation = dp(8).toFloat()
            isClickable = true   // الكبس جوّا الكرت ما بيسكّر
        }

        // ---------- الراس النيلي
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(16), dp(12), dp(16))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.NAVY, Ui.NAVY_2)).apply {
                cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f)
            }
        }
        val tile = FrameLayout(this).apply {
            background = Ui.round(Ui.ACCENT, dp(10).toFloat())
            addView(Ui.icon(context, R.drawable.ic_wave, Color.WHITE, 20),
                FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        head.addView(tile, LinearLayout.LayoutParams(dp(38), dp(38)))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        titles.addView(TextView(this).apply {
            text = "تفريغ الفويس"; textSize = 19f; typeface = Ui.black; setTextColor(Color.WHITE)
        })
        status = TextView(this).apply {
            textSize = 12f; setTextColor(Color.argb(190, 255, 255, 255))
        }
        titles.addView(status)
        head.addView(titles, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        langChip = Ui.chip(this, Langs.byId(p.lang).label, false, R.drawable.ic_globe).apply {
            textSize = 12f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { langFlow.visibility = if (langFlow.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        }
        head.addView(langChip)
        // اختيار Groq أو Gemini
        val prov = Ui.chip(this, providerLabel(), false).apply {
            textSize = 12f
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        prov.setOnClickListener {
            p.provider = if (p.provider == "gemini") "groq" else "gemini"
            prov.text = providerLabel()
            if (!busy) { texts.clear(); summaryBox.visibility = View.GONE; run() }
        }
        head.addView(prov, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        val close = Ui.icon(this, R.drawable.ic_close, Color.WHITE, 36).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { finish() }
        }
        head.addView(close, LinearLayout.LayoutParams(dp(40), dp(40)))
        card.addView(head)

        // ---------- اختيار اللغة (مخبّى)
        langFlow = FlowLayout(this).apply {
            visibility = View.GONE
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        for (l in Langs.all) {
            val c = Ui.chip(this, l.label, l.id == p.lang).apply {
                textSize = 13f
                setPadding(dp(12), dp(7), dp(12), dp(7))
                setOnClickListener {
                    p.lang = l.id
                    langChip.text = l.label
                    for (i in 0 until langFlow.childCount)
                        Ui.styleChip(langFlow.getChildAt(i) as TextView, Langs.all[i].id == l.id)
                    langFlow.visibility = View.GONE
                    if (!busy) { texts.clear(); summaryBox.visibility = View.GONE; run() }
                }
            }
            langFlow.addView(c)
        }
        card.addView(langFlow)

        // ---------- النص
        progress = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
        }
        card.addView(progress, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(16)
        })
        body = TextView(this).apply {
            textSize = 17f
            setTextColor(Ui.TEXT)
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        summaryBox = TextView(this).apply {
            textSize = 15f
            setTextColor(Ui.NAVY)
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true)
            visibility = View.GONE
            background = Ui.round(Ui.ACCENT_SOFT, dp(16).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            addView(body)
            addView(summaryBox, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        }
        val scroll = ScrollView(this).apply { addView(inner) }
        val maxH = (resources.displayMetrics.heightPixels * 0.5).toInt()
        card.addView(object : FrameLayout(this) {
            override fun onMeasure(w: Int, h: Int) {
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
            }
        }.apply { addView(scroll) })

        // ---------- الأزرار
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(8), dp(14), dp(18))
        }
        fun action(label: String, icon: Int, primary: Boolean, onClick: () -> Unit) {
            val b = Ui.chip(this, label, primary, icon).apply {
                textSize = 14f
                setOnClickListener { onClick() }
            }
            actions.addView(b, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginStart = dp(4); marginEnd = dp(4)
            })
        }
        action("ملخص", R.drawable.ic_sparkle, true) { summarize() }
        action("نسخ", R.drawable.ic_cc, false) { copy() }
        action("مشاركة", R.drawable.ic_cloud, false) { shareText() }
        card.addView(actions)

        root.addView(card, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(10), dp(10), dp(10), dp(28))
        })
        setContentView(root)
    }

    // ------------------------------------------------------------------ الملفات

    private fun readUris(i: Intent?): List<Uri> {
        if (i == null) return emptyList()
        val out = mutableListOf<Uri>()
        when (i.action) {
            Intent.ACTION_SEND -> {
                val u: Uri? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                              else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
                u?.let { out.add(it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val l: ArrayList<Uri>? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                                         else @Suppress("DEPRECATION") i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                l?.let { out.addAll(it) }
            }
            else -> i.data?.let { out.add(it) }
        }
        if (out.isEmpty()) i.clipData?.let { c -> for (k in 0 until c.itemCount) c.getItemAt(k).uri?.let { out.add(it) } }
        return out
    }

    private fun nameOf(u: Uri): String {
        try {
            contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        } catch (_: Exception) {}
        return u.lastPathSegment ?: "audio"
    }

    private fun groqName(name: String, mime: String): String {
        val ok = setOf("flac", "mp3", "mp4", "mpeg", "mpga", "m4a", "ogg", "opus", "wav", "webm")
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in ok) return "audio.$ext"
        val fromMime = when {
            mime.contains("opus") -> "opus"
            mime.contains("ogg") -> "ogg"
            mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
            mime.contains("wav") -> "wav"
            mime.contains("webm") -> "webm"
            mime.contains("flac") -> "flac"
            mime.startsWith("video/") -> "mp4"
            mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> "m4a"
            else -> "ogg"
        }
        return "audio.$fromMime"
    }

    private fun run() {
        busy = true
        progress.visibility = View.VISIBLE
        body.text = ""
        val lang = Langs.byId(p.lang)
        val list = uris
        Thread {
            val engine = OnlineEngine(p)
            val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
            list.forEachIndexed { idx, u ->
                runOnUiThread { status.text = if (list.size > 1) "عم فرّغ ${idx + 1} من ${list.size}…" else "عم فرّغ…" }
                val res = try {
                    val bytes = contentResolver.openInputStream(u)!!.use { it.readBytes() }
                    val mime = contentResolver.getType(u) ?: "audio/ogg"
                    val fname = groqName(nameOf(u), mime)
                    val canGroq = p.groqKey.isNotBlank() && bytes.size <= 24 * 1024 * 1024
                    val canGemini = p.geminiKey.isNotBlank() && bytes.size <= 19 * 1024 * 1024
                    val out: String = if (p.provider == "gemini" && canGemini && canGroq) {
                        // التنين مع بعض: Groq بيطلع بسرعة كمسودة، وGemini (الأدق) بيحلّ محلّو لما يخلص
                        val gem = pool.submit<String> { engine.geminiFile(bytes, mime, lang) }
                        val grq = pool.submit<String> { engine.groqFile(bytes, fname, mime, lang) }
                        val draft = try { grq.get(60, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Exception) { "" }
                        if (!gem.isDone && draft.isNotBlank()) runOnUiThread {
                            body.text = (texts + draft).joinToString("\n\n")
                            status.text = "مسودة سريعة (Groq) · عم استنى Gemini الأدق…"
                        }
                        try { gem.get(50, java.util.concurrent.TimeUnit.SECONDS) }
                        catch (_: Exception) { if (draft.isNotBlank()) draft else throw RuntimeException("ما زبط لا Gemini ولا Groq") }
                    } else if (p.provider == "gemini" && canGemini) {
                        engine.geminiFile(bytes, mime, lang)
                    } else if (canGroq) {
                        engine.groqFile(bytes, fname, mime, lang)
                    } else {
                        engine.transcribeFile(bytes, fname, mime, lang).text
                    }
                    out.ifBlank { "(ما في حكي واضح)" }
                } catch (e: Exception) {
                    "⚠ ما زبط التفريغ: ${e.message?.take(120)}"
                }
                texts.add(res)
                runOnUiThread { body.text = texts.joinToString("\n\n") }
            }
            pool.shutdown()
            runOnUiThread {
                busy = false
                progress.visibility = View.GONE
                status.text = "${lang.label} · ${if (p.provider == "gemini") "Gemini" else "Groq"} · خلص"
            }
        }.start()
    }

    private fun summarize() {
        val all = texts.joinToString("\n").trim()
        if (busy) { toast("استنى يخلص التفريغ"); return }
        if (all.length < 10) { toast("ما في نص كفاية"); return }
        summaryBox.visibility = View.VISIBLE
        summaryBox.text = "عم حضّر الملخص…"
        Thread {
            val s = try { OnlineEngine(p).summarize(all) } catch (e: Exception) { "ما زبط الملخص: ${e.message?.take(120)}" }
            runOnUiThread { summaryBox.text = "✨ الملخص\n\n$s" }
        }.start()
    }

    private fun currentText(): String = buildString {
        append(texts.joinToString("\n\n"))
        if (summaryBox.visibility == View.VISIBLE) append("\n\n").append(summaryBox.text)
    }

    private fun copy() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("tafrigh", currentText()))
        toast("تم النسخ ✓")
    }

    private fun shareText() {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, currentText())
        }, "مشاركة النص"))
    }

    private fun providerLabel() = if (p.provider == "gemini") "Gemini ⇄" else "Groq ⇄"

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}
