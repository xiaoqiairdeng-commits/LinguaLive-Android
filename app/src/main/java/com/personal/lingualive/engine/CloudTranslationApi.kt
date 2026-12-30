package com.personal.lingualive.engine

import com.personal.lingualive.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class ApiException(message: String, val statusCode: Int = 0) : Exception(message)

data class TestResult(
    val ok: Boolean,
    val latencyMs: Long,
    val sample: String,
    val error: String? = null
)

object CloudTranslationApi {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    fun prewarmConnection(profile: ModelProfile) {
        val root = when (profile.provider) {
            ModelProvider.GEMINI -> normalizeRoot(profile.baseUrl, "https://generativelanguage.googleapis.com")
            ModelProvider.OPENAI -> normalizeRoot(profile.baseUrl, "https://api.openai.com/v1")
        }
        Thread {
            try {
                val req = Request.Builder().url(root).head().build()
                client.newCall(req).execute().close()
            } catch (_: Exception) {
            }
        }.start()
    }

    suspend fun translate(
        profile: ModelProfile,
        resolvedApiKey: String,
        settings: AppSettings,
        mode: String,
        targetMode: TargetMode,
        lastForeignLang: ForeignLang,
        detailed: Boolean,
        audioBase64: String?,
        audioMimeType: String = "audio/wav",
        text: String?,
        context: List<TranslationItem>,
        onPartial: ((PartialTranslation) -> Unit)? = null
    ): TranslationResponse = withContext(Dispatchers.IO) {
        val apiKey = resolvedApiKey.trim()
        if (apiKey.isEmpty()) throw ApiException("请先在「设置」页填入 API Key，或切至本地离线模式。")
        if (audioBase64 != null && !profile.supportsAudio) {
            throw ApiException("当前模型仅支持文本，请切换为 Gemini 原生音频模型或本地离线模式。")
        }
        if (audioBase64 == null && text.isNullOrBlank()) {
            return@withContext TranslationResponse(empty = true)
        }

        val compact = !detailed && targetMode != TargetMode.TRILINGUAL
        val prompt = buildSystemPrompt(mode, targetMode, settings, lastForeignLang, detailed, compact, context)

        var res = when (profile.provider) {
            ModelProvider.GEMINI -> callGeminiWithFallback(
                profile, apiKey, settings.autoFallback, prompt, compact, audioBase64, audioMimeType, text, onPartial
            )
            ModelProvider.OPENAI -> callOpenAi(profile, apiKey, prompt, text.orEmpty())
        }

        // Safety net: never leave foreign speech untranslated as RU->RU or EN->EN
        if (!res.empty && targetMode != TargetMode.TRILINGUAL && res.sourceText.isNotBlank()) {
            val src = res.sourceLang.uppercase()
            val tgt = res.primaryTarget.uppercase()
            if ((src == "RU" || src == "EN") && (tgt == src || res.sourceText.equals(res.primaryTranslation, ignoreCase = true))) {
                runCatching { repairToChinese(profile, apiKey, src, res.sourceText) }.getOrNull()?.let { fixed ->
                    res = res.copy(primaryTarget = "ZH", primaryTranslation = fixed)
                }
            }
        }
        res
    }

    suspend fun refineSubtitle(
        profile: ModelProfile,
        resolvedApiKey: String,
        settings: AppSettings,
        item: TranslationItem,
        context: List<TranslationItem>
    ): TranslationResponse = withContext(Dispatchers.IO) {
        val apiKey = resolvedApiKey.trim()
        if (apiKey.isEmpty()) throw ApiException("云端精修需要先在「设置」页填入 Google API Key。")

        val refineProfile = if (profile.provider == ModelProvider.GEMINI && profile.model.lowercase().contains("lite")) {
            profile.copy(model = "gemini-3.8-flash", thinkingLevel = ThinkingLevel.LOW)
        } else {
            profile
        }

        val target = when (item.primaryTarget.uppercase()) {
            "RU" -> TargetMode.RU
            "EN" -> TargetMode.EN
            else -> TargetMode.ZH
        }
        val prompt = buildSystemPrompt("text", target, settings, settings.defaultForeign, detailed = true, compact = false, contextItems = context)
        val input = "[${item.sourceLang}] ${item.sourceText}"

        when (refineProfile.provider) {
            ModelProvider.GEMINI -> callGeminiWithFallback(refineProfile, apiKey, true, prompt, false, null, "audio/wav", input, null)
            ModelProvider.OPENAI -> callOpenAi(refineProfile, apiKey, prompt, input)
        }
    }

