package com.personal.lingualive.engine

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.personal.lingualive.data.AppStore
import com.personal.lingualive.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

class SessionController(
    context: Context,
    val store: AppStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val offlineSpeech = OfflineSpeechEngine(context.applicationContext)
    val offlineTranslator = OfflineTranslatorEngine(context.applicationContext)
    private val recorder = SmartAudioRecorder()
    private val tts = TtsManager(context.applicationContext)

    // Listen view
    var listenTargetMode by mutableStateOf(if (store.settings.defaultForeign == ForeignLang.EN) TargetMode.EN else TargetMode.RU)
    var listenAutoSpeak by mutableStateOf(false)
    val listenItems = mutableStateListOf<TranslationItem>()

    // Converse view
    var converseForeignLang by mutableStateOf(store.settings.defaultForeign)
    var converseAutoFollowed by mutableStateOf(false)
    var converseSplitMode by mutableStateOf(false)
    var converseAutoSpeak by mutableStateOf(true)
    val converseItems = mutableStateListOf<TranslationItem>()

    // Text view
    var textInput by mutableStateOf("")
    var textTargetMode by mutableStateOf(listenTargetMode)
    var textDetailed by mutableStateOf(false)
    var textTranslating by mutableStateOf(false)
    var lastTextResult by mutableStateOf<TranslationItem?>(null)

    // Offline ASR hint (default AUTO uses Whisper multilingual auto-detect!)
    var offlineListenHint by mutableStateOf(OfflineListenHint.AUTO)
    var offlineReady by mutableStateOf(false)
    var offlineLoading by mutableStateOf(false)

    // Live audio / UI state
    var activeMode by mutableStateOf<String?>(null) // "listen" | "converse"
    var isSpeakingDetected by mutableStateOf(false)
    var audioLevel by mutableFloatStateOf(0f)
    var speechSeconds by mutableStateOf(0.0)
    var statusText by mutableStateOf("")
    var refiningItemId by mutableStateOf<String?>(null)
    var toastMessage by mutableStateOf<String?>(null)

    private var toastJob: Job? = null

    val isLocalMode: Boolean
        get() = store.settings.engineMode == EngineMode.LOCAL

    val isRecordingListen: Boolean
        get() = activeMode == "listen"

    val isRecordingConverse: Boolean
        get() = activeMode == "converse"

    init {
        syncRecorderConfig()

        recorder.onLevel = { rms, speaking, sec ->
            audioLevel = rms
            isSpeakingDetected = speaking
            speechSeconds = sec
            if (speaking) {
                statusText = if (activeMode == "listen") "检测到说话，实时收音中..." else "正在收音，停顿后自动翻译..."
            }
        }

        recorder.onStateChange = { state ->
            when (state) {
                "listening" -> {
                    isSpeakingDetected = false
                    statusText = idleListeningStatus(activeMode ?: "listen")
                }
                "speaking" -> {
                    isSpeakingDetected = true
                    statusText = "检测到人声..."
                }
                "idle" -> {
                    isSpeakingDetected = false
                    audioLevel = 0f
                    speechSeconds = 0.0
                }
            }
        }

        recorder.onError = { msg ->
            showToast(msg, 3500L)
            stopRecording()
        }

        recorder.onChunk = { samples, wavBase64, _ ->
            val mode = activeMode
            if (mode != null) {
                scope.launch {
                    if (isLocalMode) {
                        handleOfflineAudioChunk(mode, samples)
                    } else {
                        handleCloudAudioChunk(mode, wavBase64)
                    }
                }
            }
        }

        tts.onSpeakingStateChanged = { speaking ->
            if (activeMode != null) {
                recorder.setPaused(speaking)
                statusText = if (speaking) "正在语音播报..." else idleListeningStatus(activeMode ?: "listen")
            }
        }
    }

    fun syncRecorderConfig() {
        val s = store.settings
        recorder.updateConfig(
            RecorderConfig(
                vadThreshold = s.vadThreshold,
                silenceMs = s.silenceMs,
                maxChunkSec = s.maxChunkSec
            )
        )
    }

    fun setEngineMode(mode: EngineMode) {
        if (store.settings.engineMode == mode) return
        if (activeMode != null) stopRecording()
        store.updateSettings { it.copy(engineMode = mode) }
        showToast(if (mode == EngineMode.LOCAL) "已切至本地离线模式 · 断网可用" else "已切至云端 AI 模式")
    }

    fun showToast(msg: String, durationMs: Long = 2400L) {
        toastJob?.cancel()
        toastMessage = msg
        toastJob = scope.launch {
            delay(durationMs)
            toastMessage = null
        }
    }

    fun toggleRecording(mode: String) {
        if (activeMode == mode) {
            stopRecording()
            return
        }
        startRecording(mode)
    }

    fun startRecording(mode: String) {
        if (activeMode != null) stopRecording()
        syncRecorderConfig()

        if (isLocalMode) {
            if (!offlineSpeech.isBundled() || !offlineTranslator.isBundled()) {
                showToast("内置离线包不完整，请先切换云端模式或重新安装完整 APK。", 3600L)
                return
            }
            activeMode = mode
            if (!offlineReady) {
                offlineLoading = true
                statusText = "正在加载内置离线语音包（首次约2秒）..."
                scope.launch {
                    try {
                        offlineSpeech.warmup(offlineListenHint.whisperLang)
                        offlineReady = true
                        offlineLoading = false
                        if (activeMode == mode) {
                            recorder.start()
                        }
                    } catch (e: Exception) {
                        offlineLoading = false
                        activeMode = null
                        statusText = ""
                        showToast("离线语音引擎加载失败：${e.localizedMessage}", 3600L)
                    }
                }
            } else {
                statusText = "正在开启麦克风..."
                recorder.start()
            }
            return
        }

        // Cloud mode
        val profile = store.activeProfile
        val key = store.effectiveApiKey(profile)
        if (key.isEmpty()) {
            showToast("请先在「设置」填入 API Key，或切至本地离线模式。", 3200L)
            return
        }
        if (!profile.supportsAudio) {
            showToast("当前模型仅支持文本，请切为 Gemini 音频模型或本地离线模式。", 3400L)
            return
        }
        CloudTranslationApi.prewarmConnection(profile)
        activeMode = mode
        statusText = "正在开启麦克风..."
        recorder.start()
    }

    fun stopRecording() {
        tts.stopAll()
        recorder.stop()
        activeMode = null
        statusText = ""
        audioLevel = 0f
        speechSeconds = 0.0
        isSpeakingDetected = false
    }

    fun forceFlush() {
        if (activeMode != null) recorder.flushNow()
    }

    fun speak(text: String, lang: String) {
        tts.speakImmediately(text, lang, store.settings.ttsSpeed)
    }

    fun clearCurrentTab(tab: AppTab) {
        when (tab) {
            AppTab.LISTEN -> {
                listenItems.clear()
                showToast("已清空听译记录")
            }
            AppTab.CONVERSE -> {
                converseItems.clear()
                showToast("已清空对话记录")
            }
            AppTab.TEXT -> {
                textInput = ""
                lastTextResult = null
            }
            AppTab.SETTINGS -> {}
        }
    }

    fun exportText(tab: AppTab): String? {
        val list = if (tab == AppTab.CONVERSE) converseItems else listenItems
        val valid = list.filter { !it.pending && it.sourceText.isNotBlank() }
        if (valid.isEmpty()) return null
        return valid.joinToString("\n\n") {
            "[${it.sourceLang} -> ${it.primaryTarget}]\n${it.sourceText}\n${it.primaryTranslation}"
        }
    }

    fun refineItem(item: TranslationItem, mode: String) {
        if (refiningItemId != null) return
        val profile = store.activeProfile
        val key = store.effectiveApiKey(profile)
        if (key.isEmpty()) {
            showToast("云端精修需先在「设置」页填入 Google API Key。", 3200L)
            return
        }
        refiningItemId = item.id
        scope.launch {
            val started = System.currentTimeMillis()
            try {
                val list = if (mode == "converse") converseItems else listenItems
                val idx = list.indexOfFirst { it.id == item.id }.takeIf { it >= 0 } ?: list.size
                val ctx = list.take(idx).filter { !it.pending }.takeLast(3)
                val res = CloudTranslationApi.refineSubtitle(profile, key, store.settings, item, ctx)
                val elapsed = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - started) / 1000.0)
                val updated = item.copy(
                    elapsedSec = elapsed,
                    primaryTarget = res.primaryTarget.ifBlank { item.primaryTarget },
                    primaryTranslation = res.primaryTranslation.ifBlank { item.primaryTranslation },
                    ruStress = res.ruStress ?: item.ruStress,
                    notes = res.notes ?: item.notes,
                    examples = if (res.examples.isNotEmpty()) res.examples else item.examples
                )
                replaceItem(updated, mode)
                store.addHistory(updated)
                showToast("云端精修完成 · ${elapsed}s")
            } catch (e: Exception) {
                showToast(CloudTranslationApi.friendlyError(e), 3400L)
            } finally {
                refiningItemId = null
            }
        }
    }

    fun translateInputText() {
        val trimmed = textInput.trim()
        if (trimmed.isEmpty()) {
            showToast("请先输入需要翻译的内容")
            return
        }
        textTranslating = true
        scope.launch {
            val started = System.currentTimeMillis()
            try {
                if (isLocalMode && !textDetailed) {
                    val srcLang = OfflineTranslatorEngine.detectLanguageCode(trimmed)
                    val target = resolveOfflineTarget(srcLang, "text", textTargetMode)
                    var zhOut: String? = null
                    var ruOut: String? = null
                    var enOut: String? = null
                    val primaryTrans: String

                    if (textTargetMode == TargetMode.TRILINGUAL) {
                        zhOut = if (srcLang == "ZH") trimmed else offlineTranslator.translate(trimmed, srcLang, "ZH")
                        ruOut = if (srcLang == "RU") trimmed else offlineTranslator.translate(trimmed, srcLang, "RU")
                        enOut = if (srcLang == "EN") trimmed else offlineTranslator.translate(trimmed, srcLang, "EN")
                        primaryTrans = when (target) {
                            "ZH" -> zhOut
                            "RU" -> ruOut
                            else -> enOut
                        }
                    } else {
                        primaryTrans = offlineTranslator.translate(trimmed, srcLang, target)
                    }
                    val elapsed = String.format(Locale.US, "%.2f", (System.currentTimeMillis() - started) / 1000.0)
                    val item = TranslationItem(
                        id = "ltxt_${UUID.randomUUID().toString().take(8)}",
                        mode = "text",
                        pending = false,
                        elapsedSec = elapsed,
                        sourceLang = srcLang,
                        sourceText = trimmed,
                        primaryTarget = target,
                        primaryTranslation = primaryTrans,
                        zh = zhOut,
                        ru = ruOut,
                        en = enOut
                    )
                    lastTextResult = item
                    store.addHistory(item)
                } else {
                    val profile = store.activeProfile
                    val key = store.effectiveApiKey(profile)
                    val res = CloudTranslationApi.translate(
                        profile = profile,
                        resolvedApiKey = key,
                        settings = store.settings,
                        mode = "text",
                        targetMode = textTargetMode,
                        lastForeignLang = store.settings.defaultForeign,
                        detailed = textDetailed,
                        audioBase64 = null,
                        text = trimmed,
                        context = emptyList()
                    )
                    val elapsed = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - started) / 1000.0)
                    if (res.empty) {
                        showToast("未识别到可翻译内容")
                    } else {
                        val item = TranslationItem(
                            id = "txt_${UUID.randomUUID().toString().take(8)}",
                            mode = "text",
                            pending = false,
                            elapsedSec = elapsed,
                            sourceLang = res.sourceLang,
                            sourceText = res.sourceText.ifBlank { trimmed },
                            primaryTarget = res.primaryTarget,
                            primaryTranslation = res.primaryTranslation,
                            zh = res.zh,
                            ru = res.ru,
                            en = res.en,
                            ruStress = res.ruStress,
                            notes = res.notes,
                            examples = res.examples
                        )
                        lastTextResult = item
                        store.addHistory(item)
                    }
                }
            } catch (e: Exception) {
                showToast(CloudTranslationApi.friendlyError(e), 3500L)
            } finally {
                textTranslating = false
            }
        }
    }

    fun release() {
        stopRecording()
        tts.release()
        offlineSpeech.release()
        offlineTranslator.release()
    }

    private fun idleListeningStatus(mode: String): String {
        return if (isLocalMode) {
            "本地离线 · ${offlineListenHint.shortBadge}中..."
        } else {
            if (mode == "listen") "云端聆听 · 中 / 俄 / 英" else "双向监听中，直接说话即可..."
        }
    }

    private fun resolveOfflineTarget(sourceLang: String, mode: String, targetMode: TargetMode): String {
        val src = sourceLang.uppercase()
        if (src == "RU" || src == "EN") return "ZH"
        if (mode == "converse") return converseForeignLang.code
        return when (targetMode) {
            TargetMode.RU -> "RU"
            TargetMode.EN -> "EN"
            TargetMode.ZH -> "ZH"
            TargetMode.TRILINGUAL -> store.settings.defaultForeign.code
        }
    }

    private suspend fun handleOfflineAudioChunk(mode: String, samples: FloatArray) {
        val id = "off_${UUID.randomUUID().toString().take(8)}"
        addPlaceholder(TranslationItem.placeholder(id, mode, "正在离线识别语音..."), mode)

        val started = System.currentTimeMillis()
        try {
            val asr = offlineSpeech.transcribe(samples, offlineListenHint.whisperLang)
            if (asr.text.isBlank()) {
                removeItem(id, mode)
                return
            }

            val srcLang = asr.detectedLang
            val viewMode = if (mode == "listen") listenTargetMode else TargetMode.RU
            val targetLang = resolveOfflineTarget(srcLang, mode, viewMode)

            // Immediately show recognized transcript while local ONNX translates
            replaceItem(
                TranslationItem(
                    id = id,
                    mode = mode,
                    pending = true,
                    sourceLang = srcLang,
                    sourceText = asr.text,
                    primaryTarget = targetLang,
                    primaryTranslation = ""
                ),
                mode
            )

            var zhOut: String? = null
            var ruOut: String? = null
            var enOut: String? = null
            val translated: String

            if (mode == "listen" && listenTargetMode == TargetMode.TRILINGUAL) {
                zhOut = if (srcLang == "ZH") asr.text else offlineTranslator.translate(asr.text, srcLang, "ZH")
                ruOut = if (srcLang == "RU") asr.text else offlineTranslator.translate(asr.text, srcLang, "RU")
                enOut = if (srcLang == "EN") asr.text else offlineTranslator.translate(asr.text, srcLang, "EN")
                translated = when (targetLang) {
                    "ZH" -> zhOut
                    "RU" -> ruOut
                    else -> enOut
                }
            } else {
                translated = offlineTranslator.translate(asr.text, srcLang, targetLang)
            }

            val elapsed = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - started) / 1000.0)
            val entry = TranslationItem(
                id = id,
                mode = mode,
                pending = false,
                elapsedSec = elapsed,
                sourceLang = srcLang,
                sourceText = asr.text,
                primaryTarget = targetLang,
                primaryTranslation = translated.ifBlank { asr.text },
                zh = zhOut,
                ru = ruOut,
                en = enOut
            )
            replaceItem(entry, mode)
            store.addHistory(entry)
            handlePostTranslationActions(entry, mode)
        } catch (e: Exception) {
            removeItem(id, mode)
            showToast("离线处理失败：${e.localizedMessage ?: "未知错误"}", 3400L)
        }
    }

    private suspend fun handleCloudAudioChunk(mode: String, wavBase64: String) {
        val id = "cld_${UUID.randomUUID().toString().take(8)}"
        addPlaceholder(TranslationItem.placeholder(id, mode, "正在识别并翻译..."), mode)

        val list = if (mode == "listen") listenItems else converseItems
        val ctx = list.filter { !it.pending && it.sourceText.isNotBlank() }.takeLast(3)
        val profile = store.activeProfile
        val key = store.effectiveApiKey(profile)

        val started = System.currentTimeMillis()
        try {
            val res = CloudTranslationApi.translate(
                profile = profile,
                resolvedApiKey = key,
                settings = store.settings,
                mode = mode,
                targetMode = if (mode == "listen") listenTargetMode else TargetMode.RU,
                lastForeignLang = converseForeignLang,
                detailed = false,
                audioBase64 = wavBase64,
                audioMimeType = "audio/wav",
                text = null,
                context = ctx,
                onPartial = { partial ->
                    scope.launch { applyPartial(partial, id, mode) }
                }
            )
            val elapsed = String.format(Locale.US, "%.1f", (System.currentTimeMillis() - started) / 1000.0)
            if (res.empty || (res.sourceText.isBlank() && res.primaryTranslation.isBlank())) {
                removeItem(id, mode)
                return
            }
            val entry = TranslationItem(
                id = id,
                mode = mode,
                pending = false,
                elapsedSec = elapsed,
                sourceLang = res.sourceLang,
                sourceText = res.sourceText,
                primaryTarget = res.primaryTarget,
                primaryTranslation = res.primaryTranslation,
                zh = res.zh,
                ru = res.ru,
                en = res.en,
                ruStress = res.ruStress,
                notes = res.notes,
                examples = res.examples
            )
            replaceItem(entry, mode)
            store.addHistory(entry)
            handlePostTranslationActions(entry, mode)
        } catch (e: Exception) {
            removeItem(id, mode)
            showToast(CloudTranslationApi.friendlyError(e), 3500L)
        }
    }

    private fun handlePostTranslationActions(entry: TranslationItem, mode: String) {
        if (mode == "converse") {
            if (entry.sourceLang == "RU") {
                converseForeignLang = ForeignLang.RU
                converseAutoFollowed = true
            } else if (entry.sourceLang == "EN") {
                converseForeignLang = ForeignLang.EN
                converseAutoFollowed = true
            }
            if (converseAutoSpeak && entry.primaryTranslation.isNotBlank()) {
                tts.enqueue(entry.primaryTranslation, entry.primaryTarget, store.settings.ttsSpeed)
            }
        } else if (mode == "listen" && listenAutoSpeak && entry.primaryTranslation.isNotBlank()) {
            tts.enqueue(entry.primaryTranslation, entry.primaryTarget, store.settings.ttsSpeed)
        }
    }

    private fun addPlaceholder(item: TranslationItem, mode: String) {
        if (mode == "listen") listenItems.add(item) else converseItems.add(item)
    }

    private fun applyPartial(p: PartialTranslation, id: String, mode: String) {
        val list = if (mode == "listen") listenItems else converseItems
        val idx = list.indexOfFirst { it.id == id && it.pending }
        if (idx < 0) return
        val cur = list[idx]
        list[idx] = cur.copy(
            sourceLang = p.sourceLang?.uppercase() ?: cur.sourceLang,
            sourceText = p.sourceText ?: cur.sourceText,
            primaryTarget = p.primaryTarget?.uppercase() ?: cur.primaryTarget,
            primaryTranslation = p.primaryTranslation ?: cur.primaryTranslation
        )
    }

    private fun replaceItem(item: TranslationItem, mode: String) {
        val list = if (mode == "listen") listenItems else converseItems
        val idx = list.indexOfFirst { it.id == item.id }
        if (idx >= 0) list[idx] = item
    }

    private fun removeItem(id: String, mode: String) {
        val list = if (mode == "listen") listenItems else converseItems
        list.removeAll { it.id == id }
    }
}
