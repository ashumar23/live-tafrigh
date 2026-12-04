package com.tafrigh.live

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class Caption(val text: String, val detectedLang: String?)

object Wav {
    /** PCM 16-bit mono -> WAV */
    fun fromPcm(pcm: ShortArray, count: Int, sampleRate: Int = 16000): ByteArray {
        val dataLen = count * 2
        val bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + dataLen)
        bb.put("WAVE".toByteArray()); bb.put("fmt ".toByteArray())
        bb.putInt(16); bb.putShort(1); bb.putShort(1)
        bb.putInt(sampleRate); bb.putInt(sampleRate * 2)
        bb.putShort(2); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(dataLen)
        for (i in 0 until count) bb.putShort(pcm[i])
        return bb.array()
    }
}

/** جمل بيخترعها Whisper لما يكون في سكوت أو موسيقى */
private val hallucinations = listOf(
    "نانسي قنقر", "اشتركوا في القناة", "اشترك في القناة", "شكرا للمشاهدة",
    "شكراً للمشاهدة", "amara.org", "thanks for watching", "thank you for watching",
    "subtitles by", "please subscribe", "sous-titres", "merci d'avoir regardé",
)

fun cleanCaption(t: String): String {
    val s = t.trim()
    if (s.isEmpty()) return ""
    val low = s.lowercase()
    if (hallucinations.any { low.contains(it) }) return ""
    if (low in setOf("you", "thank you.", "thank you", ".", "...", "موسيقى", "[موسيقى]", "(موسيقى)")) return ""
    return s
}

class OnlineEngine(private val p: Prefs) {

    private val lebanesePrompt =
        "حكي لبناني: كيفك، شو عم تعمل، هلق، منيح، بدي، ليش، هيك، كتير، يلا، خلص."

    fun transcribe(wav: ByteArray, lang: Lang, context: String): Caption =
        if (p.geminiKey.isNotBlank() && (p.provider == "gemini" || p.groqKey.isBlank())) {
            try { gemini(wav, lang, "audio/wav") }
            catch (e: Exception) {
                // Gemini مزحوم أو واقف: منكمّل بـ Groq بلا ما يوقف التفريغ
                if (p.groqKey.isNotBlank()) groq(wav, lang, context, "a.wav", "audio/wav") else throw e
            }
        }
        else groq(wav, lang, context, "a.wav", "audio/wav")

    /** تفريغ ملف كامل (فويس واتساب، تسجيل، فيديو…) */
    fun transcribeFile(bytes: ByteArray, filename: String, mime: String, lang: Lang): Caption =
        if (p.provider == "gemini" && p.geminiKey.isNotBlank() && bytes.size <= 19 * 1024 * 1024) {
            try { gemini(bytes, lang, if (mime.startsWith("audio/") || mime.startsWith("video/")) mime else "audio/ogg") }
            catch (e: Exception) {
                if (p.groqKey.isNotBlank() && bytes.size <= 24 * 1024 * 1024)
                    groq(bytes, lang, "", filename, mime).let { Caption(it.text, "groq") }
                else throw e
            }
        }
        else if (p.groqKey.isNotBlank() && bytes.size <= 24 * 1024 * 1024) groq(bytes, lang, "", filename, mime)
        else if (p.geminiKey.isNotBlank()) gemini(bytes, lang, if (mime.startsWith("audio/") || mime.startsWith("video/")) mime else "audio/ogg")
        else if (p.groqKey.isBlank()) throw RuntimeException("ما في مفتاح تفريغ")
        else throw RuntimeException("الملف كبير كتير (أكتر من 24MB)")

    // ------------------------------------------------------------- Groq
    private fun isArabic(lang: Lang) = lang.whisper == "ar"

    /** نسبة الحروف اللاتينية بالنص (إذا Whisper كتب العربي بحروف إنكليزية) */
    private fun latinRatio(t: String): Double {
        val letters = t.filter { it.isLetter() }
        if (letters.isEmpty()) return 0.0
        return letters.count { it in 'a'..'z' || it in 'A'..'Z' }.toDouble() / letters.length
    }

