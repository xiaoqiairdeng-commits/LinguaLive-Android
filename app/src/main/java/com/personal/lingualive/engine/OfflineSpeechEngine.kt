package com.personal.lingualive.engine

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AsrResult(
    val text: String,
    val detectedLang: String // "ZH" | "RU" | "EN"
)

/**
 * Bundled 100% offline multilingual ASR powered by Sherpa-ONNX + Whisper-base (int8).
 * Loads directly from APK assets/whisper/ without Google Play Services or internet access.
 */
class OfflineSpeechEngine(private val context: Context) {
    private val mutex = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var loadedLanguageHint: String? = null

    fun isBundled(): Boolean {
        return try {
            val list = context.assets.list("whisper") ?: emptyArray()
            list.contains("base-encoder.int8.onnx") && list.contains("base-decoder.int8.onnx")
        } catch (_: Exception) {
            false
        }
    }

    suspend fun warmup(languageHint: String = "") = withContext(Dispatchers.Default) {
        mutex.withLock {
            ensureLoadedLocked(languageHint)
        }
    }

    suspend fun transcribe(samples16k: FloatArray, languageHint: String = ""): AsrResult =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val rec = ensureLoadedLocked(languageHint)
                val stream = rec.createStream()
                var rawText = ""
                var rawLang = ""
                stream.use { s ->
                    s.acceptWaveform(samples16k, 16000)
                    rec.decode(s)
                    val res = rec.getResult(s)
                    rawText = res.text.trim()
                    rawLang = res.lang.trim()
                }
                val clean = sanitizeWhisperHallucinations(rawText)
                val lang = resolveLanguageCode(clean, rawLang, languageHint)
                AsrResult(text = clean, detectedLang = lang)
            }
        }

    fun release() {
        try {
            recognizer?.release()
        } catch (_: Exception) {
        }
        recognizer = null
        loadedLanguageHint = null
    }

    private fun ensureLoadedLocked(languageHint: String): OfflineRecognizer {
        val current = recognizer
        if (current != null && loadedLanguageHint == languageHint) {
            return current
        }
        try {
            current?.release()
        } catch (_: Exception) {
        }

        val whisperCfg = OfflineWhisperModelConfig(
            encoder = "whisper/base-encoder.int8.onnx",
            decoder = "whisper/base-decoder.int8.onnx",
            language = languageHint, // "" enables Whisper multilingual auto-detection (ZH/RU/EN)
            task = "transcribe",
            tailPaddings = 1000
        )
        val modelCfg = OfflineModelConfig(
            whisper = whisperCfg,
            tokens = "whisper/base-tokens.txt",
            numThreads = 4,
            debug = false,
            modelType = "whisper"
        )
        val config = OfflineRecognizerConfig(modelConfig = modelCfg)
        val created = OfflineRecognizer(assetManager = context.assets, config = config)
        recognizer = created
        loadedLanguageHint = languageHint
        return created
    }

    private fun sanitizeWhisperHallucinations(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        // Strip bracketed non-speech artifacts like [Music], (coughing), etc.
        val stripped = trimmed
            .replace(Regex("""\[[^\]]*\]"""), "")
            .replace(Regex("""\([^)]*\)"""), "")
            .trim()
        val lower = stripped.lowercase()
        val hallucinationSet = setOf(
            "thank you.", "thank you", "thanks for watching.", "thanks for watching!",
            "subtitle by", "субтитры сделал", "продолжение следует...",
            "谢谢观看", "请不吝点赞", "字幕由", "you", "."
        )
        if (stripped.isEmpty() || hallucinationSet.contains(lower)) return ""
        return stripped
    }

    private fun resolveLanguageCode(text: String, whisperLang: String, hint: String): String {
        if (text.isNotEmpty()) {
            var cyrillic = 0
            var cjk = 0
            var latin = 0
            for (ch in text) {
                val code = ch.code
                when {
                    code in 0x0400..0x04FF -> cyrillic++
                    code in 0x4E00..0x9FFF -> cjk++
                    ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
                }
            }
            if (cyrillic >= 2 && cyrillic >= cjk) return "RU"
            if (cjk >= 1 && cjk >= cyrillic) return "ZH"
            if (latin >= 2 && cyrillic == 0 && cjk == 0) return "EN"
        }

        val combined = (whisperLang.ifBlank { hint }).lowercase()
        return when {
            combined.contains("ru") -> "RU"
            combined.contains("zh") || combined.contains("cn") -> "ZH"
            combined.contains("en") -> "EN"
            else -> "EN"
        }
    }
}
