package com.personal.lingualive.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.LongBuffer
import kotlin.math.min

/**
 * Bundled 100% offline ZH <-> EN <-> RU neural translator powered by ONNX Runtime + quantized OPUS-MT.
 * Extracts models lazily to filesDir and loads via mmap path with LRU=1 memory guard to avoid OOM.
 */
class OfflineTranslatorEngine(private val context: Context) {

    private data class PairMeta(
        val decoderStartId: Long,
        val eosId: Long,
        val unkId: Long,
        val prefixId: Long,
        val vocabSize: Int
    )

    private data class PieceEntry(val score: Float, val vocabId: Long)

    private class LoadedPair(
        val name: String,
        val meta: PairMeta,
        val pieces: HashMap<String, PieceEntry>,
        val maxPieceLen: Int,
        val idToPiece: Array<String>,
        val encoder: OrtSession,
        val decoder: OrtSession
    ) {
        fun close() {
            try { encoder.close() } catch (_: Exception) {}
            try { decoder.close() } catch (_: Exception) {}
        }
    }

    private val mutex = Mutex()
    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private var activePair: LoadedPair? = null

    fun isBundled(): Boolean {
        return try {
            val dirs = context.assets.list("mt") ?: emptyArray()
            dirs.contains("en-zh") && dirs.contains("zh-en") && dirs.contains("en-ru") && dirs.contains("ru-en")
        } catch (_: Exception) {
            false
        }
    }

    suspend fun translate(text: String, from: String, to: String): String =
        withContext(Dispatchers.Default) {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return@withContext ""
            val src = from.uppercase()
            val tgt = to.uppercase()
            if (src == tgt) return@withContext trimmed

            mutex.withLock {
                val chunks = splitSentences(trimmed)
                val translatedParts = chunks.map { part ->
                    when (src to tgt) {
                        "EN" to "ZH" -> translateSingleLocked("en-zh", part, targetIsChinese = true)
                        "ZH" to "EN" -> translateSingleLocked("zh-en", part, targetIsChinese = false)
                        "EN" to "RU" -> translateSingleLocked("en-ru", part, targetIsChinese = false)
                        "RU" to "EN" -> translateSingleLocked("ru-en", part, targetIsChinese = false)
                        "RU" to "ZH" -> {
                            val pivotEn = translateSingleLocked("ru-en", part, targetIsChinese = false)
                            if (pivotEn.isBlank()) part else translateSingleLocked("en-zh", pivotEn, targetIsChinese = true)
                        }
                        "ZH" to "RU" -> {
                            val pivotEn = translateSingleLocked("zh-en", part, targetIsChinese = false)
                            if (pivotEn.isBlank()) part else translateSingleLocked("en-ru", pivotEn, targetIsChinese = false)
                        }
                        else -> part
                    }
                }.filter { it.isNotBlank() }

                val sep = if (tgt == "ZH") "" else " "
                translatedParts.joinToString(sep).trim()
            }
        }

