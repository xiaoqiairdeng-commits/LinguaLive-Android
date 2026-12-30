package com.personal.lingualive.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class LinguaPalette(
    val isLight: Boolean,
    val bg: Color,
    val barBg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val chipBg: Color,
    val border: Color,
    val accent: Color,
    val accentCyan: Color,
    val danger: Color,
    val success: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color
)

val DarkPalette = LinguaPalette(
    isLight = false,
    bg = Color(0xFF0B0D12),
    barBg = Color(0xFF0E111A),
    surface = Color(0xFF141824),
    surfaceElevated = Color(0xFF1B2133),
    chipBg = Color.White.copy(alpha = 0.08f),
    border = Color.White.copy(alpha = 0.09f),
    accent = Color(0xFF6E85F7),
    accentCyan = Color(0xFF38D9F5),
    danger = Color(0xFFE5485B),
    success = Color(0xFF35C98B),
    textPrimary = Color(0xFFF3F5FA),
    textSecondary = Color(0xFF99A3B8),
    textMuted = Color(0xFF6C768C)
)

val LightPalette = LinguaPalette(
    isLight = true,
    bg = Color(0xFFF5F7FB),
    barBg = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEDF1F8),
    chipBg = Color(0xFF0F172A).copy(alpha = 0.06f),
    border = Color(0xFF0F172A).copy(alpha = 0.08f),
    accent = Color(0xFF4F67E8),
    accentCyan = Color(0xFF0A99B8),
    danger = Color(0xFFE5485B),
    success = Color(0xFF16A36E),
    textPrimary = Color(0xFF111827),
    textSecondary = Color(0xFF4B5563),
    textMuted = Color(0xFF8A94A6)
)

val LocalLinguaPalette = staticCompositionLocalOf { LightPalette }