    private fun groq(wav: ByteArray, lang: Lang, context: String, filename: String, mime: String): Caption {
        if (!isArabic(lang)) return groqOnce(wav, lang, context, filename, mime, p.groqModel, true)
        // للعربي واللبناني: الموديل الكبير (أدق) وبلا سياق قديم ممكن يكون غلط
        val arabicCtx = context.filter { it in '\u0600'..'\u06FF' || it == ' ' }
        var c = groqOnce(wav, lang, arabicCtx, filename, mime, "whisper-large-v3", true)
        if (c.text.isNotEmpty() && latinRatio(c.text) > 0.4) {
            // كتب بحروف لاتينية: منجرّب Gemini، وإلا منعيد بلا prompt
            c = try {
                if (p.geminiKey.isNotBlank() && p.provider != "groq") gemini(wav, lang, mime)
                else groqOnce(wav, lang, "", filename, mime, "whisper-large-v3", false)
            } catch (_: Exception) { c }
        }
        return c
    }

    private fun groqOnce(wav: ByteArray, lang: Lang, context: String, filename: String, mime: String,
                         model: String, usePrompt: Boolean): Caption {
        val boundary = "----tafrigh${System.currentTimeMillis()}"
        val conn = (URL("https://api.groq.com/openai/v1/audio/transcriptions")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10000
            readTimeout = 120000
            setRequestProperty("Authorization", "Bearer ${p.groqKey}")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        val fields = linkedMapOf(
            "model" to model,
            "response_format" to "verbose_json",
            "temperature" to "0",
        )
        lang.whisper?.let { fields["language"] = it }
        val prompt = buildString {
            if (lang.id == "lb") append(lebanesePrompt).append(' ')
            else if (lang.id == "ar") append("نص عربي: ")
            append(context.takeLast(180))
        }.trim()
        if (usePrompt && prompt.isNotEmpty()) fields["prompt"] = prompt

        DataOutputStream(conn.outputStream).use { out ->
            for ((k, v) in fields) {
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n".toByteArray())
                out.write(v.toByteArray(Charsets.UTF_8))
                out.write("\r\n".toByteArray())
            }
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\nContent-Type: $mime\r\n\r\n".toByteArray())
            out.write(wav)
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }
        val body = readBody(conn)
        val j = JSONObject(body)
        // إذا كل المقاطع شكلها سكوت منتجاهلها
        val segs = j.optJSONArray("segments")
        if (segs != null && segs.length() > 0) {
            var allSilent = true
            for (i in 0 until segs.length()) {
                if (segs.getJSONObject(i).optDouble("no_speech_prob", 0.0) < 0.85) allSilent = false
            }
            if (allSilent) return Caption("", j.optString("language", ""))
        }
        return Caption(cleanCaption(j.optString("text", "")), j.optString("language", "").ifEmpty { null })
    }

    // ------------------------------------------------------------- Gemini
    private fun gemini(wav: ByteArray, lang: Lang, mime: String, budgetMs: Long = 20000): Caption {
        val langRule = when (lang.id) {
            "auto" -> "اكتشف اللغة لحالك واكتب بنفس اللغة يلي انحكت فيها."
            "lb" -> "الحكي باللهجة اللبنانية: اكتبو متل ما بينلفظ ولا تحوّلو لفصحى."
            "ar" -> "الحكي بالعربي الفصحى."
            else -> "اللغة: ${lang.label}. اكتب بنفس اللغة."
        }
        val prompt = """فرّغ هالمقطع الصوتي كلمة بكلمة. $langRule
ابدأ الجواب بكود اللغة بين قوسين متل [ar] أو [en] أو [fr] أو [fa]، وبعدين النص بس.
إذا ما في حكي (سكوت أو موسيقى بس) رجّع [none] بس. لا تضيف شرح."""
        val reqJson = JSONObject().put("contents", JSONArray().put(
            JSONObject().put("parts", JSONArray()
                .put(JSONObject().put("text", prompt))
                .put(JSONObject().put("inline_data", JSONObject()
                    .put("mime_type", mime)
                    .put("data", Base64.encodeToString(wav, Base64.NO_WRAP)))))
        )).put("generationConfig", JSONObject().put("temperature", 0))

        val text = geminiAny(reqJson, budgetMs)
        val m = Regex("^\\s*\\[([a-zA-Z-]{2,6})]\\s*").find(text)
        val code = m?.groupValues?.get(1)?.lowercase()
        if (code == "none") return Caption("", null)
        val rest = if (m != null) text.substring(m.range.last + 1) else text
        return Caption(cleanCaption(rest), code)
    }

    /** بيجرّب كذا موديل Gemini، ومع إعادة محاولة إذا الخدمة مزحومة (503) */
    /** بيجرّب Gemini بس ضمن وقت محدّد (budget)، بلا ما يعلق دقايق */
    private fun geminiAny(req: JSONObject, budgetMs: Long = 25000): String {
        var last: Exception? = null
        val deadline = System.currentTimeMillis() + budgetMs
        for (m in listOf(p.geminiModel, "gemini-3.5-flash-lite").distinct()) {
            for (attempt in 0..1) {
                val left = deadline - System.currentTimeMillis()
                if (left < 2000) throw RuntimeException(friendly(last ?: RuntimeException("Gemini بطيء هلق")))
                try { return geminiCall(m, req, left.toInt()) } catch (e: Exception) {
                    last = e
                    val msg = e.message ?: ""
                    if (msg.contains("HTTP 503") || msg.contains("HTTP 429") || msg.contains("HTTP 500")) {
                        if (attempt == 0) Thread.sleep(600) else break
                    } else break
                }
            }
        }
        throw RuntimeException(friendly(last))
    }

    /** للـ Share: كل مزوّد لحالو، حتى نشغّلهن مع بعض */
    fun groqFile(bytes: ByteArray, filename: String, mime: String, lang: Lang): String =
        groq(bytes, lang, "", filename, mime).text

    fun geminiFile(bytes: ByteArray, mime: String, lang: Lang): String =
        gemini(bytes, lang, if (mime.startsWith("audio/") || mime.startsWith("video/")) mime else "audio/ogg", 45000).text

    private fun friendly(e: Exception?): String {
        val m = e?.message ?: ""
        return when {
            m.contains("HTTP 503") -> "Gemini مزحوم هلق، جرّب Groq أو بعد شوي"
            m.contains("HTTP 429") -> "خلصت الحصة المجانية لهلق، جرّب المزوّد التاني"
            m.contains("HTTP 404") -> "موديل Gemini مش متوفر"
            else -> m.take(120)
        }
    }

    private fun geminiCall(model: String, req: JSONObject, timeoutMs: Int = 30000): String {
        val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10000
            readTimeout = timeoutMs
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", p.geminiKey)
        }
        conn.outputStream.use { it.write(req.toString().toByteArray(Charsets.UTF_8)) }
        val j = JSONObject(readBody(conn))
        val parts = j.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text", ""))
        return sb.toString().trim()
    }

