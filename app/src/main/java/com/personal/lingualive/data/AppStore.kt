package com.personal.lingualive.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.personal.lingualive.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

class AppStore(private val context: Context) {
    private val stateFile = File(context.filesDir, "lingua_live_state_v1.json")
    private val bgFile = File(context.filesDir, "custom_chat_bg.jpg")

    var activeProfileId by mutableStateOf(ModelProfile.defaultProfiles.first().id)
    var profiles by mutableStateOf(ModelProfile.defaultProfiles)
    var settings by mutableStateOf(AppSettings())
    var history by mutableStateOf<List<TranslationItem>>(emptyList())
    var favorites by mutableStateOf<List<TranslationItem>>(emptyList())
    var customBackgroundBitmap by mutableStateOf<Bitmap?>(null)

    init {
        load()
        if (bgFile.exists()) {
            customBackgroundBitmap = BitmapFactory.decodeFile(bgFile.absolutePath)
        }
    }

    val activeProfile: ModelProfile
        get() = profiles.firstOrNull { it.id == activeProfileId }
            ?: profiles.firstOrNull()
            ?: ModelProfile.defaultProfiles.first()

    val isLightTheme: Boolean
        get() = settings.bgType == ChatBackgroundType.WHITE

    val hasCustomBackground: Boolean
        get() = when (settings.bgType) {
            ChatBackgroundType.NONE, ChatBackgroundType.WHITE -> false
            ChatBackgroundType.CUSTOM -> customBackgroundBitmap != null
            else -> true
        }

    fun effectiveApiKey(profile: ModelProfile): String {
        val own = profile.apiKey.trim()
        if (own.isNotEmpty()) return own
        if (profile.provider == ModelProvider.GEMINI) {
            return profiles.firstOrNull {
                it.provider == ModelProvider.GEMINI && it.apiKey.trim().isNotEmpty()
            }?.apiKey?.trim().orEmpty()
        }
        return ""
    }

    fun selectProfile(id: String) {
        if (profiles.any { it.id == id }) {
            activeProfileId = id
            save()
        }
    }

    fun upsertProfile(profile: ModelProfile) {
        val list = profiles.toMutableList()
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx >= 0) list[idx] = profile else list.add(profile)

