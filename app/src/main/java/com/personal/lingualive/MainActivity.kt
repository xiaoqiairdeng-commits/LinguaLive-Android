package com.personal.lingualive

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.personal.lingualive.data.AppStore
import com.personal.lingualive.engine.SessionController
import com.personal.lingualive.model.AppTab
import com.personal.lingualive.model.EngineMode
import com.personal.lingualive.ui.*

class MainActivity : ComponentActivity() {
    private lateinit var store: AppStore
    private lateinit var session: SessionController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AppStore(applicationContext)
        session = SessionController(applicationContext, store)

        setContent {
            val palette = if (store.isLightTheme) LightPalette else DarkPalette
            val view = LocalView.current

            LaunchedEffect(store.isLightTheme) {
                window.statusBarColor = palette.barBg.toArgb()
                window.navigationBarColor = palette.barBg.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = store.isLightTheme
                controller.isAppearanceLightNavigationBars = store.isLightTheme
            }

            // Keep screen awake while recording
            LaunchedEffect(session.activeMode) {
                if (session.activeMode != null) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            CompositionLocalProvider(LocalLinguaPalette provides palette) {
                val colorScheme = if (palette.isLight) {
                    lightColorScheme(
                        primary = palette.accent,
                        background = palette.bg,
                        surface = palette.surface,
                        onBackground = palette.textPrimary,
                        onSurface = palette.textPrimary
                    )
                } else {
                    darkColorScheme(
                        primary = palette.accent,
                        background = palette.bg,
                        surface = palette.surface,
                        onBackground = palette.textPrimary,
                        onSurface = palette.textPrimary
                    )
                }

                MaterialTheme(colorScheme = colorScheme) {
                    RootAppScreen(activity = this, store = store, session = session)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::session.isInitialized) {
            session.release()
        }
    }
}

@Composable
private fun RootAppScreen(
    activity: ComponentActivity,
    store: AppStore,
    session: SessionController
) {
    val p = LocalLinguaPalette.current
    val clipboard = LocalClipboardManager.current

    var selectedTab by remember { mutableStateOf(AppTab.LISTEN) }
    var showModelSwitcher by remember { mutableStateOf(false) }
    var pendingRecordMode by remember { mutableStateOf<String?>(null) }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val mode = pendingRecordMode
        pendingRecordMode = null
        if (granted && mode != null) {
            session.startRecording(mode)
        } else if (!granted) {
            session.showToast("需要麦克风权限才能开始同声传译", 3200L)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val ok = store.saveCustomBackground(uri)
            session.showToast(if (ok) "已更换聊天背景" else "图片加载失败")
        }
    }

    fun requestStartRecording(mode: String) {
        val hasPerm = ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            session.startRecording(mode)
        } else {
            pendingRecordMode = mode
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Box(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
        ChatBackgroundLayer(store = store)

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.barBg.copy(alpha = if (store.hasCustomBackground) 0.58f else 0.96f))
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                val profile = store.activeProfile
                val ready = session.isLocalMode || store.effectiveApiKey(profile).isNotEmpty()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(p.surfaceElevated.copy(alpha = if (store.hasCustomBackground) 0.86f else 0.98f))
                        .border(1.dp, p.border, CircleShape)
                        .clickable { showModelSwitcher = true }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                ) {
                    if (session.isLocalMode) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = p.success, modifier = Modifier.size(14.dp))
                    } else {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (ready) p.success else p.danger)
                        )
                    }
                    Text(
                        text = if (session.isLocalMode) "本地离线" else profile.name,
                        color = p.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = p.textSecondary, modifier = Modifier.size(15.dp))
                }

                Text(
                    text = if (session.isLocalMode) "切云端" else "切离线",
                    color = if (session.isLocalMode) p.accent else p.accentCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(p.chipBg)
                        .clickable { session.setEngineMode(if (session.isLocalMode) EngineMode.CLOUD else EngineMode.LOCAL) }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                )

                Spacer(Modifier.weight(1f))

                if (selectedTab != AppTab.SETTINGS) {
                    Text(
                        "清空",
                        color = p.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(p.chipBg)
                            .clickable { session.clearCurrentTab(selectedTab) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    if (selectedTab == AppTab.LISTEN || selectedTab == AppTab.CONVERSE) {
                        Text(
                            "导出",
                            color = p.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(p.chipBg)
                                .clickable {
                                    val exported = session.exportText(selectedTab)
                                    if (exported != null) {
                                        clipboard.setText(AnnotatedString(exported))
                                        session.showToast("已复制整场双语记录")
                                    } else {
                                        session.showToast("当前没有可导出的记录")
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Main View Content
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    AppTab.LISTEN -> ListenScreen(store, session) { requestStartRecording("listen") }
                    AppTab.CONVERSE -> ConverseScreen(store, session) { requestStartRecording("converse") }
                    AppTab.TEXT -> TextTranslateScreen(store, session)
                    AppTab.SETTINGS -> SettingsScreen(store, session) {
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
            }

            // Bottom Tab Bar
            HorizontalDivider(color = p.border, thickness = 0.6.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.barBg.copy(alpha = if (store.hasCustomBackground) 0.84f else 0.98f))
                    .padding(vertical = 6.dp)
            ) {
                AppTab.entries.forEach { tab ->
                    val active = selectedTab == tab
                    val icon = when (tab) {
                        AppTab.LISTEN -> Icons.Rounded.GraphicEq
                        AppTab.CONVERSE -> Icons.Rounded.Groups
                        AppTab.TEXT -> Icons.Rounded.MenuBook
                        AppTab.SETTINGS -> Icons.Rounded.Tune
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                if (selectedTab != tab) {
                                    if (session.activeMode != null) session.stopRecording()
                                    selectedTab = tab
                                }
                            }
                            .padding(vertical = 4.dp)
                    ) {
                        Icon(
                            icon,
                            contentDescription = tab.title,
                            tint = if (active) p.accent else p.textSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                        Text(
                            tab.title,
                            color = if (active) p.accent else p.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        // Top Toast Banner
        AnimatedVisibility(
            visible = session.toastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
        ) {
            session.toastMessage?.let { ToastBanner(it) }
        }
    }

    if (showModelSwitcher) {
        ModelSwitcherDialog(
            store = store,
            session = session,
            onDismiss = { showModelSwitcher = false },
            onManageClick = { selectedTab = AppTab.SETTINGS }
        )
    }
}