    // ------------------------------------------------------------- الملخص
    fun summarize(transcript: String): String {
        val prompt = """هيدا تفريغ صوت (فيديو أو حكي) يمكن يكون بأي لغة.
اعمل ملخص واضح بالعربي الفصحى البسيطة:
- سطر واحد: عن شو الحكي.
- بعدين أهم النقاط بنقاط قصيرة (3 لـ 7 نقاط).
لا تخترع شي مش موجود بالنص.

النص:
${transcript.takeLast(15000)}"""
        var lastErr: Exception? = null
        // المزوّد يلي اخترتو أول، وبعدين التاني كاحتياط
        if (p.provider == "groq" && p.groqKey.isNotBlank()) {
            for (m in listOf(p.summaryModelGroq, "openai/gpt-oss-120b", "llama-3.3-70b-versatile").distinct()) {
                try { return groqChat(m, prompt) } catch (e: Exception) { lastErr = e }
            }
        }
        if (p.geminiKey.isNotBlank()) {
            try {
                val r = geminiAny(JSONObject().put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))))
                if (r.isNotBlank()) return r
            } catch (e: Exception) { lastErr = e }
        }
        if (p.groqKey.isNotBlank()) {
            for (m in listOf(p.summaryModelGroq, "openai/gpt-oss-120b", "llama-3.3-70b-versatile").distinct()) {
                try { return groqChat(m, prompt) } catch (e: Exception) { lastErr = e }
            }
        }
        throw lastErr ?: RuntimeException("ما في مفتاح")
    }

    private fun groqChat(model: String, prompt: String): String {
        return run {
            val conn = (URL("https://api.groq.com/openai/v1/chat/completions")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10000
                readTimeout = 60000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer ${p.groqKey}")
            }
            val req = JSONObject()
                .put("model", model)
                .put("temperature", 0.2)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            conn.outputStream.use { it.write(req.toString().toByteArray(Charsets.UTF_8)) }
            JSONObject(readBody(conn)).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content").trim()
        }
    }

    private fun readBody(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val bytes = stream?.use { s ->
            val bos = ByteArrayOutputStream(); s.copyTo(bos); bos.toByteArray()
        } ?: ByteArray(0)
        val body = String(bytes, Charsets.UTF_8)
        conn.disconnect()
        if (code !in 200..299) throw RuntimeException("HTTP $code: ${body.take(200)}")
        return body
    }
}
