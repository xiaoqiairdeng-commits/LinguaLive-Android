package com.personal.lingualive.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.personal.lingualive.data.AppStore
import com.personal.lingualive.engine.CloudTranslationApi
import com.personal.lingualive.engine.SessionController
import com.personal.lingualive.model.*
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun ChatBackgroundLayer(store: AppStore) {
    val palette = LocalLinguaPalette.current
    Box(modifier = Modifier.fillMaxSize().background(palette.bg)) {
        when (store.settings.bgType) {
            ChatBackgroundType.NONE -> Unit
            ChatBackgroundType.WHITE -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF4F6FB))))
                )
            }
            ChatBackgroundType.AURORA -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFF131A3A), Color(0xFF1F184A), Color(0xFF0B2B3C))))
                )
            }
            ChatBackgroundType.SUNSET -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFF2B1628), Color(0xFF3E1E2B), Color(0xFF1C1726))))
                )
            }
            ChatBackgroundType.FOREST -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFF0D2421), Color(0xFF112B2B), Color(0xFF0B151A))))
                )
            }
            ChatBackgroundType.ROSE -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFF2A1424), Color(0xFF1E1436), Color(0xFF0F1221))))
                )
            }
            ChatBackgroundType.CUSTOM -> {
                val bmp = store.customBackgroundBitmap
                if (bmp != null) {
                    val imgBitmap = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = imgBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (store.settings.bgBlur > 0.5f) Modifier.blur(store.settings.bgBlur.dp) else Modifier)
                    )
                }
            }
        }

        if (store.hasCustomBackground) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = store.settings.bgDim.coerceIn(0.1f, 0.88f)))
            )
        }
    }
}

@Composable
fun GlassCard(
    hasCustomBg: Boolean,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalLinguaPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val bgColor = if (hasCustomBg) Color(0xFF141824).copy(alpha = 0.72f) else p.surface
    val elev = if (p.isLight && !hasCustomBg) 2.dp else 0.dp
    Surface(
        modifier = modifier
            .shadow(elev, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.08f))
            .border(1.dp, p.border, shape),
        shape = shape,
        color = bgColor
    ) {
        Column(content = content)
    }
}

@Composable
fun AudioWaveBars(level: Float, active: Boolean) {
    val p = LocalLinguaPalette.current
    val weights = listOf(0.55f, 0.9f, 1.0f, 0.78f, 0.5f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.height(22.dp)
    ) {
        weights.forEach { w ->
            val norm = (level * 16f).coerceIn(0f, 1f)
            val targetH = if (active) (5f + norm * 16f * w).coerceAtLeast(4f).dp else 4.dp
            val h by animateDpAsState(targetValue = targetH, label = "bar")
            Box(
                Modifier
                    .width(3.dp)
                    .height(h)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(p.accentCyan, p.accent)))
            )
        }
    }
}

