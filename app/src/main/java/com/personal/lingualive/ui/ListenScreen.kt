package com.personal.lingualive.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lingualive.data.AppStore
import com.personal.lingualive.engine.SessionController
import com.personal.lingualive.model.OfflineListenHint
import com.personal.lingualive.model.TargetMode

@Composable
fun ListenScreen(
    store: AppStore,
    session: SessionController,
    onRequestRecord: () -> Unit
) {
    val p = LocalLinguaPalette.current
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    val lastTrans = session.listenItems.lastOrNull()?.primaryTranslation.orEmpty()
    LaunchedEffect(session.listenItems.size, lastTrans) {
        if (session.listenItems.isNotEmpty()) {
            listState.animateScrollToItem(session.listenItems.size - 1)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Target Mode Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 13.dp) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(3.dp)
                ) {
                    TargetMode.primaryCases.forEach { mode ->
                        val active = session.listenTargetMode == mode
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) p.accent else Color.Transparent)
                                .clickable { session.listenTargetMode = mode }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = mode.shortTitle,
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
                        .clickable {
                            session.listenAutoSpeak = !session.listenAutoSpeak
                            session.showToast(if (session.listenAutoSpeak) "已开启自动播报" else "已关闭自动播报")
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = if (session.listenAutoSpeak) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        contentDescription = null,
                        tint = if (session.listenAutoSpeak) p.accentCyan else p.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        "播报",
                        color = if (session.listenAutoSpeak) p.accentCyan else p.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Subtitle Feed
        if (session.listenItems.isEmpty()) {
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
                        .background((if (session.isLocalMode) p.success else p.accent).copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = if (session.isLocalMode) Icons.Rounded.Bolt else Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (session.isLocalMode) p.success else p.accentCyan,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (session.isLocalMode) "全离线中 · 俄 · 英同声传译" else "云端中 · 俄 · 英同声传译",
                    color = p.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (session.isLocalMode) {
                        "已内置 Whisper 三语语音包 + OPUS-MT 离线翻译包，断网免 VPN 即可直接收音翻译。中文自动译所选外语，俄语和英语一律译中文。"
                    } else {
                        "中文自动译为所选目标语言；听到俄语或英语一律精准译为简体中文，支持流式逐字出字幕。"
                    },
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
                items(session.listenItems, key = { it.id }) { item ->
                    SubtitleCard(
                        item = item,
                        hasCustomBg = store.hasCustomBackground,
                        isFavorite = store.isFavorite(item),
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
                        onRefine = { session.refineItem(item, "listen") }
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
            if (session.isLocalMode) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    Text("离线听音", color = p.textMuted, fontSize = 11.sp)
                    OfflineListenHint.entries.forEach { hint ->
                        val active = session.offlineListenHint == hint
                        Text(
                            text = hint.shortBadge,
                            color = if (active) Color.White else p.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) p.success else p.chipBg)
                                .clickable { session.offlineListenHint = hint }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = session.isRecordingListen || session.offlineLoading) {
                RecordingStatusPill(
                    statusText = session.statusText.ifBlank { "准备收音..." },
                    audioLevel = session.audioLevel,
                    speechSeconds = session.speechSeconds,
                    isSpeaking = session.isSpeakingDetected
                )
            }

            MicControlDock(
                isRecording = session.isRecordingListen,
                idleTitle = if (session.isLocalMode) "开始离线同声听译" else "开始同声听译",
                onToggle = {
                    if (session.isRecordingListen) session.stopRecording() else onRequestRecord()
                },
                onFlush = { session.forceFlush() }
            )
        }
    }
}
