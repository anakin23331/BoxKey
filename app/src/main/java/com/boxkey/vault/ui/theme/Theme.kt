package com.boxkey.vault.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.R

val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_semibold, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

val MonoFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
)

/**
 * 密盒语义色板：克制、高对比度、零视觉噪音。
 * 浅色（Alabaster & Ink）：柔和冷暖中性浅灰底衬托纯白分组卡片。
 * 深色（Obsidian & Graphite）：深曜石底 + 石墨抬升卡片 + 极细描边。
 */
@Immutable
data class BkColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val border: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val gold: Color,
    val goldSoft: Color,
    val ok: Color,
    val okSoft: Color,
    val warn: Color,
    val warnSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val monoFamily: FontFamily = MonoFamily,
)

private val LightPalette = BkColors(
    isDark = false,
    background = Color(0xFFF4F5F8),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceMuted = Color(0xFFECEEF3),
    border = Color(0xFFE4E7EE),
    borderStrong = Color(0xFFCED4E0),
    textPrimary = Color(0xFF10131A),
    textSecondary = Color(0xFF555D6E),
    textTertiary = Color(0xFF8A92A3),
    accent = Color(0xFF1F5EFF),
    accentSoft = Color(0x141F5EFF),
    onAccent = Color(0xFFFFFFFF),
    gold = Color(0xFFD97706),
    goldSoft = Color(0x1AD97706),
    ok = Color(0xFF15803D),
    okSoft = Color(0xFFE7F6EC),
    warn = Color(0xFFB45309),
    warnSoft = Color(0xFFFEF3C7),
    danger = Color(0xFFDC2626),
    dangerSoft = Color(0xFFFEECEC),
)

private val DarkPalette = BkColors(
    isDark = true,
    background = Color(0xFF0B0D11),
    surface = Color(0xFF14171E),
    surfaceElevated = Color(0xFF1B1F29),
    surfaceMuted = Color(0xFF1E222B),
    border = Color(0xFF242936),
    borderStrong = Color(0xFF343B4C),
    textPrimary = Color(0xFFF2F4F8),
    textSecondary = Color(0xFF9AA3B3),
    textTertiary = Color(0xFF666F80),
    accent = Color(0xFF4D82FF),
    accentSoft = Color(0x1F4D82FF),
    onAccent = Color(0xFFFFFFFF),
    gold = Color(0xFFFBBF24),
    goldSoft = Color(0x1FFBBF24),
    ok = Color(0xFF34D399),
    okSoft = Color(0xFF0F2920),
    warn = Color(0xFFFBBF24),
    warnSoft = Color(0xFF2A210C),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF2B1316),
)

val LocalBkColors = staticCompositionLocalOf { LightPalette }

object BkTheme {
    val colors: BkColors
        @Composable get() = LocalBkColors.current
}

private val BoxKeyTypography = Typography(
    displaySmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = (-0.1).sp),
    titleSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
)

private val BoxKeyShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun BoxKeyTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val target = if (darkTheme) DarkPalette else LightPalette
    val animSpec = tween<Color>(durationMillis = 220)

    val bg by animateColorAsState(target.background, animSpec, label = "bg")
    val surface by animateColorAsState(target.surface, animSpec, label = "surface")
    val surfaceMuted by animateColorAsState(target.surfaceMuted, animSpec, label = "surfaceMuted")
    val border by animateColorAsState(target.border, animSpec, label = "border")
    val textPrimary by animateColorAsState(target.textPrimary, animSpec, label = "textPrimary")
    val textSecondary by animateColorAsState(target.textSecondary, animSpec, label = "textSecondary")

    val colors = target.copy(
        background = bg,
        surface = surface,
        surfaceMuted = surfaceMuted,
        border = border,
        textPrimary = textPrimary,
        textSecondary = textSecondary,
    )

    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = colors.accentSoft,
            onPrimaryContainer = colors.accent,
            secondary = colors.textSecondary,
            onSecondary = colors.background,
            secondaryContainer = colors.surfaceMuted,
            onSecondaryContainer = colors.textPrimary,
            tertiary = colors.gold,
            onTertiary = colors.background,
            background = colors.background,
            onBackground = colors.textPrimary,
            surface = colors.surface,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceMuted,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.borderStrong,
            outlineVariant = colors.border,
            error = colors.danger,
            errorContainer = colors.dangerSoft,
            onError = Color.White,
            onErrorContainer = colors.danger,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = colors.accentSoft,
            onPrimaryContainer = colors.accent,
            secondary = colors.textSecondary,
            onSecondary = Color.White,
            secondaryContainer = colors.surfaceMuted,
            onSecondaryContainer = colors.textPrimary,
            tertiary = colors.gold,
            onTertiary = Color.White,
            background = colors.background,
            onBackground = colors.textPrimary,
            surface = colors.surface,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceMuted,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.borderStrong,
            outlineVariant = colors.border,
            error = colors.danger,
            errorContainer = colors.dangerSoft,
            onError = Color.White,
            onErrorContainer = colors.danger,
        )
    }

    CompositionLocalProvider(LocalBkColors provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = BoxKeyTypography,
            shapes = BoxKeyShapes
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.background)
            ) {
                content()
            }
        }
    }
}