@Composable
fun RecordingStatusPill(
    statusText: String,
    audioLevel: Float,
    speechSeconds: Double,
    isSpeaking: Boolean
) {
    val p = LocalLinguaPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(p.surface.copy(alpha = 0.95f))
            .border(1.dp, p.accent.copy(alpha = 0.42f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        AudioWaveBars(level = audioLevel, active = true)
        Spacer(Modifier.width(10.dp))
        Text(
            text = statusText,
            color = p.textPrimary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = String.format(Locale.US, "%.1fs", speechSeconds),
            color = if (isSpeaking) p.accentCyan else p.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(CircleShape)
                .background(p.chipBg)
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun MicControlDock(
    isRecording: Boolean,
    idleTitle: String,
    onToggle: () -> Unit,
    onFlush: () -> Unit
) {
    val p = LocalLinguaPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        val brush = if (isRecording) {
            Brush.horizontalGradient(listOf(p.danger, Color(0xFFC9354B)))
        } else {
            Brush.horizontalGradient(listOf(p.accent, Color(0xFF4E65E0)))
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .height(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(brush)
                .clickable(onClick = onToggle)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = if (isRecording) "停止收音" else idleTitle,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        AnimatedVisibility(visible = isRecording) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .width(62.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(p.surfaceElevated)
                    .border(1.dp, p.border, RoundedCornerShape(20.dp))
                    .clickable(onClick = onFlush)
            ) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = null, tint = p.textPrimary, modifier = Modifier.size(18.dp))
                Text("切句", color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
fun SubtitleCard(
    item: TranslationItem,
    hasCustomBg: Boolean,
    isFavorite: Boolean,
    isRefining: Boolean,
    onSpeak: () -> Unit,
    onCopy: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRefine: () -> Unit
) {
    val p = LocalLinguaPalette.current
    GlassCard(hasCustomBg = hasCustomBg, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = TranslationItem.langLabel(item.sourceLang),
                    color = p.accentCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(p.accentCyan.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                if (item.primaryTarget.isNotBlank()) {
                    Icon(
                        Icons.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = p.textMuted,
                        modifier = Modifier.padding(horizontal = 5.dp).size(12.dp)
                    )
                    Text(
                        text = TranslationItem.langLabel(item.primaryTarget),
                        color = p.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(p.accent.copy(alpha = 0.15f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                item.elapsedSec?.let {
                    Text("${it}s", color = p.textMuted, fontSize = 11.sp)
                }
                if (item.pending) {
                    Spacer(Modifier.width(6.dp))
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = p.accentCyan)
                }
            }

            if (item.sourceText.isNotBlank()) {
                Text(item.sourceText, color = p.textSecondary, fontSize = 14.sp, lineHeight = 20.sp)
            }

            if (item.primaryTranslation.isNotBlank()) {
                Text(
                    text = item.primaryTranslation,
                    color = p.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 26.sp
                )
            }

            val extras = listOfNotNull(
                item.zh?.takeIf { it.isNotBlank() && it != item.primaryTranslation }?.let { "中" to it },
                item.ru?.takeIf { it.isNotBlank() && it != item.primaryTranslation }?.let { "俄" to it },
                item.en?.takeIf { it.isNotBlank() && it != item.primaryTranslation }?.let { "英" to it }
            )
            if (!item.pending && extras.isNotEmpty()) {
                HorizontalDivider(color = p.border)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    extras.forEach { (tag, text) ->
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(p.chipBg)
                            ) {
                                Text(tag, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(text, color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            if (!item.pending && (!item.ruStress.isNullOrBlank() || !item.notes.isNullOrBlank())) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.chipBg)
                        .padding(10.dp)
                ) {
                    item.ruStress?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = p.accentCyan, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    item.notes?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = p.textSecondary, fontSize = 12.sp, lineHeight = 18.sp)
                    }
                }
            }

            if (!item.pending) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                ) {
                    CardActionChip(Icons.Rounded.VolumeUp, "朗读", p.textSecondary, onSpeak)
                    CardActionChip(Icons.Rounded.ContentCopy, "复制", p.textSecondary, onCopy)
                    if (isRefining) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp, color = p.accent)
                            Text("精修中", color = p.accent, fontSize = 12.sp)
                        }
                    } else {
                        CardActionChip(Icons.Rounded.AutoAwesome, "精修", p.accent, onRefine)
                    }
                    Spacer(Modifier.weight(1f))
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        tint = if (isFavorite) Color(0xFFF5B700) else p.textMuted,
                        modifier = Modifier.size(20.dp).clickable(onClick = onToggleFavorite)
                    )
                }
            }
        }
    }
}

@Composable
fun CardActionChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Text(label, color = tint, fontSize = 12.sp)
    }
}

