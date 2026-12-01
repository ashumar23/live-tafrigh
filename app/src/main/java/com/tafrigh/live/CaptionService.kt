package com.tafrigh.live

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * الخدمة يلي بتلقط الصوت (من البرامج أو الميكروفون)،
 * بتقطّعو لمقاطع، بتفرّغو، وبتبيّنو بالنافذة العايمة.
 */
class CaptionService : Service(), OverlayActions {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "stop"
        private const val CH = "live"
        private const val SR = 16000
        @Volatile var running = false
    }

    private lateinit var p: Prefs
    private val main = Handler(Looper.getMainLooper())
    private var overlay: Overlay? = null
    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    private var captureThread: Thread? = null
    @Volatile private var capturing = false
    @Volatile private var paused = false
    private val net = Executors.newSingleThreadExecutor()
    private var online: OnlineEngine? = null
    private var offline: OfflineEngine? = null
    private var useOnline = true

    private val transcript = StringBuilder()   // كل الحكي (للملخص)
    private val shown = ArrayList<String>()    // المقاطع الظاهرة
    private var partial = ""
    @Volatile private var contextTail = ""

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        main.post {
            when (key) {
                "lang", "engine", "provider" -> restartEngine()
                else -> overlay?.applyStyle()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf(); return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        p = Prefs(this)

        // لازم foreground قبل ما ناخد الـ MediaProjection (Android 14+)
        val usePhone = p.source == "phone" && intent?.hasExtra(EXTRA_DATA) == true
        when {
            usePhone && Build.VERSION.SDK_INT >= 30 -> startForeground(1, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            usePhone -> startForeground(1, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            Build.VERSION.SDK_INT >= 30 -> startForeground(1, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else -> startForeground(1, buildNotification())
        }
        running = true

        if (usePhone) {
            val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
                intent!!.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            else @Suppress("DEPRECATION") intent!!.getParcelableExtra(EXTRA_DATA)
            val code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = data?.let { mpm.getMediaProjection(code, it) }
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { main.post { stopSelf() } }
            }, main)
        }

        overlay = Overlay(this, p, this).also { it.show() }
        p.sp.registerOnSharedPreferenceChangeListener(prefListener)
        restartEngine()
        startCapture()
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------------ engine

    private fun hasNetwork(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun restartEngine() {
        offline?.stop(); offline = null
        partial = ""
        val lang = Langs.byId(p.lang)
        val wantOffline = p.engine == "offline" || !p.hasOnlineKey || !hasNetwork()
        if (wantOffline && Build.VERSION.SDK_INT >= 33) {
            useOnline = false
            offline = OfflineEngine(this, lang,
                onPartial = { t -> main.post { partial = t; refresh() } },
                onFinal = { t -> main.post { partial = ""; addCaption(t) } },
                onError = { msg -> main.post { overlay?.setDetected(msg) } },
            ).also { it.start() }
            overlay?.setDetected("أوفلاين")
        } else {
            useOnline = true
            online = OnlineEngine(p)
            if (!p.hasOnlineKey) overlay?.setDetected("⚠ حط مفتاح API من الإعدادات")
            else overlay?.setDetected(if (p.provider == "gemini") "Gemini" else "Groq")
        }
    }

    private fun addCaption(t: String) {
        val text = t.trim()
        if (text.isEmpty()) return
        shown.add(text)
        while (shown.size > 30) shown.removeAt(0)
        transcript.append(text).append('\n')
        contextTail = transcript.takeLast(200).toString()
        refresh()
    }

    private fun refresh() {
        overlay?.setCaption(shown.joinToString("\n"), partial)
    }

    // ------------------------------------------------------------------ audio

    @SuppressLint("MissingPermission")
    private fun startCapture() {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SR)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val builder = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuf * 4, SR))
        val proj = projection
        if (proj != null) {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(proj)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            builder.setAudioPlaybackCaptureConfig(cfg)
        } else {
            builder.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        }
        val rec = try { builder.build() } catch (e: Exception) {
            overlay?.setDetected("ما قدرت إسمع: ${e.message}"); return
        }
        record = rec
        rec.startRecording()
        capturing = true
        captureThread = Thread({ captureLoop(rec) }, "capture").also { it.start() }
    }

    /** بيقطّع الصوت عند السكوت أو لما يوصل للطول الأقصى */
    private fun captureLoop(rec: AudioRecord) {
        val frame = ShortArray(SR / 10)            // 100ms
        val maxSamples = SR * 12
        val seg = ShortArray(maxSamples)
        var segLen = 0
        var voiced = 0                              // كم frame فيهن صوت
        var silentRun = 0
        var noise = 200.0

        while (capturing) {
            val n = rec.read(frame, 0, frame.size)
            if (n <= 0) continue
            if (paused) { segLen = 0; voiced = 0; continue }

            if (!useOnline) { offline?.feed(frame, n); continue }

            // طاقة الصوت
            var sum = 0.0
            for (i in 0 until n) { val v = frame[i].toDouble(); sum += v * v }
            val rms = sqrt(sum / n)
            val isVoice = rms > maxOf(noise * 2.5, 350.0)
            if (!isVoice) noise = noise * 0.95 + rms * 0.05

            if (segLen + n <= maxSamples) {
                System.arraycopy(frame, 0, seg, segLen, n); segLen += n
            }
            if (isVoice) { voiced++; silentRun = 0 } else silentRun++

            val maxLen = SR * p.chunkSec.coerceIn(2, 12)
            val endOfPhrase = voiced >= 3 && silentRun >= 5 && segLen >= SR   // نص ثانية سكوت
            if (endOfPhrase || segLen >= maxLen) {
                if (voiced >= 3) send(seg.copyOf(segLen), segLen)
                // منخلّي آخر 0.3 ثانية لنربط الكلام
                val keep = minOf(segLen, SR * 3 / 10)
                System.arraycopy(seg, segLen - keep, seg, 0, keep)
                segLen = keep; voiced = 0; silentRun = 0
            } else if (voiced == 0 && segLen > SR) {
                // سكوت طويل: منفضّي
                segLen = 0
            }
        }
    }

    private fun send(pcm: ShortArray, len: Int) {
        val engine = online ?: return
        val lang = Langs.byId(p.lang)
        val context = contextTail
        net.execute {
            try {
                val c = engine.transcribe(Wav.fromPcm(pcm, len), lang, context)
                main.post {
                    if (c.text.isNotEmpty()) addCaption(c.text)
                    if (p.lang == "auto" && !c.detectedLang.isNullOrEmpty())
                        overlay?.setDetected("🔎 ${c.detectedLang}")
                }
            } catch (e: Exception) {
                main.post { overlay?.setDetected("⚠ ${e.message?.take(60)}") }
            }
        }
    }

    // ------------------------------------------------------------------ overlay actions

    override fun onLangPicked(id: String) {
        p.lang = id      // الـ listener بيعيد تشغيل المحرّك
    }

    override fun onSummary() {
        val text = transcript.toString().trim()
        if (text.length < 20) { overlay?.showSummary("بعد ما في حكي كفاية لملخص."); return }
        if (!p.canSummarize) { overlay?.showSummary("الملخص بدو مفتاح Gemini أو Groq من الإعدادات."); return }
        if (!hasNetwork()) { overlay?.showSummary("الملخص بدو نت."); return }
        overlay?.showSummary("عم حضّر الملخص…")
        net.execute {
            val s = try { OnlineEngine(p).summarize(text) } catch (e: Exception) { "ما زبط الملخص: ${e.message}" }
            main.post { overlay?.showSummary(s) }
        }
    }

    override fun onPauseToggle(): Boolean {
        paused = !paused
        return paused
    }

    override fun onClose() = stopSelf()

    override fun onOpenSettings() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ------------------------------------------------------------------ lifecycle

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "تفريغ مباشر", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1,
            Intent(this, CaptionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 2,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("التفريغ المباشر شغّال")
            .setContentText("كبوس لتغيّر الإعدادات")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "وقّف", stop).build())
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running = false
        capturing = false
        try { p.sp.unregisterOnSharedPreferenceChangeListener(prefListener) } catch (_: Exception) {}
        try { captureThread?.join(500) } catch (_: Exception) {}
        try { record?.stop(); record?.release() } catch (_: Exception) {}
        offline?.stop()
        projection?.stop()
        overlay?.remove()
        net.shutdownNow()
        super.onDestroy()
    }
}