    suspend fun testConnection(profile: ModelProfile, resolvedApiKey: String): TestResult =
        withContext(Dispatchers.IO) {
            val apiKey = resolvedApiKey.trim()
            if (apiKey.isEmpty()) return@withContext TestResult(false, 0L, "", "请先填写 API Key")
            val started = System.currentTimeMillis()
            try {
                val sample = when (profile.provider) {
                    ModelProvider.GEMINI -> {
                        val root = normalizeRoot(profile.baseUrl, "https://generativelanguage.googleapis.com")
                        val model = profile.model.ifBlank { "gemini-3.5-flash-lite" }
                        val url = "$root/v1beta/models/${enc(model)}:generateContent?key=${enc(apiKey)}"
                        val genCfg = JSONObject().apply {
                            put("maxOutputTokens", 24)
                            put("temperature", 0.0)
                            buildThinkingConfig(model, ThinkingLevel.OFF)?.let { put("thinkingConfig", it) }
                        }
                        val payload = JSONObject().apply {
                            put("contents", JSONArray().put(JSONObject().apply {
                                put("role", "user")
                                put("parts", JSONArray().put(JSONObject().put("text", "Translate \"Привет\" to Chinese. Reply with translation only.")))
                            }))
                            put("generationConfig", genCfg)
                        }
                        val body = try {
                            postJson(url, payload, emptyMap())
                        } catch (e: ApiException) {
                            if (e.statusCode == 400) {
                                payload.put("generationConfig", JSONObject().put("maxOutputTokens", 24).put("temperature", 0.0))
                                postJson(url, payload, emptyMap())
                            } else throw e
                        }
                        extractGeminiText(body).trim()
                    }
                    ModelProvider.OPENAI -> {
                        val root = normalizeRoot(profile.baseUrl, "https://api.openai.com/v1")
                        val url = if (root.endsWith("/chat/completions")) root else "$root/chat/completions"
                        val payload = JSONObject().apply {
                            put("model", profile.model.ifBlank { "deepseek-chat" })
                            put("max_tokens", 24)
                            put("messages", JSONArray().put(JSONObject().apply {
                                put("role", "user")
                                put("content", "Translate \"Привет\" to Chinese. Reply with translation only.")
                            }))
                        }
                        val body = postJson(url, payload, mapOf("Authorization" to "Bearer $apiKey"))
                        extractOpenAiText(body).trim()
                    }
                }
                TestResult(true, System.currentTimeMillis() - started, sample.ifBlank { "OK" })
            } catch (e: Exception) {
                TestResult(false, System.currentTimeMillis() - started, "", friendlyError(e))
            }
        }

    private fun callGeminiWithFallback(
        profile: ModelProfile,
        apiKey: String,
        autoFallback: Boolean,
        prompt: String,
        compact: Boolean,
        audioBase64: String?,
        audioMimeType: String,
        text: String?,
        onPartial: ((PartialTranslation) -> Unit)?
    ): TranslationResponse {
        val primary = profile.model.ifBlank { "gemini-3.5-flash-lite" }
        val models = if (autoFallback) {
            listOf(primary) + listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-2.5-flash-lite")
                .filterNot { it.equals(primary, ignoreCase = true) }
        } else {
            listOf(primary)
        }

        var lastErr: Exception = ApiException("请求失败")
        for ((idx, modelName) in models.withIndex()) {
            val attempt = profile.copy(
                model = modelName,
                thinkingLevel = if (idx == 0) profile.thinkingLevel else if (modelName.contains("3.8")) ThinkingLevel.LOW else ThinkingLevel.OFF
            )
            try {
                return callGeminiSingle(attempt, apiKey, prompt, compact, audioBase64, audioMimeType, text, onPartial)
            } catch (e: ApiException) {
                lastErr = e
                if (e.statusCode in listOf(404, 429, 500, 503, 504)) continue
                throw e
            }
        }
        throw lastErr
    }

