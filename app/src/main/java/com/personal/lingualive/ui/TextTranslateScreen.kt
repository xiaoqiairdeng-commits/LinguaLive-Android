package com.personal.lingualive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lingualive.data.AppStore
import com.personal.lingualive.engine.SessionController
import com.personal.lingualive.model.TargetMode
import com.personal.lingualive.model.TranslationItem

@Composable
fun TextTranslateScreen(
    store: AppStore,
    session: SessionController
) {
    val p = LocalLinguaPalette.current
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current

    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        // Top Mode Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 13.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(3.dp)) {
                    TargetMode.primaryCases.forEach { mode ->
                        val active = session.textTargetMode == mode
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) p.accent else Color.Transparent)
                                .clickable { session.textTargetMode = mode }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                mode.shortTitle,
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
                            session.textDetailed = !session.textDetailed
                            session.showToast(if (session.textDetailed) "已开启云端精翻模式" else "已切回快捷模式")
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = if (session.textDetailed) Icons.Rounded.AutoAwesome else Icons.Rounded.Search,
                        contentDescription = null,
                        tint = if (session.textDetailed) p.accentCyan else p.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        "精翻",
                        color = if (session.textDetailed) p.accentCyan else p.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Input Card
        GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    value = session.textInput,
                    onValueChange = { session.textInput = it },
                    placeholder = {
                        Text(
                            "输入中文、俄语或英语，自动识别语种并翻译...",
                            color = p.textMuted,
                            fontSize = 15.sp
                        )
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = p.textPrimary,
                        unfocusedTextColor = p.textPrimary,
                        cursorColor = p.accent
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 115.dp, max = 200.dp)
                )

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(p.chipBg)
                            .clickable {
                                val clip = clipboard.getText()?.text
                                if (!clip.isNullOrEmpty()) {
                                    session.textInput = clip
                                    session.showToast("已粘贴")
                                } else {
                                    session.showToast("剪贴板为空")
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = p.textSecondary, modifier = Modifier.size(14.dp))
                        Text("粘贴", color = p.textSecondary, fontSize = 12.sp)
                    }

                    if (session.textInput.isNotEmpty()) {
                        Text(
                            "清空",
                            color = p.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(p.chipBg)
                                .clickable { session.textInput = "" }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(p.accent, Color(0xFF4E65E0))))
                            .clickable(enabled = !session.textTranslating) {
                                focusManager.clearFocus()
                                session.translateInputText()
                            }
                            .padding(horizontal = 18.dp, vertical = 9.dp)
                    ) {
                        if (session.textTranslating) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(Icons.Rounded.Sync, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                        Text(
                            if (session.textTranslating) "翻译中" else "翻译",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Result Card
        session.lastTextResult?.let { item ->
            TextResultCard(
                item = item,
                store = store,
                onSpeak = { text, lang -> session.speak(text, lang) },
                onCopy = {
                    clipboard.setText(AnnotatedString(item.primaryTranslation))
                    session.showToast("已复制译文")
                },
                onToggleFavorite = {
                    val added = store.toggleFavorite(item)
                    session.showToast(if (added) "已收藏" else "已取消收藏")
                }
            )
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun TextResultCard(
    item: TranslationItem,
    store: AppStore,
    onSpeak: (String, String) -> Unit,
    onCopy: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val p = LocalLinguaPalette.current
    GlassCard(hasCustomBg = store.hasCustomBackground, cornerRadius = 18.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    TranslationItem.langLabel(item.sourceLang),
                    color = p.accentCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(p.accentCyan.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Icon(Icons.Rounded.ArrowForward, contentDescription = null, tint = p.textMuted, modifier = Modifier.padding(horizontal = 5.dp).size(12.dp))
                Text(
                    TranslationItem.langLabel(item.primaryTarget),
                    color = p.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(p.accent.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Spacer(Modifier.weight(1f))
                item.elapsedSec?.let { Text("${it}s", color = p.textMuted, fontSize = 11.sp) }
            }

            Text(item.primaryTranslation, color = p.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp)

            item.ruStress?.takeIf { it.isNotBlank() }?.let { stress ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.accentCyan.copy(alpha = 0.09f))
                        .padding(10.dp)
                ) {
                    Text("俄语重音标注", color = p.accentCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(stress, color = p.textPrimary, fontSize = 14.sp)
                }
            }

            val trilingual = listOfNotNull(
                item.zh?.takeIf { it.isNotBlank() }?.let { Triple("中", it, "ZH") },
                item.ru?.takeIf { it.isNotBlank() }?.let { Triple("俄", it, "RU") },
                item.en?.takeIf { it.isNotBlank() }?.let { Triple("英", it, "EN") }
            )
            if (trilingual.size >= 2) {
                HorizontalDivider(color = p.border)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    trilingual.forEach { (tag, txt, code) ->
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(p.chipBg)
                            ) {
                                Text(tag, color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(txt, color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            Icon(
                                Icons.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = p.textSecondary,
                                modifier = Modifier.size(18.dp).clickable { onSpeak(txt, code) }
                            )
                        }
                    }
                }
            }

            item.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                HorizontalDivider(color = p.border)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("用法与语法", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(notes, color = p.textSecondary, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }

            if (item.examples.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("实用例句", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    item.examples.forEach { ex ->
                        Text("• $ex", color = p.textSecondary, fontSize = 14.sp)
                    }
                }
            }

            HorizontalDivider(color = p.border)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                CardActionChip(Icons.Rounded.VolumeUp, "朗读", p.textSecondary) {
                    onSpeak(item.primaryTranslation, item.primaryTarget)
                }
                CardActionChip(Icons.Rounded.ContentCopy, "复制译文", p.textSecondary, onCopy)
                Spacer(Modifier.weight(1f))
                val fav = store.isFavorite(item)
                CardActionChip(
                    if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    if (fav) "已收藏" else "收藏",
                    if (fav) Color(0xFFF5B700) else p.textSecondary,
                    onToggleFavorite
                )
            }
        }
    }
}