        val trimmedKey = profile.apiKey.trim()
        if (profile.provider == ModelProvider.GEMINI && trimmedKey.isNotEmpty()) {
            for (i in list.indices) {
                if (list[i].provider == ModelProvider.GEMINI && list[i].apiKey.trim().isEmpty()) {
                    list[i] = list[i].copy(apiKey = trimmedKey)
                }
            }
        }
        profiles = list
        activeProfileId = profile.id
        save()
    }

    fun deleteProfile(id: String) {
        if (profiles.size <= 1) return
        profiles = profiles.filterNot { it.id == id }
        if (activeProfileId == id) {
            activeProfileId = profiles.first().id
        }
        save()
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settings = transform(settings)
        save()
    }

    fun addHistory(item: TranslationItem) {
        val clean = item.copy(pending = false)
        val updated = listOf(clean) + history.filterNot { it.id == clean.id }
        history = updated.take(120)
        save()
    }

    fun isFavorite(item: TranslationItem): Boolean =
        favorites.any { it.sourceText == item.sourceText && it.primaryTranslation == item.primaryTranslation }

    fun toggleFavorite(item: TranslationItem): Boolean {
        val exists = isFavorite(item)
        favorites = if (exists) {
            favorites.filterNot { it.sourceText == item.sourceText && it.primaryTranslation == item.primaryTranslation }
        } else {
            (listOf(item.copy(pending = false)) + favorites).take(200)
        }
        save()
        return !exists
    }

    fun clearHistory() {
        history = emptyList()
        save()
    }

    fun clearFavorites() {
        favorites = emptyList()
        save()
    }

    fun saveCustomBackground(uri: Uri): Boolean {
        return try {
            val stream = context.contentResolver.openInputStream(uri) ?: return false
            val original = stream.use { BitmapFactory.decodeStream(it) } ?: return false
            val maxSide = max(original.width, original.height)
            val scaled = if (maxSide > 1440 && maxSide > 0) {
                val ratio = 1440f / maxSide.toFloat()
                Bitmap.createScaledBitmap(
                    original,
                    max(1, (original.width * ratio).roundToInt()),
                    max(1, (original.height * ratio).roundToInt()),
                    true
                )
            } else {
                original
            }
            FileOutputStream(bgFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            customBackgroundBitmap = BitmapFactory.decodeFile(bgFile.absolutePath) ?: scaled
            updateSettings { it.copy(bgType = ChatBackgroundType.CUSTOM) }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun removeCustomBackground() {
        if (bgFile.exists()) bgFile.delete()
        customBackgroundBitmap = null
        if (settings.bgType == ChatBackgroundType.CUSTOM) {
            updateSettings { it.copy(bgType = ChatBackgroundType.WHITE) }
        }
    }

    fun save() {
        try {
            val root = JSONObject()
            root.put("activeProfileId", activeProfileId)

            val profArr = JSONArray()
            profiles.forEach { p ->
                profArr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("provider", p.provider.name)
                    put("model", p.model)
                    put("baseUrl", p.baseUrl)
                    put("apiKey", p.apiKey)
                    put("thinkingLevel", p.thinkingLevel.name)
                    put("supportsAudio", p.supportsAudio)
                })
            }
            root.put("profiles", profArr)

            root.put("settings", JSONObject().apply {
                put("engineMode", settings.engineMode.name)
                put("defaultForeign", settings.defaultForeign.name)
                put("silenceMs", settings.silenceMs)
                put("maxChunkSec", settings.maxChunkSec.toDouble())
                put("vadThreshold", settings.vadThreshold.toDouble())
                put("ttsSpeed", settings.ttsSpeed.toDouble())
                put("bgType", settings.bgType.name)
                put("bgDim", settings.bgDim.toDouble())
                put("bgBlur", settings.bgBlur.toDouble())
                put("scenario", settings.scenario.name)
                put("glossary", settings.glossary)
                put("autoFallback", settings.autoFallback)
            })

            root.put("history", encodeItems(history))
            root.put("favorites", encodeItems(favorites))

            stateFile.writeText(root.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
            // ignore write errors
        }
    }

    private fun load() {
        if (!stateFile.exists()) return
        try {
            val root = JSONObject(stateFile.readText(Charsets.UTF_8))
            val profArr = root.optJSONArray("profiles")
            if (profArr != null && profArr.length() > 0) {
                val loaded = mutableListOf<ModelProfile>()
                for (i in 0 until profArr.length()) {
                    val o = profArr.getJSONObject(i)
                    loaded.add(
                        ModelProfile(
                            id = o.optString("id", "custom_$i"),
                            name = o.optString("name", "Model"),
                            provider = runCatching { ModelProvider.valueOf(o.optString("provider")) }
                                .getOrDefault(ModelProvider.GEMINI),
                            model = o.optString("model", "gemini-3.5-flash-lite"),
                            baseUrl = o.optString("baseUrl", ""),
                            apiKey = o.optString("apiKey", ""),
                            thinkingLevel = runCatching { ThinkingLevel.valueOf(o.optString("thinkingLevel")) }
                                .getOrDefault(ThinkingLevel.OFF),
                            supportsAudio = o.optBoolean("supportsAudio", true)
                        )
                    )
                }
                if (loaded.isNotEmpty()) profiles = loaded
            }

            activeProfileId = root.optString("activeProfileId", profiles.first().id)
            if (profiles.none { it.id == activeProfileId }) {
                activeProfileId = profiles.first().id
            }

            root.optJSONObject("settings")?.let { s ->
                settings = AppSettings(
                    engineMode = runCatching { EngineMode.valueOf(s.optString("engineMode")) }.getOrDefault(EngineMode.LOCAL),
                    defaultForeign = runCatching { ForeignLang.valueOf(s.optString("defaultForeign")) }.getOrDefault(ForeignLang.RU),
                    silenceMs = s.optInt("silenceMs", 550),
                    maxChunkSec = s.optDouble("maxChunkSec", 6.0).toFloat(),
                    vadThreshold = s.optDouble("vadThreshold", 0.018).toFloat(),
                    ttsSpeed = s.optDouble("ttsSpeed", 1.0).toFloat(),
                    bgType = runCatching { ChatBackgroundType.valueOf(s.optString("bgType")) }.getOrDefault(ChatBackgroundType.WHITE),
                    bgDim = s.optDouble("bgDim", 0.52).toFloat(),
                    bgBlur = s.optDouble("bgBlur", 0.0).toFloat(),
                    scenario = runCatching { TranslationScenario.valueOf(s.optString("scenario")) }.getOrDefault(TranslationScenario.DAILY),
                    glossary = s.optString("glossary", ""),
                    autoFallback = s.optBoolean("autoFallback", true)
                )
            }

            history = decodeItems(root.optJSONArray("history"))
            favorites = decodeItems(root.optJSONArray("favorites"))
        } catch (_: Exception) {
            // fallback to defaults
        }
    }

    private fun encodeItems(items: List<TranslationItem>): JSONArray {
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("createdAtMs", it.createdAtMs)
                put("mode", it.mode)
                put("elapsedSec", it.elapsedSec ?: "")
                put("sourceLang", it.sourceLang)
                put("sourceText", it.sourceText)
                put("primaryTarget", it.primaryTarget)
                put("primaryTranslation", it.primaryTranslation)
                put("zh", it.zh ?: "")
                put("ru", it.ru ?: "")
                put("en", it.en ?: "")
                put("ruStress", it.ruStress ?: "")
                put("notes", it.notes ?: "")
                val exArr = JSONArray()
                it.examples.forEach { ex -> exArr.put(ex) }
                put("examples", exArr)
            })
        }
        return arr
    }

    private fun decodeItems(arr: JSONArray?): List<TranslationItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<TranslationItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val exList = mutableListOf<String>()
            o.optJSONArray("examples")?.let { ea ->
                for (j in 0 until ea.length()) {
                    ea.optString(j)?.takeIf { it.isNotBlank() }?.let { exList.add(it) }
                }
            }
            out.add(
                TranslationItem(
                    id = o.optString("id", "h_$i"),
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                    mode = o.optString("mode", "listen"),
                    pending = false,
                    elapsedSec = o.optString("elapsedSec").takeIf { it.isNotBlank() },
                    sourceLang = o.optString("sourceLang", "OTHER"),
                    sourceText = o.optString("sourceText", ""),
                    primaryTarget = o.optString("primaryTarget", "ZH"),
                    primaryTranslation = o.optString("primaryTranslation", ""),
                    zh = o.optString("zh").takeIf { it.isNotBlank() },
                    ru = o.optString("ru").takeIf { it.isNotBlank() },
                    en = o.optString("en").takeIf { it.isNotBlank() },
                    ruStress = o.optString("ruStress").takeIf { it.isNotBlank() },
                    notes = o.optString("notes").takeIf { it.isNotBlank() },
                    examples = exList
                )
            )
        }
        return out
    }
}