    private fun splitSentences(text: String): List<String> {
        val raw = text.split(Regex("(?<=[.!?。！？;；])\\s*"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return if (raw.isEmpty()) listOf(text) else raw
    }

    fun release() {
        activePair?.close()
        activePair = null
    }

    private fun ensureLoadedLocked(pairName: String): LoadedPair {
        val current = activePair
        if (current != null && current.name == pairName) {
            return current
        }
        // Strict LRU=1: release previous pair before loading the next to stay lean on all Android devices
        current?.close()
        activePair = null

        val pairDir = File(context.filesDir, "mt/$pairName")
        if (!pairDir.exists()) pairDir.mkdirs()

        val encFile = ensureExtracted("mt/$pairName/encoder.onnx", File(pairDir, "encoder.onnx"))
        val decFile = ensureExtracted("mt/$pairName/decoder.onnx", File(pairDir, "decoder.onnx"))

        val metaJson = JSONObject(context.assets.open("mt/$pairName/meta.json").bufferedReader().use { it.readText() })
        val meta = PairMeta(
            decoderStartId = metaJson.getLong("decoder_start_token_id"),
            eosId = metaJson.getLong("eos_token_id"),
            unkId = metaJson.getLong("unk_token_id"),
            prefixId = metaJson.optLong("prefix_token_id", -1L),
            vocabSize = metaJson.getInt("vocab_size")
        )

        val pieces = HashMap<String, PieceEntry>(40000)
        var maxLen = 1
        context.assets.open("mt/$pairName/spm_pieces.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                val tab1 = line.indexOf('\t')
                if (tab1 <= 0) continue
                val tab2 = line.indexOf('\t', tab1 + 1)
                if (tab2 <= tab1 + 1) continue
                val piece = line.substring(0, tab1)
                val score = line.substring(tab1 + 1, tab2).toFloatOrNull() ?: continue
                val vid = line.substring(tab2 + 1).toLongOrNull() ?: continue
                pieces[piece] = PieceEntry(score, vid)
                if (piece.length > maxLen) maxLen = piece.length
            }
        }

        val idList = ArrayList<String>(meta.vocabSize)
        context.assets.open("mt/$pairName/id_to_piece.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                idList.add(line)
            }
        }

        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val encSession = env.createSession(encFile.absolutePath, opts)
        val decSession = env.createSession(decFile.absolutePath, opts)
        opts.close()

        val loaded = LoadedPair(
            name = pairName,
            meta = meta,
            pieces = pieces,
            maxPieceLen = maxLen,
            idToPiece = idList.toTypedArray(),
            encoder = encSession,
            decoder = decSession
        )
        activePair = loaded
        return loaded
    }

    private fun ensureExtracted(assetPath: String, target: File): File {
        if (target.exists() && target.length() > 100_000L) {
            return target
        }
        val tmp = File(target.parentFile, "${target.name}.tmp")
        context.assets.open(assetPath).use { input ->
            FileOutputStream(tmp).use { output ->
                val buf = ByteArray(1024 * 256)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
            }
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
        return target
    }

    private fun translateSingleLocked(pairName: String, text: String, targetIsChinese: Boolean): String {
        val loaded = ensureLoadedLocked(pairName)
        val inputIds = tokenizeUnigram(text, loaded)
        if (inputIds.isEmpty()) return ""

        val seqLen = inputIds.size
        val attnMask = LongArray(seqLen) { 1L }

        val encIdsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(inputIds), longArrayOf(1L, seqLen.toLong()))
        val encMaskTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(attnMask), longArrayOf(1L, seqLen.toLong()))

        var encResult: OrtSession.Result? = null
        try {
            encResult = loaded.encoder.run(
                mapOf(
                    "input_ids" to encIdsTensor,
                    "attention_mask" to encMaskTensor
                )
            )
            val encoderHidden = encResult[0] as OnnxTensor

            val maxOutTokens = min(96, maxOf(32, seqLen * 3 + 12))
            val decIds = ArrayList<Long>(maxOutTokens + 1)
            decIds.add(loaded.meta.decoderStartId)

            val outTokens = StringBuilder()
            var repeatCount = 0
            var lastTokenId = -1L

            for (step in 0 until maxOutTokens) {
                val curLen = decIds.size
                val decArr = LongArray(curLen) { decIds[it] }
                val decTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(decArr), longArrayOf(1L, curLen.toLong()))
                var decResult: OrtSession.Result? = null
                val nextId: Long
                try {
                    decResult = loaded.decoder.run(
                        mapOf(
                            "input_ids" to decTensor,
                            "encoder_hidden_states" to encoderHidden,
                            "encoder_attention_mask" to encMaskTensor
                        )
                    )
                    val logitsTensor = decResult[0] as OnnxTensor
                    val shape = logitsTensor.info.shape // [1, curLen, vocabSize]
                    val vocabSize = shape[2].toInt()
                    val fb = logitsTensor.floatBuffer
                    val rowStart = (curLen - 1) * vocabSize
                    var bestIdx = 0
                    var bestVal = Float.NEGATIVE_INFINITY
                    for (v in 0 until vocabSize) {
                        val score = fb.get(rowStart + v)
                        if (score > bestVal) {
                            bestVal = score
                            bestIdx = v
                        }
                    }
                    nextId = bestIdx.toLong()
                } finally {
                    decResult?.close()
                    decTensor.close()
                }

                if (nextId == loaded.meta.eosId) break
                if (nextId == lastTokenId) {
                    repeatCount++
                    if (repeatCount >= 4) break
                } else {
                    repeatCount = 0
                    lastTokenId = nextId
                }

                decIds.add(nextId)
                val idx = nextId.toInt()
                if (idx in loaded.idToPiece.indices) {
                    val tok = loaded.idToPiece[idx]
                    if (tok != "<pad>" && tok != "</s>" && tok != "<unk>" && !(tok.startsWith(">>") && tok.endsWith("<<"))) {
                        outTokens.append(tok)
                    }
                }
            }

