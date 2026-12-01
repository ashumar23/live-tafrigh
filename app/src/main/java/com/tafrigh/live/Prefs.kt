package com.tafrigh.live

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

/** لغة التفريغ */
data class Lang(
    val id: String,        // auto / ar / lb / en / fr / fa ...
    val label: String,     // الاسم يلي بيبيّن
    val whisper: String?,  // كود Whisper (null = كشف تلقائي)
    val locale: String?,   // للتفريغ الأوفلاين
)

object Langs {
    val all = listOf(
        Lang("auto", "تلقائي", null, null),
        Lang("ar", "عربي فصحى", "ar", "ar-SA"),
        Lang("lb", "لبناني", "ar", "ar-LB"),
        Lang("en", "English", "en", "en-US"),
        Lang("fr", "Français", "fr", "fr-FR"),
        Lang("fa", "فارسی", "fa", "fa-IR"),
        Lang("tr", "Türkçe", "tr", "tr-TR"),
        Lang("es", "Español", "es", "es-ES"),
        Lang("de", "Deutsch", "de", "de-DE"),
        Lang("it", "Italiano", "it", "it-IT"),
        Lang("ru", "Русский", "ru", "ru-RU"),
        Lang("hy", "Հայերեն", "hy", "hy-AM"),
        Lang("ur", "اردو", "ur", "ur-PK"),
        Lang("hi", "हिन्दी", "hi", "hi-IN"),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first()
}

class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("live", Context.MODE_PRIVATE)

    // المصدر: phone = صوت البرامج، mic = الميكروفون
    var source: String
        get() = sp.getString("source", "phone")!!
        set(v) = sp.edit().putString("source", v).apply()

    // online / offline
    var engine: String
        get() = sp.getString("engine", "online")!!
        set(v) = sp.edit().putString("engine", v).apply()

    // groq / gemini
    var provider: String
        get() = sp.getString("provider", "groq")!!
        set(v) = sp.edit().putString("provider", v).apply()

    /** المفتاح يلي كتبو المستخدم (فاضي = منستعمل المفتاح المدمج بالتطبيق) */
    var groqKeyUser: String
        get() = sp.getString("groqKey", "")!!
        set(v) = sp.edit().putString("groqKey", v.trim()).apply()

    /** المفتاح الفعلي */
    val groqKey: String
        get() = groqKeyUser.ifBlank { BuildConfig.GROQ_KEY }

    var geminiKeyUser: String
        get() = sp.getString("geminiKey", "")!!
        set(v) = sp.edit().putString("geminiKey", v.trim()).apply()

    val geminiKey: String
        get() = geminiKeyUser.ifBlank { BuildConfig.GEMINI_KEY }

    var groqModel: String
        get() = sp.getString("groqModel", "whisper-large-v3-turbo")!!
        set(v) = sp.edit().putString("groqModel", v.trim()).apply()

    var geminiModel: String
        get() = sp.getString("geminiModel", "")!!.let {
            if (it.isBlank() || it.startsWith("gemini-2")) "gemini-flash-latest" else it
        }
        set(v) = sp.edit().putString("geminiModel", v.trim()).apply()

    var summaryModelGroq: String
        get() = sp.getString("summaryModelGroq", "llama-3.3-70b-versatile")!!
        set(v) = sp.edit().putString("summaryModelGroq", v.trim()).apply()

    var lang: String
        get() = sp.getString("lang", "auto")!!
        set(v) = sp.edit().putString("lang", v).apply()

    /** طول المقطع الأقصى بالثواني (أقل = أسرع بس أقل دقة) */
    var chunkSec: Int
        get() = sp.getInt("chunkSec", 4)
        set(v) = sp.edit().putInt("chunkSec", v).apply()

    // ---------- الشكل
    var textColor: Int
        get() = sp.getInt("textColor", Color.WHITE)
        set(v) = sp.edit().putInt("textColor", v).apply()

    var bgColor: Int
        get() = sp.getInt("bgColor", Ui.NAVY)
        set(v) = sp.edit().putInt("bgColor", v).apply()

    /** 15..100 */
    var opacity: Int
        get() = sp.getInt("opacity", 92)
        set(v) = sp.edit().putInt("opacity", v).apply()

    /** sp */
    var textSize: Int
        get() = sp.getInt("textSize", 18)
        set(v) = sp.edit().putInt("textSize", v).apply()

    var lines: Int
        get() = sp.getInt("lines", 3)
        set(v) = sp.edit().putInt("lines", v).apply()

    /** عرض النافذة كنسبة من الشاشة 50..100 */
    var widthPct: Int
        get() = sp.getInt("widthPct", 92)
        set(v) = sp.edit().putInt("widthPct", v).apply()

    var posX: Int
        get() = sp.getInt("posX", -1)
        set(v) = sp.edit().putInt("posX", v).apply()

    var posY: Int
        get() = sp.getInt("posY", -1)
        set(v) = sp.edit().putInt("posY", v).apply()

    val hasOnlineKey: Boolean
        get() = geminiKey.isNotBlank() || groqKey.isNotBlank()

    val canSummarize: Boolean
        get() = geminiKey.isNotBlank() || groqKey.isNotBlank()
}
