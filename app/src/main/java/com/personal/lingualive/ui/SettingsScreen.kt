package com.personal.lingualive.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lingualive.data.AppStore
import com.personal.lingualive.engine.CloudTranslationApi
import com.personal.lingualive.engine.SessionController
import com.personal.lingualive.model.*
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@Composable
fun SettingsScreen(
    store: AppStore,
    session: SessionController,
    onPickPhoto: () -> Unit
) {
    val p = LocalLinguaPalette.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var editingProfile by remember { mutableStateOf<Pair<ModelProfile, Boolean>?>(null) }
    var testingProfileId by remember { mutableStateOf<String?>(null) }
    var recordTab by remember { mutableIntStateOf(0) } // 0 = favorites, 1 = history

    val asrBundled = remember { session.offlineSpeech.isBundled() }
    val mtBundled = remember { session.offlineTranslator.isBundled() }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        // 1. Offline Engine & Bundled Packs Card
        GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("双引擎与内置离线语音包", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("默认引擎", color = p.textSecondary, fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(p.chipBg).padding(3.dp)
                    ) {
                        EngineMode.entries.forEach { mode ->
                            val active = store.settings.engineMode == mode
                            Text(
                                mode.title,
                                color = if (active) Color.White else p.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) p.accent else Color.Transparent)
                                    .clickable { session.setEngineMode(mode) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                BundledPackRow("Whisper 三语离线语音包", "中 / 俄 / 英全自动本地识别", asrBundled)
                BundledPackRow("OPUS-MT 离线神经翻译包", "中 ↔ 俄 ↔ 英纯本地断网翻译", mtBundled)

                Text(
                    "本安装包已内置全部中 / 俄 / 英离线语音和翻译模型，安卓手机装完开飞行模式即可直接同声传译；联网时也可随时切换云端 Gemini 获得更高精度。",
                    color = p.textMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }

        // 2. Cloud Models Section
        GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("云端模型与 API 配置", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(p.accentCyan.copy(alpha = 0.14f))
                            .clickable {
                                val draft = ModelProfile(
                                    id = "custom_${UUID.randomUUID().toString().take(6)}",
                                    name = "自定义 Gemini",
                                    provider = ModelProvider.GEMINI,
                                    model = "gemini-3.5-flash-lite",
                                    baseUrl = "",
                                    apiKey = "",
                                    thinkingLevel = ThinkingLevel.OFF,
                                    supportsAudio = true
                                )
                                editingProfile = draft to true
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(14.dp))
                        Text("新增", color = p.accentCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                store.profiles.forEach { profile ->
                    val isActive = profile.id == store.activeProfileId
                    val ownHasKey = profile.apiKey.trim().isNotEmpty()
                    val effKey = store.effectiveApiKey(profile)
                    val effHasKey = effKey.isNotEmpty()

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isActive) p.accent.copy(alpha = 0.11f) else p.chipBg)
                            .border(1.dp, if (isActive) p.accent.copy(alpha = 0.5f) else p.border, RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    store.selectProfile(profile.id)
                                    session.showToast("已选中 ${profile.name}")
                                }
                        ) {
                            Icon(
                                imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (isActive) p.accent else p.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(profile.name, color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (profile.supportsAudio) "原生音频" else "仅文本",
                                        color = if (profile.supportsAudio) p.accentCyan else p.textSecondary,
                                        fontSize = 10.sp,
                                        modifier = Modifier.clip(CircleShape).background(p.chipBg).padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text("${profile.provider.title} · ${profile.model}", color = p.textSecondary, fontSize = 11.sp)
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = when {
                                    ownHasKey -> "API Key 已配置"
                                    effHasKey -> "已自动共享 Gemini Key"
                                    else -> "未填 API Key"
                                },
                                color = if (effHasKey) p.success else p.danger,
                                fontSize = 11.sp
                            )
                            Spacer(Modifier.weight(1f))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(p.accentCyan.copy(alpha = 0.12f))
                                    .clickable(enabled = testingProfileId == null) {
                                        testingProfileId = profile.id
                                        scope.launch {
                                            val res = CloudTranslationApi.testConnection(profile, effKey)
                                            testingProfileId = null
                                            session.showToast(
                                                if (res.ok) "${profile.name} 连通 · ${res.latencyMs}ms" else (res.error ?: "连接失败"),
                                                3200L
                                            )
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                if (testingProfileId == profile.id) {
                                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = p.accentCyan)
                                } else {
                                    Text("测速", color = p.accentCyan, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            Text(
                                "配置",
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(p.chipBg)
                                    .clickable { editingProfile = profile to false }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. Smart Recognition & Stability Section
        GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("智能识别与稳定性", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("翻译场景", color = p.textSecondary, fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(p.chipBg).padding(3.dp)
                    ) {
                        TranslationScenario.entries.forEach { sc ->
                            val active = store.settings.scenario == sc
                            Text(
                                sc.title,
                                color = if (active) Color.White else p.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) p.accent else Color.Transparent)
                                    .clickable { store.updateSettings { it.copy(scenario = sc) } }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("专属术语词表", color = p.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    OutlinedTextField(
                        value = store.settings.glossary,
                        onValueChange = { v -> store.updateSettings { it.copy(glossary = v) } },
                        placeholder = { Text("填写常用专业词、人名或俄语专有名词，逗号分隔", fontSize = 13.sp, color = p.textMuted) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("繁忙自动切换备用模型", color = p.textPrimary, fontSize = 14.sp)
                        Text("云端遇 503 或限流时自动切稳定模型重试", color = p.textMuted, fontSize = 11.sp)
                    }
                    Switch(
                        checked = store.settings.autoFallback,
                        onCheckedChange = { on -> store.updateSettings { it.copy(autoFallback = on) } }
                    )
                }
            }
        }

        // 4. Chat Background Picker
        GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("聊天背景", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(p.accentCyan.copy(alpha = 0.14f))
                            .clickable(onClick = onPickPhoto)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(14.dp))
                        Text("从相册选图", color = p.accentCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    ChatBackgroundType.entries.forEach { bg ->
                        if (bg != ChatBackgroundType.CUSTOM || store.customBackgroundBitmap != null) {
                            val selected = store.settings.bgType == bg
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.clickable { store.updateSettings { it.copy(bgType = bg) } }
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(if (selected) 2.dp else 1.dp, if (selected) p.accent else p.border, RoundedCornerShape(12.dp))
                                ) {
                                    BgSwatchPreview(bg, store)
                                    if (selected) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = if (bg == ChatBackgroundType.WHITE) p.accent else p.accentCyan,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Text(bg.title, color = if (selected) p.textPrimary else p.textSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }

                if (store.customBackgroundBitmap != null) {
                    Text(
                        "移除相册背景照片",
                        color = p.danger,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable {
                            store.removeCustomBackground()
                            session.showToast("已移除自定义照片")
                        }
                    )
                }

                if (store.hasCustomBackground) {
                    SliderBlock(
                        title = "背景压暗",
                        valueLabel = "${(store.settings.bgDim * 100).toInt()}%",
                        value = store.settings.bgDim,
                        range = 0.15f..0.85f,
                        onValueChange = { v -> store.updateSettings { it.copy(bgDim = v) } }
                    )
                    if (store.settings.bgType == ChatBackgroundType.CUSTOM) {
                        SliderBlock(
                            title = "照片模糊度",
                            valueLabel = "${store.settings.bgBlur.toInt()}",
                            value = store.settings.bgBlur,
                            range = 0f..16f,
                            onValueChange = { v -> store.updateSettings { it.copy(bgBlur = v) } }
                        )
                    }
                }
            }
        }

        // 5. Audio & Speech Params
        GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("收音与播报参数", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("中文默认译为", color = p.textSecondary, fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(p.chipBg).padding(3.dp)
                    ) {
                        ForeignLang.entries.forEach { lang ->
                            val active = store.settings.defaultForeign == lang
                            Text(
                                lang.title,
                                color = if (active) Color.White else p.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) p.accent else Color.Transparent)
                                    .clickable {
                                        store.updateSettings { it.copy(defaultForeign = lang) }
                                        session.converseForeignLang = lang
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                SliderBlock(
                    title = "停顿断句时长",
                    valueLabel = "${store.settings.silenceMs} ms",
                    value = store.settings.silenceMs.toFloat(),
                    range = 300f..1500f,
                    onValueChange = { v ->
                        store.updateSettings { it.copy(silenceMs = (v / 50f).toInt() * 50) }
                        session.syncRecorderConfig()
                    }
                )
                SliderBlock(
                    title = "单段最长时长",
                    valueLabel = "${store.settings.maxChunkSec.toInt()} 秒",
                    value = store.settings.maxChunkSec,
                    range = 3f..14f,
                    onValueChange = { v ->
                        store.updateSettings { it.copy(maxChunkSec = v.toInt().toFloat()) }
                        session.syncRecorderConfig()
                    }
                )
                SliderBlock(
                    title = "拾音门限 · 越小越灵敏",
                    valueLabel = String.format(Locale.US, "%.3f", store.settings.vadThreshold),
                    value = store.settings.vadThreshold,
                    range = 0.008f..0.045f,
                    onValueChange = { v ->
                        store.updateSettings { it.copy(vadThreshold = v) }
                        session.syncRecorderConfig()
                    }
                )
                SliderBlock(
                    title = "朗读语速",
                    valueLabel = String.format(Locale.US, "%.1fx", store.settings.ttsSpeed),
                    value = store.settings.ttsSpeed,
                    range = 0.7f..1.4f,
                    onValueChange = { v -> store.updateSettings { it.copy(ttsSpeed = (v * 10f).toInt() / 10f) } }
                )
            }
        }

        // 6. Local Records
        val list = if (recordTab == 0) store.favorites else store.history
        GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("本地记录", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (list.isNotEmpty()) {
                        Text(
                            "清空",
                            color = p.danger,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable {
                                if (recordTab == 0) {
                                    store.clearFavorites()
                                    session.showToast("已清空收藏")
                                } else {
                                    store.clearHistory()
                                    session.showToast("已清空历史")
                                }
                            }
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.chipBg).padding(3.dp)
                ) {
                    listOf("收藏 ${store.favorites.size}", "历史 ${store.history.size}").forEachIndexed { idx, label ->
                        val active = recordTab == idx
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) p.accent else Color.Transparent)
                                .clickable { recordTab = idx }
                                .padding(vertical = 7.dp)
                        ) {
                            Text(label, color = if (active) Color.White else p.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (list.isEmpty()) {
                    Text(
                        if (recordTab == 0) "暂无收藏的句子" else "暂无本地翻译历史",
                        color = p.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 18.dp)
                    )
                } else {
                    list.take(40).forEach { item ->
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.chipBg)
                                .padding(11.dp)
                        ) {
                            Text(item.sourceText, color = p.textSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(item.primaryTranslation, color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                                Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = p.textSecondary, modifier = Modifier.size(16.dp).clickable {
                                    session.speak(item.primaryTranslation, item.primaryTarget)
                                })
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = p.textSecondary, modifier = Modifier.size(16.dp).clickable {
                                    clipboard.setText(AnnotatedString("${item.sourceText}\n${item.primaryTranslation}"))
                                    session.showToast("已复制")
                                })
                                Spacer(Modifier.weight(1f))
                                val fav = store.isFavorite(item)
                                Icon(
                                    if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = null,
                                    tint = if (fav) Color(0xFFF5B700) else p.textMuted,
                                    modifier = Modifier.size(17.dp).clickable { store.toggleFavorite(item) }
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }

    editingProfile?.let { (prof, isNew) ->
        ProfileEditorDialog(
            initial = prof,
            isNew = isNew,
            canDelete = store.profiles.size > 1,
            sharedGeminiKey = store.effectiveApiKey(prof),
            onDismiss = { editingProfile = null },
            onSave = { updated ->
                store.upsertProfile(updated)
                session.showToast("已保存 ${updated.name}")
            },
            onDelete = if (isNew) null else {
                {
                    store.deleteProfile(prof.id)
                    session.showToast("已删除方案")
                }
            }
        )
    }
}

@Composable
private fun BundledPackRow(title: String, subtitle: String, ready: Boolean) {
    val p = LocalLinguaPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.chipBg)
            .padding(11.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = p.textSecondary, fontSize = 11.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
                if (ready) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                tint = if (ready) p.success else p.danger,
                modifier = Modifier.size(16.dp)
            )
            Text(
                if (ready) "已内置" else "未打包",
                color = if (ready) p.success else p.danger,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun BgSwatchPreview(bg: ChatBackgroundType, store: AppStore) {
    when (bg) {
        ChatBackgroundType.NONE -> Box(Modifier.fillMaxSize().background(Color(0xFF0B0D12)))
        ChatBackgroundType.WHITE -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.White, Color(0xFFEEF2F8)))))
        ChatBackgroundType.AURORA -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF131A3A), Color(0xFF1F184A), Color(0xFF0B2B3C)))))
        ChatBackgroundType.SUNSET -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2B1628), Color(0xFF3E1E2B), Color(0xFF1C1726)))))
        ChatBackgroundType.FOREST -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0D2421), Color(0xFF112B2B), Color(0xFF0B151A)))))
        ChatBackgroundType.ROSE -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2A1424), Color(0xFF1E1436), Color(0xFF0F1221)))))
        ChatBackgroundType.CUSTOM -> {
            val bmp = store.customBackgroundBitmap
            if (bmp != null) {
                val img = remember(bmp) { bmp.asImageBitmap() }
                Image(bitmap = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize().background(Color.Gray.copy(alpha = 0.3f)))
            }
        }
    }
}

@Composable
private fun SliderBlock(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    val p = LocalLinguaPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(title, color = p.textSecondary, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(valueLabel, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent)
        )
    }
}
