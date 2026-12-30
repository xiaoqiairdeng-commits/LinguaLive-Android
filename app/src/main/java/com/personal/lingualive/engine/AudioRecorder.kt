package com.personal.lingualive.engine

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class RecorderConfig(
    val vadThreshold: Float = 0.018f,
    val silenceMs: Int = 550,
    val maxChunkSec: Float = 6.0f
)

class SmartAudioRecorder {
    var onChunk: ((samples16k: FloatArray, wavBase64: String, durationSec: Double) -> Unit)? = null
    var onLevel: ((rms: Float, isSpeaking: Boolean, speechSec: Double) -> Unit)? = null
    var onStateChange: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    private val sampleRate = 16000
    private val maxPreRollSamples = (sampleRate * 0.35).toInt()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var config = RecorderConfig()
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val flushRequested = AtomicBoolean(false)

    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null

    // Accessed only on recordThread
    private val preRoll = ArrayDeque<FloatArray>()
    private var preRollSamples = 0
    private val speechChunks = mutableListOf<FloatArray>()
    private var speechSamples = 0
    private var speechPeakRms = 0f
    private var voicedFrames = 0
    private var isSpeaking = false
    private var onsetFrames = 0
    private var silenceStartMs = 0L
    private var lastUiLevelMs = 0L
    private var noiseFloor = 0.006f

