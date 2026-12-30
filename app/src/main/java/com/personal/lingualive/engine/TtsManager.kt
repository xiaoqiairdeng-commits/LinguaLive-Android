package com.personal.lingualive.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

class TtsManager(context: Context) {
    private data class Job(val text: String, val lang: String, val speed: Float)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Job>()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var activeSpeaking = false
    private var resumeRunnable: Runnable? = null

    var onSpeakingStateChanged: ((Boolean) -> Unit)? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = (status == TextToSpeech.SUCCESS)
            if (ready) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { playNextOnMain() }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post { playNextOnMain() }
                    }
                })
                mainHandler.post {
                    if (queue.isNotEmpty() && !activeSpeaking) playNextOnMain()
                }
            }
        }
    }

    fun enqueue(text: String, lang: String, speed: Float) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        mainHandler.post {
            resumeRunnable?.let { mainHandler.removeCallbacks(it) }
            queue.addLast(Job(clean, lang, speed))
            if (ready && !activeSpeaking) {
                playNextOnMain()
            }
        }
    }

    fun speakImmediately(text: String, lang: String, speed: Float) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        mainHandler.post {
            resumeRunnable?.let { mainHandler.removeCallbacks(it) }
            queue.clear()
            tts?.stop()
            activeSpeaking = false
            queue.addLast(Job(clean, lang, speed))
            if (ready) playNextOnMain()
        }
    }

    fun stopAll() {
        mainHandler.post {
            resumeRunnable?.let { mainHandler.removeCallbacks(it) }
            queue.clear()
            tts?.stop()
            if (activeSpeaking) {
                activeSpeaking = false
                onSpeakingStateChanged?.invoke(false)
            }
        }
    }

    fun release() {
        stopAll()
        tts?.shutdown()
        tts = null
    }

    private fun playNextOnMain() {
        val engine = tts
        if (!ready || engine == null) return

        if (queue.isEmpty()) {
            val r = Runnable {
                if (queue.isEmpty() && !(tts?.isSpeaking ?: false)) {
                    activeSpeaking = false
                    onSpeakingStateChanged?.invoke(false)
                }
            }
            resumeRunnable = r
            mainHandler.postDelayed(r, 240L)
            return
        }

        val job = queue.removeFirst()
        if (!activeSpeaking) {
            activeSpeaking = true
            onSpeakingStateChanged?.invoke(true)
        }

        val locale = when (job.lang.uppercase()) {
            "ZH" -> Locale.SIMPLIFIED_CHINESE
            "RU" -> Locale("ru", "RU")
            "EN" -> Locale.US
            else -> Locale.SIMPLIFIED_CHINESE
        }
        engine.language = locale
        engine.setSpeechRate(job.speed.coerceIn(0.7f, 1.5f))
        engine.speak(job.text, TextToSpeech.QUEUE_FLUSH, null, "utt_${UUID.randomUUID()}")
    }
}
