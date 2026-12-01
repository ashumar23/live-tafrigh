package com.tafrigh.live

import android.annotation.TargetApi
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.io.OutputStream

/**
 * تفريغ أوفلاين بمحرّك التليفون نفسو (Google / Samsung).
 * منبعتلو الصوت يلي عم نلقطو من البرامج عبر pipe. بدو Android 13+.
 */
@TargetApi(Build.VERSION_CODES.TIRAMISU)
class OfflineEngine(
    private val ctx: Context,
    private val lang: Lang,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var out: OutputStream? = null
    private var readSide: ParcelFileDescriptor? = null
    @Volatile private var running = false
    private var downloadTried = false

    fun start() {
        running = true
        main.post { open() }
    }

    fun stop() {
        running = false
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
        val o = out ?: return
        val bytes = ByteArray(n * 2)
        for (i in 0 until n) {
            bytes[i * 2] = (buf[i].toInt() and 0xff).toByte()
            bytes[i * 2 + 1] = (buf[i].toInt() shr 8 and 0xff).toByte()
        }
        try {
            o.write(bytes)
        } catch (_: Exception) {
            out = null
        }
    }

    private fun buildIntent(src: ParcelFileDescriptor?): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            lang.locale?.let { putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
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
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) {
            onError("التفريغ الأوفلاين مش متوفر على هالتليفون. استعمل الأونلاين.")
            return
        }
        recognizer?.destroy()
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
        recognizer = r
        val pipe = ParcelFileDescriptor.createPipe()
        out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(b: Bundle?) {
                first(b)?.let { onPartial(it) }
            }

            override fun onSegmentResults(b: Bundle) {
                first(b)?.let { onFinal(it) }
            }

            override fun onResults(b: Bundle?) {
                first(b)?.let { onFinal(it) }
                restart()
            }

            override fun onEndOfSegmentedSession() {
                restart()
            }

            override fun onError(error: Int) {
                if ((error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) && !downloadTried
                ) {
                    downloadTried = true
                    onError("عم نزّل لغة «${lang.label}» للأوفلاين… (بدها نت مرة وحدة)")
                    try { r.triggerModelDownload(buildIntent(null)) } catch (_: Exception) {}
                    main.postDelayed({ restart() }, 4000)
                    return
                }
                if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) {
                    onError("لغة «${lang.label}» مش مدعومة أوفلاين على هالتليفون.")
                    return
                }
                main.postDelayed({ restart() }, 400)
            }
        })
        try { readSide?.close() } catch (_: Exception) {}
        readSide = pipe[0]
        r.startListening(buildIntent(pipe[0]))
    }

    private fun restart() {
        try { out?.close() } catch (_: Exception) {}
        out = null
        if (running) main.post { open() }
    }

    private fun first(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}