    private fun buildThinkingConfig(model: String, level: ThinkingLevel): JSONObject? {
        val lower = model.lowercase()
        if (lower.contains("2.5")) {
            return if (level == ThinkingLevel.OFF) JSONObject().put("thinkingBudget", 0) else null
        }
        val lv = when (level) {
            ThinkingLevel.OFF -> "minimal"
            ThinkingLevel.LOW -> "low"
            ThinkingLevel.MEDIUM -> "medium"
        }
        return JSONObject().put("thinkingLevel", lv)
    }

    private fun buildCompactSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("e", JSONObject().put("type", "BOOLEAN"))
            put("sl", JSONObject().put("type", "STRING"))
            put("s", JSONObject().put("type", "STRING"))
            put("tl", JSONObject().put("type", "STRING"))
            put("t", JSONObject().put("type", "STRING"))
        })
        put("required", JSONArray(listOf("e", "sl", "s", "tl", "t")))
    }

    private fun callGeminiSingle(
        profile: ModelProfile,
        apiKey: String,
        prompt: String,
        compact: Boolean,
        audioBase64: String?,
        audioMimeType: String,
        text: String?,
        onPartial: ((PartialTranslation) -> Unit)?
    ): TranslationResponse {
        val root = normalizeRoot(profile.baseUrl, "https://generativelanguage.googleapis.com")
        val model = profile.model
        val parts = JSONArray()
        if (audioBase64 != null) {
            parts.put(JSONObject().put("inlineData", JSONObject().apply {
                put("mimeType", audioMimeType)
                put("data", audioBase64)
            }))
            parts.put(JSONObject().put("text", "Listen carefully to the spoken language (Russian, Chinese, or English), transcribe faithfully, and translate per the rules."))
        } else {
            parts.put(JSONObject().put("text", text.orEmpty()))
        }

        val thinkingCfg = buildThinkingConfig(model, profile.thinkingLevel)

        fun makePayload(includeExtras: Boolean): JSONObject {
            val genCfg = JSONObject().apply {
                put("temperature", 0.1)
                put("responseMimeType", "application/json")
                if (compact) put("maxOutputTokens", 280)
                if (includeExtras) {
                    thinkingCfg?.let { put("thinkingConfig", it) }
                    if (compact) put("responseSchema", buildCompactSchema())
                }
            }
            return JSONObject().apply {
                put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
                put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                put("generationConfig", genCfg)
            }
        }

        if (onPartial != null) {
            val streamUrl = "$root/v1beta/models/${enc(model)}:streamGenerateContent?alt=sse&key=${enc(apiKey)}"
            val raw = try {
                postGeminiSse(streamUrl, makePayload(true), onPartial)
            } catch (e: ApiException) {
                if (e.statusCode == 400) postGeminiSse(streamUrl, makePayload(false), onPartial) else throw e
            }
            return parseModelJson(raw)
        }

        val url = "$root/v1beta/models/${enc(model)}:generateContent?key=${enc(apiKey)}"
        val respBody = try {
            postJson(url, makePayload(true), emptyMap())
        } catch (e: ApiException) {
            if (e.statusCode == 400) postJson(url, makePayload(false), emptyMap()) else throw e
        }
        return parseModelJson(extractGeminiText(respBody))
    }

    private fun postGeminiSse(
        url: String,
        payload: JSONObject,
        onPartial: (PartialTranslation) -> Unit
    ): String {
        val req = Request.Builder()
            .url(url)
            .addHeader("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty()
                throw ApiException(friendlyHttpError(resp.code, errBody), resp.code)
            }
            val source = resp.body?.source() ?: throw ApiException("响应为空")
            val acc = StringBuilder()
            var lastSig = ""
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val dataStr = line.removePrefix("data:").trim()
                if (dataStr.isEmpty() || dataStr == "[DONE]") continue
                val piece = extractGeminiText(dataStr)
                if (piece.isEmpty()) continue
                acc.append(piece)

                val partial = extractPartialFields(acc.toString())
                val sig = "${partial.sourceLang}|${partial.sourceText}|${partial.primaryTarget}|${partial.primaryTranslation}"
                if (sig != lastSig && (partial.sourceText != null || partial.primaryTranslation != null)) {
                    lastSig = sig
                    onPartial(partial)
                }
            }
            return acc.toString()
        }
    }

    private fun callOpenAi(profile: ModelProfile, apiKey: String, prompt: String, text: String): TranslationResponse {
        val root = normalizeRoot(profile.baseUrl, "https://api.openai.com/v1")
        val url = if (root.endsWith("/chat/completions")) root else "$root/chat/completions"
        val model = profile.model.ifBlank { "deepseek-chat" }

        fun makePayload(jsonFmt: Boolean) = JSONObject().apply {
            put("model", model)
            put("temperature", 0.1)
            if (jsonFmt) put("response_format", JSONObject().put("type", "json_object"))
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", prompt))
                put(JSONObject().put("role", "user").put("content", text))
            })
        }

        val headers = mapOf("Authorization" to "Bearer $apiKey")
        val body = try {
            postJson(url, makePayload(true), headers)
        } catch (e: ApiException) {
            if (e.statusCode == 400) postJson(url, makePayload(false), headers) else throw e
        }
        return parseModelJson(extractOpenAiText(body))
    }

    private fun repairToChinese(profile: ModelProfile, apiKey: String, sourceLang: String, sourceText: String): String {
        if (profile.provider != ModelProvider.GEMINI) return sourceText
        val root = normalizeRoot(profile.baseUrl, "https://generativelanguage.googleapis.com")
        val url = "$root/v1beta/models/${enc("gemini-3.5-flash-lite")}:generateContent?key=${enc(apiKey)}"
        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", "Translate this $sourceLang text to natural Simplified Chinese. Output ONLY the Chinese translation:\n$sourceText")))
            }))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.1)
                put("maxOutputTokens", 200)
                put("thinkingConfig", JSONObject().put("thinkingLevel", "minimal"))
            })
        }
        val body = postJson(url, payload, emptyMap())
        return extractGeminiText(body).trim().ifBlank { sourceText }
    }

    private fun postJson(url: String, payload: JSONObject, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMedia))
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw ApiException(friendlyHttpError(resp.code, text), resp.code)
                }
                return text
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(friendlyError(e))
        }
    }

    private fun buildSystemPrompt(
        mode: String,
        targetMode: TargetMode,
        settings: AppSettings,
        lastForeignLang: ForeignLang,
        detailed: Boolean,
        compact: Boolean,
        contextItems: List<TranslationItem>
    ): String {
        val zhTarget = when (targetMode) {
            TargetMode.RU -> "RU"
            TargetMode.EN -> "EN"
            TargetMode.ZH -> "ZH"
            TargetMode.TRILINGUAL -> settings.defaultForeign.code
        }
        val effectiveForeign = if (mode == "converse") lastForeignLang.code else zhTarget

        val glossary = settings.glossary.trim()
        val glossaryBlock = if (glossary.isEmpty()) "" else "\nGlossary / Proper nouns: $glossary"
        val contextBlock = if (contextItems.isEmpty()) "" else {
            "\nRecent context (resolve pronouns/cases only, do not repeat): " +
                contextItems.takeLast(3).joinToString(" | ") { "[${it.sourceLang}->${it.primaryTarget}] ${it.sourceText} => ${it.primaryTranslation}" }
        }

        if (compact) {
            val dirRule = if (targetMode == TargetMode.ZH) {
                "If spoken/input is RU, EN, or other foreign language -> ALWAYS translate to Simplified Chinese (tl=\"ZH\")."
            } else {
                "Bidirectional rule (STRICT): If spoken/input is RU, EN, or any foreign language -> ALWAYS translate to Simplified Chinese (tl=\"ZH\"). NEVER output RU->RU or EN->EN! If ZH -> translate to $effectiveForeign (tl=\"$effectiveForeign\")."
            }
            return """
                Expert Russian / English / Chinese simultaneous interpreter.
                Scene: ${settings.scenario.promptHint}$glossaryBlock
                Strict Rules:
                1. If audio is silence, noise, cough, or unintelligible, return ONLY {"e":true,"sl":"","s":"","tl":"","t":""}. Never hallucinate.
                2. Identify the TRUE spoken language accurately. NEVER turn Russian speech into Chinese homophones. Russian strictly in Cyrillic, Chinese in Simplified Chinese.
                3. $dirRule$contextBlock
                Return ONLY compact single-line JSON:
                {"e":false,"sl":"ZH|RU|EN|OTHER","s":"source","tl":"ZH|RU|EN","t":"translation"}
            """.trimIndent()
        }

        val targetRule = when (targetMode) {
            TargetMode.TRILINGUAL -> "同时输出中文(zh)、俄语(ru)、英语(en)三语。外语主译设为ZH，中文主译设为$effectiveForeign。"
            TargetMode.ZH -> "听到俄语、英语或外语一律译为自然简体中文(primary_target=\"ZH\")。"
            TargetMode.RU, TargetMode.EN -> "双向规则：俄语/英语/外语一律译成简体中文(primary_target=\"ZH\")；中文一律译成$effectiveForeign(primary_target=\"$effectiveForeign\")。"
        }
        val detailRule = if (detailed) {
            "精翻模式：涉及俄语时在 ru_stress 标出重音符号(́)；notes 简明解释俄语变格/动词体或英语用法；examples 给 1-2 条例句。"
        } else {
            "精简模式：ru_stress、notes 留空，examples 留空数组。"
        }
        return """
            你是专业俄语/英语/中文同声传译员。场景：${settings.scenario.promptHint}$glossaryBlock
            规则：1. 无有效人声只返回 {"empty":true}。2. 准确识别语种，绝不把俄语空耳成中文。3. $targetRule 4. $detailRule$contextBlock
            严格只输出单个合法 JSON：
            {"empty":false,"source_lang":"ZH|RU|EN|OTHER","source_text":"","primary_target":"ZH|RU|EN","primary_translation":"","zh":"","ru":"","en":"","ru_stress":"","notes":"","examples":[]}
        """.trimIndent()
    }

    private fun extractGeminiText(rawJson: String): String {
        return try {
            val root = JSONObject(rawJson)
            val parts = root.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                sb.append(p.optString("text", ""))
            }
            sb.toString()
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractOpenAiText(rawJson: String): String {
        return try {
            JSONObject(rawJson).optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content", "").orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractPartialFields(raw: String) = PartialTranslation(
        sourceLang = extractPartialJsonString(raw, listOf("sl", "source_lang")),
        sourceText = extractPartialJsonString(raw, listOf("s", "source_text")),
        primaryTarget = extractPartialJsonString(raw, listOf("tl", "primary_target")),
        primaryTranslation = extractPartialJsonString(raw, listOf("t", "primary_translation"))
    )

    private fun extractPartialJsonString(raw: String, keys: List<String>): String? {
        for (k in keys) {
            val m = Regex("\"$k\"\\s*:\\s*\"").find(raw) ?: continue
            val sb = StringBuilder()
            var i = m.range.last + 1
            var esc = false
            while (i < raw.length) {
                val ch = raw[i]
                if (esc) {
                    when (ch) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> {}
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        else -> sb.append(ch)
                    }
                    esc = false
                } else if (ch == '\\') {
                    esc = true
                } else if (ch == '"') {
                    break
                } else {
                    sb.append(ch)
                }
                i++
            }
            val t = sb.toString().trim()
            if (t.isNotEmpty()) return t
        }
        return null
    }

    private fun parseModelJson(raw: String): TranslationResponse {
        var cleaned = raw.trim()
        if (cleaned.isEmpty()) return TranslationResponse(empty = true)
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```$"), "").trim()
        }

        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end >= start) {
            val slice = cleaned.substring(start, end + 1)
            runCatching { JSONObject(slice) }.getOrNull()?.let { obj ->
                if (obj.optBoolean("empty", false) || obj.optBoolean("e", false)) {
                    return TranslationResponse(empty = true)
                }
                val src = obj.optString("s").ifBlank { obj.optString("source_text") }.trim()
                val trans = obj.optString("t").ifBlank { obj.optString("primary_translation") }.trim()
                if (src.isEmpty() && trans.isEmpty()) return TranslationResponse(empty = true)
                val exList = mutableListOf<String>()
                obj.optJSONArray("examples")?.let { arr ->
                    for (i in 0 until arr.length()) arr.optString(i)?.takeIf { it.isNotBlank() }?.let { exList.add(it) }
                }
                return TranslationResponse(
                    empty = false,
                    sourceLang = obj.optString("sl").ifBlank { obj.optString("source_lang", "OTHER") }.uppercase(),
                    sourceText = src,
                    primaryTarget = obj.optString("tl").ifBlank { obj.optString("primary_target", "ZH") }.uppercase(),
                    primaryTranslation = trans,
                    zh = obj.optString("zh").trim().takeIf { it.isNotEmpty() },
                    ru = obj.optString("ru").trim().takeIf { it.isNotEmpty() },
                    en = obj.optString("en").trim().takeIf { it.isNotEmpty() },
                    ruStress = obj.optString("ru_stress").trim().takeIf { it.isNotEmpty() },
                    notes = obj.optString("notes").trim().takeIf { it.isNotEmpty() },
                    examples = exList
                )
            }
        }

        if (cleaned.contains("\"e\":true") || cleaned.contains("\"empty\":true")) return TranslationResponse(empty = true)
        val rec = extractPartialFields(cleaned)
        if (!rec.primaryTranslation.isNullOrBlank()) {
            return TranslationResponse(
                empty = false,
                sourceLang = (rec.sourceLang ?: "OTHER").uppercase(),
                sourceText = rec.sourceText.orEmpty(),
                primaryTarget = (rec.primaryTarget ?: "ZH").uppercase(),
                primaryTranslation = rec.primaryTranslation
            )
        }
        if (cleaned.startsWith("{") || cleaned.contains("\"sl\"")) return TranslationResponse(empty = true)
        return TranslationResponse(empty = false, sourceLang = "OTHER", primaryTarget = "ZH", primaryTranslation = cleaned)
    }

    private fun normalizeRoot(custom: String, fallback: String): String =
        custom.trim().ifEmpty { fallback }.trimEnd('/')

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    fun friendlyHttpError(status: Int, detail: String): String {
        val lower = detail.lowercase()
        return when {
            status == 401 || status == 403 || lower.contains("api_key_invalid") ->
                "API Key 无效或权限不足，请在「设置」页检查后重试。"
            status == 400 && lower.contains("location") ->
                "当前 VPN 节点地区不支持 Gemini API，请切换至日本 / 新加坡 / 美国节点。"
            status == 404 -> "模型名称不存在或当前接口不支持（HTTP 404）。"
            status == 429 -> "请求过于频繁或免费额度已达上限（HTTP 429）。"
            status >= 500 -> "模型服务端暂时繁忙（HTTP $status），请稍后重试。"
            else -> "请求失败（HTTP $status）：${detail.take(120).trim()}"
        }
    }

    fun friendlyError(e: Throwable): String = when (e) {
        is ApiException -> e.message ?: "请求失败"
        is SocketTimeoutException -> "请求超时，请检查 VPN 节点或切换为本地离线模式。"
        is UnknownHostException, is IOException -> "无法连接到云端服务器，可切换为「本地离线模式」直接断网使用。"
        else -> e.localizedMessage ?: "发生未知错误"
    }
}