    fun updateConfig(newConfig: RecorderConfig) {
        config = newConfig
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running.get()) return

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            postError("设备麦克风初始化失败，请检查录音权限。")
            return
        }

        val bufferBytes = max(minBuf * 2, 4096)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
        } catch (_: Exception) {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            postError("无法打开麦克风，请在系统设置中授予 LinguaLive 录音权限。")
            return
        }

        audioRecord = recorder
        running.set(true)
        paused.set(false)
        flushRequested.set(false)

        val thread = Thread({
            runCaptureLoop(recorder)
        }, "LinguaLive-AudioCapture")
        thread.priority = Thread.MAX_PRIORITY
        recordThread = thread
        thread.start()
    }

    fun setPaused(isPaused: Boolean) {
        paused.set(isPaused)
    }

    fun flushNow() {
        flushRequested.set(true)
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            recordThread?.join(600)
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
        recordThread = null
        mainHandler.post { onStateChange?.invoke("idle") }
    }

    private fun runCaptureLoop(recorder: AudioRecord) {
        resetBuffers()
        preRoll.clear()
        preRollSamples = 0
        noiseFloor = 0.006f

        try {
            recorder.startRecording()
        } catch (e: Exception) {
            running.set(false)
            postError("麦克风启动失败：${e.localizedMessage ?: "未知错误"}")
            return
        }

        mainHandler.post { onStateChange?.invoke("listening") }

        val frameSize = 640 // 40ms @ 16kHz
        val shortBuf = ShortArray(frameSize)

        while (running.get()) {
            val read = recorder.read(shortBuf, 0, frameSize)
            if (read <= 0) {
                if (!running.get()) break
                continue
            }

            if (paused.get()) {
                if (isSpeaking || speechSamples > 0) {
                    resetBuffers()
                }
                continue
            }

            if (flushRequested.getAndSet(false) && speechSamples > 0) {
                flushSpeech(keepTailOverlap = false)
            }

            val floats = FloatArray(read)
            var sumSq = 0f
            var zc = 0
            var prev = shortBuf[0] / 32768f
            for (i in 0 until read) {
                val s = shortBuf[i] / 32768f
                floats[i] = s
                sumSq += s * s
                if ((prev >= 0f && s < 0f) || (prev < 0f && s >= 0f)) {
                    zc++
                }
                prev = s
            }
            val rms = sqrt(sumSq / read)
            val zcr = zc.toFloat() / max(1, read - 1)

            val cfg = config
            val effectiveThreshold = max(cfg.vadThreshold, noiseFloor * 2.1f)
            val looksLikeSpeech = rms >= effectiveThreshold && zcr in 0.008f..0.48f
            val nowMs = SystemClock.elapsedRealtime()

            val speechSec = speechSamples.toDouble() / sampleRate
            if (nowMs - lastUiLevelMs >= 75L) {
                lastUiLevelMs = nowMs
                val speakingFlag = isSpeaking
                mainHandler.post { onLevel?.invoke(rms, speakingFlag, speechSec) }
            }

            if (looksLikeSpeech) {
                onsetFrames++
                if (!isSpeaking) {
                    pushPreRoll(floats)
                    if (onsetFrames >= 2) {
                        isSpeaking = true
                        silenceStartMs = 0L
                        for (c in preRoll) {
                            speechChunks.add(c)
                            speechSamples += c.size
                        }
                        preRoll.clear()
                        preRollSamples = 0
                        speechPeakRms = rms
                        voicedFrames = 2
                        mainHandler.post { onStateChange?.invoke("speaking") }
                    }
                } else {
                    speechChunks.add(floats)
                    speechSamples += floats.size
                    voicedFrames++
                    if (rms > speechPeakRms) speechPeakRms = rms
                    silenceStartMs = 0L
                }
            } else {
                onsetFrames = 0
                if (isSpeaking) {
                    speechChunks.add(floats)
                    speechSamples += floats.size
                    if (silenceStartMs == 0L) silenceStartMs = nowMs
                    val currentSec = speechSamples.toFloat() / sampleRate
                    val elapsedSilence = nowMs - silenceStartMs
                    val neededSilence = if (currentSec >= max(2.8f, cfg.maxChunkSec - 1.5f)) 160L else cfg.silenceMs.toLong()
                    if (elapsedSilence >= neededSilence) {
                        flushSpeech(keepTailOverlap = false)
                    }
                } else {
                    noiseFloor = noiseFloor * 0.94f + rms * 0.06f
                    pushPreRoll(floats)
                }
            }

            if (isSpeaking && (speechSamples.toFloat() / sampleRate) >= (cfg.maxChunkSec + 0.8f)) {
                flushSpeech(keepTailOverlap = true)
            }
        }

        if (speechSamples.toDouble() / sampleRate >= 0.4) {
            flushSpeech(keepTailOverlap = false)
        }
        resetBuffers()
    }

    private fun pushPreRoll(chunk: FloatArray) {
        preRoll.addLast(chunk)
        preRollSamples += chunk.size
        while (preRollSamples > maxPreRollSamples && preRoll.size > 1) {
            val dropped = preRoll.removeFirst()
            preRollSamples -= dropped.size
        }
    }

    private fun resetBuffers() {
        speechChunks.clear()
        speechSamples = 0
        speechPeakRms = 0f
        voicedFrames = 0
        isSpeaking = false
        onsetFrames = 0
        silenceStartMs = 0L
    }

    private fun flushSpeech(keepTailOverlap: Boolean) {
        if (speechChunks.isEmpty()) return

        val durationSec = speechSamples.toDouble() / sampleRate
        val peak = speechPeakRms
        val voiced = voicedFrames
        val chunks = speechChunks.toList()
        val totalLen = speechSamples

        val tail = if (keepTailOverlap) chunks.takeLast(3) else emptyList()
        resetBuffers()
        tail.forEach { pushPreRoll(it) }

        if (durationSec < 0.38 || peak < 0.009f || voiced < 3) {
            if (running.get()) mainHandler.post { onStateChange?.invoke("listening") }
            return
        }

        val merged = FloatArray(totalLen)
        var offset = 0
        for (c in chunks) {
            System.arraycopy(c, 0, merged, offset, c.size)
            offset += c.size
        }

        val normalized = normalizeSpeech(merged)
        val wavB64 = encodeWavBase64(normalized)

        val stillRunning = running.get()
        mainHandler.post {
            if (stillRunning) onStateChange?.invoke("listening")
            onChunk?.invoke(normalized, wavB64, durationSec)
        }
    }

    private fun normalizeSpeech(samples: FloatArray): FloatArray {
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        if (peak < 0.008f || peak >= 0.72f) return samples
        val gain = min(6.5f, 0.76f / peak)
        return FloatArray(samples.size) { i -> max(-1f, min(1f, samples[i] * gain)) }
    }

    private fun encodeWavBase64(samples: FloatArray): String {
        val dataBytes = samples.size * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1) // PCM
        buf.putShort(1) // Mono
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)

        for (s in samples) {
            val c = max(-1f, min(1f, s))
            val pcm = if (c < 0f) (c * 32768f).toInt().toShort() else (c * 32767f).toInt().toShort()
            buf.putShort(pcm)
        }
        return Base64.encodeToString(buf.array(), Base64.NO_WRAP)
    }

    private fun postError(msg: String) {
        mainHandler.post { onError?.invoke(msg) }
    }
}