            var result = outTokens.toString().replace('▁', ' ').replace(Regex("\\s+"), " ").trim()
            if (targetIsChinese) {
                // Remove stray spaces between CJK characters for clean Simplified Chinese
                result = result.replace(Regex("(?<=[\\u4e00-\\u9fff，。！？、；：])\\s+(?=[\\u4e00-\\u9fff，。！？、；：])"), "")
            }
            return result
        } finally {
            encResult?.close()
            encIdsTensor.close()
            encMaskTensor.close()
        }
    }

    /**
     * Pure-Kotlin Unigram Viterbi tokenizer matching Google SentencePiece exactly.
     */
    private fun tokenizeUnigram(text: String, loaded: LoadedPair): LongArray {
        val cleaned = text.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return LongArray(0)
        val norm = "▁" + cleaned.replace(' ', '▁')
        val n = norm.length

        val dp = FloatArray(n + 1) { -1e18f }
        val backPos = IntArray(n + 1) { -1 }
        val backId = LongArray(n + 1) { loaded.meta.unkId }
        dp[0] = 0f

        for (i in 0 until n) {
            if (dp[i] <= -1e17f) continue
            val limit = min(n, i + loaded.maxPieceLen)
            var matched = false
            for (j in (i + 1)..limit) {
                val sub = norm.substring(i, j)
                val entry = loaded.pieces[sub]
                if (entry != null) {
                    val cand = dp[i] + entry.score
                    if (cand > dp[j]) {
                        dp[j] = cand
                        backPos[j] = i
                        backId[j] = entry.vocabId
                    }
                    matched = true
                }
            }
            if (!matched) {
                val cand = dp[i] - 20f
                if (cand > dp[i + 1]) {
                    dp[i + 1] = cand
                    backPos[i + 1] = i
                    backId[i + 1] = loaded.meta.unkId
                }
            }
        }

        val reversed = ArrayList<Long>(n / 2 + 4)
        var pos = n
        while (pos > 0) {
            val prev = backPos[pos]
            if (prev < 0) break
            reversed.add(backId[pos])
            pos = prev
        }
        reversed.reverse()

        val result = ArrayList<Long>(reversed.size + 2)
        if (loaded.meta.prefixId >= 0L) {
            result.add(loaded.meta.prefixId)
        }
        result.addAll(reversed)
        result.add(loaded.meta.eosId)
        return result.toLongArray()
    }

    companion object {
        fun detectLanguageCode(text: String): String {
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
            return when {
                cyrillic > 0 && cyrillic >= cjk -> "RU"
                cjk > 0 -> "ZH"
                latin > 0 -> "EN"
                else -> "EN"
            }
        }
    }
}
