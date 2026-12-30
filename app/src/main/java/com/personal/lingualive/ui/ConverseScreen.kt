package com.personal.lingualive.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lingualive.data.AppStore
import com.personal.lingualive.engine.SessionController
import com.personal.lingualive.model.ForeignLang
import com.personal.lingualive.model.TranslationItem

@Composable
fun ConverseScreen(
    store: AppStore,
    session: SessionController,
    onRequestRecord: () -> Unit
) {
    val p = LocalLinguaPalette.current
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    val lastTrans = session.converseItems.lastOrNull()?.primaryTranslation.orEmpty()
    LaunchedEffect(session.converseItems.size, lastTrans) {
        if (session.converseItems.isNotEmpty() && !session.converseSplitMode) {
            listState.animateScrollToItem(session.converseItems.size - 1)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Controls
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 13.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(3.dp)
                ) {
                    Text(
                        "中文 ↔",
                        color = p.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 7.dp, end = 2.dp)
                    )
                    ForeignLang.entries.forEach { lang ->
                        val active = session.converseForeignLang == lang
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) p.accent else Color.Transparent)
                                .clickable {
                                    session.converseForeignLang = lang
                                    session.converseAutoFollowed = false
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                lang.title,
                                color = if (active) Color.White else p.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 12.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clickable { session.converseSplitMode = !session.converseSplitMode }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        Icons.Rounded.Splitscreen,
                        contentDescription = null,
                        tint = if (session.converseSplitMode) p.accentCyan else p.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        "分屏",
                        color = if (session.converseSplitMode) p.accentCyan else p.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 12.dp) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clickable {
                            session.converseAutoSpeak = !session.converseAutoSpeak
                            session.showToast(if (session.converseAutoSpeak) "已开启自动播报" else "已关闭自动播报")
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = if (session.converseAutoSpeak) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        contentDescription = null,
                        tint = if (session.converseAutoSpeak) p.accentCyan else p.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Main Area: 180-degree Split Screen OR Chat Bubble Feed
        if (session.converseSplitMode) {
            val latest = session.converseItems.lastOrNull { it.primaryTranslation.isNotBlank() || !it.pending }
            val (topMain, topSub, botMain, botSub) = if (latest != null) {
                if (latest.sourceLang == "ZH") {
                    Quad(latest.primaryTranslation, latest.sourceText, latest.sourceText, latest.primaryTranslation)
                } else {
                    Quad(latest.sourceText, latest.primaryTranslation, latest.primaryTranslation, latest.sourceText)
                }
            } else {
                Quad("等待对方或你说话...", "", "点击下方按钮开始面对面翻译", "")
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
            ) {
                SplitPanel(
                    title = "对方视角 · ${session.converseForeignLang.title}",
                    primary = topMain,
                    sub = topSub,
                    rotated = true,
                    hasCustomBg = store.hasCustomBackground,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                SplitPanel(
                    title = "我的视角 · 中文",
                    primary = botMain,
                    sub = botSub,
                    rotated = false,
                    hasCustomBg = store.hasCustomBackground,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        } else if (session.converseItems.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(p.accentCyan.copy(alpha = 0.14f))
                ) {
                    Icon(Icons.Rounded.Groups, contentDescription = null, tint = p.accentCyan, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text("面对面双向自动同传", color = p.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(
                    "手机放在两人中间，谁说话就自动识别语种并翻译播报。点右上角「分屏」可开启 180° 面对面双视角。",
                    color = p.textSecondary,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                items(session.converseItems, key = { it.id }) { item ->
                    ConverseBubble(
                        item = item,
                        store = store,
                        isRefining = session.refiningItemId == item.id,
                        onSpeak = { session.speak(item.primaryTranslation, item.primaryTarget) },
                        onCopy = {
                            clipboard.setText(AnnotatedString("${item.sourceText}\n${item.primaryTranslation}"))
                            session.showToast("已复制")
                        },
                        onToggleFavorite = {
                            val added = store.toggleFavorite(item)
                            session.showToast(if (added) "已收藏" else "已取消收藏")
                        },
                        onRefine = { session.refineItem(item, "converse") }
                    )
                }
            }
        }

        // Bottom Controls
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            AnimatedVisibility(visible = session.isRecordingConverse || session.offlineLoading) {
                RecordingStatusPill(
                    statusText = session.statusText.ifBlank { "准备收音..." },
                    audioLevel = session.audioLevel,
                    speechSeconds = session.speechSeconds,
                    isSpeaking = session.isSpeakingDetected
                )
            }

            MicControlDock(
                isRecording = session.isRecordingConverse,
                idleTitle = if (session.isLocalMode) "开始离线双向对话" else "开始双向对话",
                onToggle = {
                    if (session.isRecordingConverse) session.stopRecording() else onRequestRecord()
                },
                onFlush = { session.forceFlush() }
            )
        }
    }
}

private data class Quad(val a: String, val b: String, val c: String, val d: String)

@Composable
private fun SplitPanel(
    title: String,
    primary: String,
    sub: String,
    rotated: Boolean,
    hasCustomBg: Boolean,
    modifier: Modifier = Modifier
) {
    val p = LocalLinguaPalette.current
    GlassCard(
        hasCustomBg = hasCustomBg,
        cornerRadius = 20.dp,
        modifier = modifier.graphicsLayer { rotationZ = if (rotated) 180f else 0f }
    ) {
        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxSize().padding(18.dp)
        ) {
            Text(title, color = if (rotated) p.accentCyan else p.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    primary,
                    color = p.textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 30.sp,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis
                )
                if (sub.isNotBlank()) {
                    Text(sub, color = p.textSecondary, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ConverseBubble(
    item: TranslationItem,
    store: AppStore,
    isRefining: Boolean,
    onSpeak: () -> Unit,
    onCopy: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRefine: () -> Unit
) {
    val p = LocalLinguaPalette.current
    val isMine = item.sourceLang == "ZH"
    val bgColor = if (isMine) {
        p.accent.copy(alpha = if (store.hasCustomBackground) 0.34f else if (p.isLight) 0.12f else 0.20f)
    } else {
        if (store.hasCustomBackground) Color(0xFF141824).copy(alpha = 0.72f) else p.surface
    }
    val borderColor = if (isMine) p.accent.copy(alpha = 0.42f) else p.border

    Row(modifier = Modifier.fillMaxWidth()) {
        if (isMine) Spacer(Modifier.width(24.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(bgColor)
                .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (isMine) "我 · 中文" else "对方 · ${TranslationItem.langLabel(item.sourceLang)}",
                    color = if (isMine) p.accent else p.accentCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                item.elapsedSec?.let { Text("${it}s", color = p.textMuted, fontSize = 11.sp) }
                if (item.pending) {
                    Spacer(Modifier.width(6.dp))
                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = p.accentCyan)
                }
            }

            Text(item.sourceText, color = p.textSecondary, fontSize = 14.sp)

            if (item.primaryTranslation.isNotBlank()) {
                Text(item.primaryTranslation, color = p.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            }

            if (!item.pending && (!item.ruStress.isNullOrBlank() || !item.notes.isNullOrBlank())) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.chipBg)
                        .padding(8.dp)
                ) {
                    item.ruStress?.takeIf { it.isNotBlank() }?.let { Text(it, color = p.accentCyan, fontSize = 12.sp) }
                    item.notes?.takeIf { it.isNotBlank() }?.let { Text(it, color = p.textSecondary, fontSize = 12.sp) }
                }
            }

            if (!item.pending) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CardActionChip(Icons.Rounded.VolumeUp, "朗读", p.textSecondary, onSpeak)
                    CardActionChip(Icons.Rounded.ContentCopy, "复制", p.textSecondary, onCopy)
                    if (isRefining) {
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp, color = p.accent)
                    } else {
                        CardActionChip(Icons.Rounded.AutoAwesome, "精修", p.accent, onRefine)
                    }
                    Spacer(Modifier.weight(1f))
                    val fav = store.isFavorite(item)
                    Icon(
                        imageVector = if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        tint = if (fav) Color(0xFFF5B700) else p.textMuted,
                        modifier = Modifier.size(19.dp).clickable(onClick = onToggleFavorite)
                    )
                }
            }
        }
        if (!isMine) Spacer(Modifier.width(24.dp))
    }
}
