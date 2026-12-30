package com.personal.lingualive.model

import java.util.UUID

enum class AppTab(val title: String) {
    LISTEN("听译"),
    CONVERSE("对话"),
    TEXT("文本"),
    SETTINGS("设置")
}

enum class EngineMode(val title: String, val shortTitle: String) {
    LOCAL("本地离线", "本地"),
    CLOUD("云端 AI", "云端")
}

enum class ModelProvider(val title: String) {
    GEMINI("Gemini 原生"),
    OPENAI("OpenAI 兼容")
}

enum class ThinkingLevel(val apiValue: String, val title: String) {
    OFF("off", "关闭"),
    LOW("low", "低"),
    MEDIUM("medium", "中")
}

enum class TargetMode(val code: String, val shortTitle: String) {
    RU("RU", "中↔俄"),
    EN("EN", "中↔英"),
    ZH("ZH", "译中"),
    TRILINGUAL("TRILINGUAL", "三语");

    companion object {
        val primaryCases = listOf(RU, EN, ZH, TRILINGUAL)
    }
}

enum class ForeignLang(val code: String, val title: String) {
    RU("RU", "俄语"),
    EN("EN", "英语")
}

enum class OfflineListenHint(val whisperLang: String, val shortBadge: String) {
    AUTO("", "自动识别"),
    RU("ru", "听俄语"),
    EN("en", "听英语"),
    ZH("zh", "听中文")
}

enum class TranslationScenario(val title: String, val promptHint: String) {
    DAILY("日常", "Daily conversation: natural colloquial phrasing."),
    ACADEMIC("学术", "Academic lecture & engineering/scientific context: accurate technical terminology."),
    BUSINESS("商务", "Business meeting & negotiation: clear, polite, formal tone.")
}

enum class ChatBackgroundType(val title: String) {
    NONE("纯黑"),
    WHITE("纯白"),
    AURORA("极光"),
    SUNSET("暮光"),
    FOREST("松林"),
    ROSE("微醺"),
    CUSTOM("相册")
}

data class ModelProfile(
    val id: String,
    val name: String,
    val provider: ModelProvider,
    val model: String,
    val baseUrl: String,
    val apiKey: String,
    val thinkingLevel: ThinkingLevel,
    val supportsAudio: Boolean
) {
    companion object {
        val defaultProfiles = listOf(
            ModelProfile(
                id = "gemini-38-flash",
                name = "Gemini 3.8 Flash",
                provider = ModelProvider.GEMINI,
                model = "gemini-3.8-flash",
                baseUrl = "",
                apiKey = "",
                thinkingLevel = ThinkingLevel.LOW,
                supportsAudio = true
            ),
            ModelProfile(
                id = "gemini-35-lite",
                name = "Gemini 3.5 Lite",
                provider = ModelProvider.GEMINI,
                model = "gemini-3.5-flash-lite",
                baseUrl = "",
                apiKey = "",
                thinkingLevel = ThinkingLevel.OFF,
                supportsAudio = true
            ),
            ModelProfile(
                id = "gemini-25-lite",
                name = "Gemini 2.5 Lite",
                provider = ModelProvider.GEMINI,
                model = "gemini-2.5-flash-lite",
                baseUrl = "",
                apiKey = "",
                thinkingLevel = ThinkingLevel.OFF,
                supportsAudio = true
            ),
            ModelProfile(
                id = "deepseek-chat",
                name = "DeepSeek Chat",
                provider = ModelProvider.OPENAI,
                model = "deepseek-chat",
                baseUrl = "https://api.deepseek.com/v1",
                apiKey = "",
                thinkingLevel = ThinkingLevel.OFF,
                supportsAudio = false
            )
        )
    }
}

data class AppSettings(
    val engineMode: EngineMode = EngineMode.LOCAL,
    val defaultForeign: ForeignLang = ForeignLang.RU,
    val silenceMs: Int = 550,
    val maxChunkSec: Float = 6.0f,
    val vadThreshold: Float = 0.018f,
    val ttsSpeed: Float = 1.0f,
    val bgType: ChatBackgroundType = ChatBackgroundType.WHITE,
    val bgDim: Float = 0.52f,
    val bgBlur: Float = 0f,
    val scenario: TranslationScenario = TranslationScenario.DAILY,
    val glossary: String = "",
    val autoFallback: Boolean = true
)

data class TranslationItem(
    val id: String = "it_${UUID.randomUUID().toString().take(8)}",
    val createdAtMs: Long = System.currentTimeMillis(),
    val mode: String = "listen",
    val pending: Boolean = false,
    val elapsedSec: String? = null,
    val sourceLang: String = "OTHER",
    val sourceText: String = "",
    val primaryTarget: String = "ZH",
    val primaryTranslation: String = "",
    val zh: String? = null,
    val ru: String? = null,
    val en: String? = null,
    val ruStress: String? = null,
    val notes: String? = null,
    val examples: List<String> = emptyList()
) {
    companion object {
        fun placeholder(id: String, mode: String, fallbackText: String? = null) = TranslationItem(
            id = id,
            mode = mode,
            pending = true,
            sourceLang = "...",
            sourceText = fallbackText ?: "正在识别并翻译...",
            primaryTarget = "",
            primaryTranslation = ""
        )

        fun langLabel(code: String): String = when (code.uppercase()) {
            "ZH" -> "中文"
            "RU" -> "俄语"
            "EN" -> "英语"
            "OTHER" -> "外语"
            else -> code.ifBlank { "?" }
        }
    }
}

data class TranslationResponse(
    val empty: Boolean = false,
    val sourceLang: String = "OTHER",
    val sourceText: String = "",
    val primaryTarget: String = "ZH",
    val primaryTranslation: String = "",
    val zh: String? = null,
    val ru: String? = null,
    val en: String? = null,
    val ruStress: String? = null,
    val notes: String? = null,
    val examples: List<String> = emptyList()
)

data class PartialTranslation(
    val sourceLang: String? = null,
    val sourceText: String? = null,
    val primaryTarget: String? = null,
    val primaryTranslation: String? = null
)