@Composable
fun ToastBanner(message: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .clip(CircleShape)
            .background(Color(0xFF1E2538).copy(alpha = 0.96f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(message, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ModelSwitcherDialog(
    store: AppStore,
    session: SessionController,
    onDismiss: () -> Unit,
    onManageClick: () -> Unit
) {
    val p = LocalLinguaPalette.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = p.bg,
            border = BorderStroke(1.dp, p.border),
            modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 580.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("切换引擎与模型", color = p.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("完成", color = p.accent) }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(top = 6.dp)
                ) {
                    Text("离线引擎", color = p.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (session.isLocalMode) p.success.copy(alpha = 0.12f) else p.surface)
                            .border(1.dp, if (session.isLocalMode) p.success.copy(alpha = 0.5f) else p.border, RoundedCornerShape(14.dp))
                            .clickable {
                                session.setEngineMode(EngineMode.LOCAL)
                                onDismiss()
                            }
                            .padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("本地全离线引擎", color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "内置语音包",
                                    color = p.success,
                                    fontSize = 10.sp,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(p.success.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text("Whisper 三语识别 + OPUS-MT 翻译 · 断网免 VPN", color = p.textSecondary, fontSize = 12.sp)
                        }
                        if (session.isLocalMode) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = p.success)
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    Text("云端 AI 模型", color = p.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

                    store.profiles.forEach { profile ->
                        val selected = !session.isLocalMode && profile.id == store.activeProfileId
                        val hasKey = store.effectiveApiKey(profile).isNotEmpty()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) p.accent.copy(alpha = 0.12f) else p.surface)
                                .border(1.dp, if (selected) p.accent.copy(alpha = 0.5f) else p.border, RoundedCornerShape(14.dp))
                                .clickable {
                                    if (session.isLocalMode) session.setEngineMode(EngineMode.CLOUD)
                                    store.selectProfile(profile.id)
                                    onDismiss()
                                }
                                .padding(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(profile.name, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (profile.supportsAudio) "音频" else "文本",
                                        color = if (profile.supportsAudio) p.accentCyan else p.textSecondary,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(p.chipBg)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text("${profile.provider.title} · ${profile.model}", color = p.textSecondary, fontSize = 12.sp)
                                if (!hasKey) {
                                    Text("未填写 API Key", color = p.danger, fontSize = 11.sp)
                                }
                            }
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = p.accent)
                            }
                        }
                    }

                    TextButton(
                        onClick = {
                            onDismiss()
                            onManageClick()
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text("前往设置管理模型与 API Key", color = p.accentCyan)
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileEditorDialog(
    initial: ModelProfile,
    isNew: Boolean,
    canDelete: Boolean,
    sharedGeminiKey: String,
    onDismiss: () -> Unit,
    onSave: (ModelProfile) -> Unit,
    onDelete: (() -> Unit)?
) {
    val p = LocalLinguaPalette.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(initial.name) }
    var provider by remember { mutableStateOf(initial.provider) }
    var model by remember { mutableStateOf(initial.model) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var thinking by remember { mutableStateOf(initial.thinkingLevel) }
    var supportsAudio by remember { mutableStateOf(initial.supportsAudio) }
    var showKey by remember { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }

    val presets = listOf(
        Triple("3.8-flash", "Gemini 3.8 Flash", ModelProfile(initial.id, "Gemini 3.8 Flash", ModelProvider.GEMINI, "gemini-3.8-flash", "", apiKey, ThinkingLevel.LOW, true)),
        Triple("3.5-flash-lite", "Gemini 3.5 Lite", ModelProfile(initial.id, "Gemini 3.5 Lite", ModelProvider.GEMINI, "gemini-3.5-flash-lite", "", apiKey, ThinkingLevel.OFF, true)),
        Triple("2.5-flash-lite", "Gemini 2.5 Lite", ModelProfile(initial.id, "Gemini 2.5 Lite", ModelProvider.GEMINI, "gemini-2.5-flash-lite", "", apiKey, ThinkingLevel.OFF, true)),
        Triple("deepseek-chat", "DeepSeek Chat", ModelProfile(initial.id, "DeepSeek Chat", ModelProvider.OPENAI, "deepseek-chat", "https://api.deepseek.com/v1", apiKey, ThinkingLevel.OFF, false))
    )

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = p.bg,
            border = BorderStroke(1.dp, p.border),
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 660.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("取消", color = p.textSecondary) }
                    Spacer(Modifier.weight(1f))
                    Text(if (isNew) "新增模型方案" else "编辑模型方案", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        val cleaned = ModelProfile(
                            id = initial.id,
                            name = name.trim().ifEmpty { model.trim().ifEmpty { "自定义模型" } },
                            provider = provider,
                            model = model.trim(),
                            baseUrl = baseUrl.trim(),
                            apiKey = apiKey.trim(),
                            thinkingLevel = thinking,
                            supportsAudio = supportsAudio
                        )
                        onSave(cleaned)
                        onDismiss()
                    }) { Text("保存", color = p.accent, fontWeight = FontWeight.Bold) }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(top = 6.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        presets.forEach { (chip, _, prof) ->
                            Text(
                                text = chip,
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(p.accent.copy(alpha = 0.16f))
                                    .clickable {
                                        name = prof.name
                                        provider = prof.provider
                                        model = prof.model
                                        baseUrl = prof.baseUrl
                                        thinking = prof.thinkingLevel
                                        supportsAudio = prof.supportsAudio
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("方案名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ModelProvider.entries.forEach { prov ->
                            val active = provider == prov
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) p.accent else p.chipBg)
                                    .clickable { provider = prov }
                                    .padding(vertical = 9.dp)
                            ) {
                                Text(prov.title, color = if (active) Color.White else p.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("模型 ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text(if (provider == ModelProvider.GEMINI) "接口地址，留空直连 Google" else "接口地址，如 https://api.deepseek.com/v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (provider == ModelProvider.GEMINI) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("思考强度", color = p.textSecondary, fontSize = 13.sp)
                            Spacer(Modifier.weight(1f))
                            ThinkingLevel.entries.forEach { lv ->
                                val active = thinking == lv
                                Text(
                                    text = lv.title,
                                    color = if (active) Color.White else p.textSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) p.accent else p.chipBg)
                                        .clickable { thinking = lv }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("支持原生音频输入", color = p.textPrimary, fontSize = 14.sp)
                        Spacer(Modifier.weight(1f))
                        Switch(checked = supportsAudio, onCheckedChange = { supportsAudio = it })
                    }

                    Button(
                        onClick = {
                            testing = true
                            testMsg = null
                            val snap = ModelProfile(initial.id, name, provider, model, baseUrl, apiKey, thinking, supportsAudio)
                            val effKey = apiKey.trim().ifEmpty { if (provider == ModelProvider.GEMINI) sharedGeminiKey else "" }
                            scope.launch {
                                val res = CloudTranslationApi.testConnection(snap, effKey)
                                testing = false
                                testOk = res.ok
                                testMsg = if (res.ok) "连接成功 · ${res.latencyMs}ms · Привет → ${res.sample}" else (res.error ?: "连接失败")
                            }
                        },
                        enabled = !testing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (testing) "测试中..." else "测试连接")
                    }

                    testMsg?.let {
                        Text(it, color = if (testOk) p.success else p.danger, fontSize = 12.sp)
                    }

                    if (canDelete && !isNew && onDelete != null) {
                        TextButton(
                            onClick = {
                                onDelete()
                                onDismiss()
                            },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("删除此模型方案", color = p.danger)
                        }
                    }
                }
            }
        }
    }
}
