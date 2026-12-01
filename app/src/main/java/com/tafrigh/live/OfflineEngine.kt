package com.tafrigh.live

import android.annotation.TargetApi
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.io.OutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * تفريغ بمحرّك التليفون نفسو (بلا مفتاح API). بدو Android 13+.
 * 1) بيجرّب أوفلاين (on-device) باللغة إذا مدعومة أو فيه ينزّلها.
 * 2) إذا اللغة مش مدعومة أوفلاين (متل العربي على سامسونغ) بيستعمل محرّك
 *    Google عبر النت، مجاني وبلا مفتاح.
 */
@TargetApi(Build.VERSION_CODES.TIRAMISU)
class OfflineEngine(
    private val ctx: Context,
    private val lang: Lang,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var out: OutputStream? = null
    private var readSide: ParcelFileDescriptor? = null
    @Volatile private var running = false

    private var onDevice = true        // أوفلاين أو عبر النت
    private var locale: String? = lang.locale
    private var downloadTried = false
    private var errorsInRow = 0

    // الصوت بيروح عالمحرّك من خيط لحالو: إذا المحرّك علق، التسجيل ما بيعلق معو
    private val queue = ArrayBlockingQueue<ByteArray>(60)
    @Volatile private var lastAlive = 0L
    private var writer: Thread? = null

    private val watchdog = object : Runnable {
        override fun run() {
            if (!running) return
            // إذا المحرّك سكت أكتر من 8 ثواني (أو علق) منعيد تشغيلو لحالنا
            if (System.currentTimeMillis() - lastAlive > 8000) {
                lastAlive = System.currentTimeMillis()
                restart()
            }
            main.postDelayed(this, 2000)
        }
    }

    /** لغات بديلة: كل تليفون بيدعم أسماء مختلفة للعربي */
    private val candidates: List<String> = when (lang.id) {
        "lb" -> listOf("ar-LB", "ar-SA", "ar-AE", "ar-EG", "ar-JO", "ar-XA", "ar")
        "ar" -> listOf("ar-SA", "ar-AE", "ar-EG", "ar-XA", "ar-JO", "ar-LB", "ar")
        "auto" -> emptyList()
        else -> listOfNotNull(lang.locale, lang.whisper)
    }

    fun start() {
        running = true
        lastAlive = System.currentTimeMillis()
        writer = Thread({
            while (running) {
                val b = try { queue.poll(500, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { null } ?: continue
                val o = out ?: continue
                try { o.write(b) } catch (_: Exception) { if (out === o) out = null }
            }
        }, "recognizer-writer").also { it.start() }
        main.post { decide() }
        main.postDelayed(watchdog, 4000)
    }

    fun stop() {
        running = false
        main.removeCallbacks(watchdog)
        writer?.interrupt()
        queue.clear()
        try { out?.close() } catch (_: Exception) {}
        out = null
        main.post {
            try { readSide?.close() } catch (_: Exception) {}
            readSide = null
            recognizer?.destroy()
            recognizer = null
        }
    }

    /** بينادى من خيط التسجيل */
    fun feed(buf: ShortArray, n: Int) {
        if (out == null) return
        val bytes = ByteArray(n * 2)
        for (i in 0 until n) {
            bytes[i * 2] = (buf[i].toInt() and 0xff).toByte()
            bytes[i * 2 + 1] = (buf[i].toInt() shr 8 and 0xff).toByte()
        }
        if (!queue.offer(bytes)) { queue.poll(); queue.offer(bytes) }   // ما منعلق أبداً
    }

    // ------------------------------------------------------------------ اختيار المحرّك

    private fun decide() {
        if (!running) return
        if (lang.id == "auto" || !SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) {
            useNetwork(); return
        }
        val probe = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        }
        try {
            probe.checkRecognitionSupport(intent, { r -> main.post(r) }, object : RecognitionSupportCallback {
                override fun onSupportResult(s: RecognitionSupport) {
                    probe.destroy()
                    pickFrom(s)
                }
                override fun onError(error: Int) {
                    probe.destroy()
                    useNetwork()
                }
            })
        } catch (_: Exception) {
            probe.destroy()
            useNetwork()
        }
    }

    private fun match(list: List<String>): String? {
        for (c in candidates) {
            list.firstOrNull { it.equals(c, true) }?.let { return it }
        }
        val base = candidates.firstOrNull()?.substringBefore('-') ?: return null
        return list.firstOrNull { it.substringBefore('-').equals(base, true) }
    }

    private fun pickFrom(s: RecognitionSupport) {
        val installed = match(s.installedOnDeviceLanguages)
        val pending = match(s.pendingOnDeviceLanguages)
        val supported = match(s.supportedOnDeviceLanguages)
        when {
            installed != null -> { locale = installed; onDevice = true
                onStatus("أوفلاين · $installed"); open() }
            pending != null -> { locale = pending; useNetwork("عم تنزل لغة $pending للأوفلاين… هلق عبر النت") }
            supported != null -> {
                locale = supported
                try {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx).let { r ->
                        r.triggerModelDownload(buildIntent(null)); main.postDelayed({ r.destroy() }, 3000)
                    }
                } catch (_: Exception) {}
                useNetwork("عم نزّل $supported للأوفلاين… هلق عبر النت")
            }
            else -> useNetwork()
        }
    }

    private fun useNetwork(msg: String? = null) {
        onDevice = false
        if (locale == null || lang.id == "auto") locale = lang.locale
        onStatus(msg ?: "${lang.label} · عبر Google (بدو نت، بلا مفتاح)")
        open()
    }

    /** محرّك Google إذا موجود، وإلا محرّك التليفون الافتراضي */
    private fun networkRecognizer(): SpeechRecognizer {
        val services = ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        val google = services.firstOrNull { it.serviceInfo.packageName == "com.google.android.tts" }
            ?: services.firstOrNull { it.serviceInfo.packageName == "com.google.android.googlequicksearchbox" }
        return if (google != null)
            SpeechRecognizer.createSpeechRecognizer(ctx,
                ComponentName(google.serviceInfo.packageName, google.serviceInfo.name))
        else SpeechRecognizer.createSpeechRecognizer(ctx)
    }

    // ------------------------------------------------------------------ التشغيل

    private fun buildIntent(src: ParcelFileDescriptor?): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            locale?.let {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, it)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, it)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, onDevice)
            if (src != null) {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, src)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            }
        }

    private fun open() {
        if (!running) return
        recognizer?.destroy()
        val r = try {
            if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else networkRecognizer()
        } catch (e: Exception) {
            onStatus("ما في محرّك تفريغ عالتليفون. حط مفتاح Groq من الإعدادات."); return
        }
        recognizer = r
        val pipe = ParcelFileDescriptor.createPipe()
        out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { lastAlive = System.currentTimeMillis() }
            override fun onBeginningOfSpeech() { lastAlive = System.currentTimeMillis() }
            override fun onRmsChanged(rmsdB: Float) { lastAlive = System.currentTimeMillis() }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(b: Bundle?) {
                first(b)?.let { errorsInRow = 0; onPartial(it) }
            }

            override fun onSegmentResults(b: Bundle) {
                first(b)?.let { errorsInRow = 0; onFinal(it) }
            }

            override fun onResults(b: Bundle?) {
                first(b)?.let { errorsInRow = 0; onFinal(it) }
                restart()
            }

            override fun onEndOfSegmentedSession() {
                restart()
            }

            override fun onError(error: Int) {
                val langProblem = error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                if (langProblem && onDevice) {
                    // أوفلاين ما زبط: منروح عالنت
                    if (!downloadTried) {
                        downloadTried = true
                        try { r.triggerModelDownload(buildIntent(null)) } catch (_: Exception) {}
                    }
                    main.post { useNetwork() }
                    return
                }
                if (langProblem) {
                    onStatus("«${lang.label}» مش مدعومة على هالتليفون. حط مفتاح Groq واختار أونلاين.")
                    return
                }
                if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                    error == SpeechRecognizer.ERROR_SERVER) {
                    onStatus("مشكلة نت…")
                }
                errorsInRow++
                main.postDelayed({ restart() }, if (errorsInRow > 5) 3000L else 400L)
            }
        })
        try { readSide?.close() } catch (_: Exception) {}
        readSide = pipe[0]
        r.startListening(buildIntent(pipe[0]))
    }

    private fun restart() {
        try { out?.close() } catch (_: Exception) {}
        out = null
        queue.clear()
        if (running) main.post { open() }
    }

    private fun first(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}
