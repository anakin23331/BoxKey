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
import com.boxkey.vault.data.MarathonTheme
import com.boxkey.vault.data.UiStyle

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
 * 密盒语义色板：
 * - 经典密盒（Alabaster & Ink / Obsidian & Graphite）：克制高对比度与柔和卡片层次。
 * - 失落星船 Marathon UESC-UI v2.0（VOLT / ETHER / STANDBY / NUCAL / PAPER）：
 *   0dp 锐利工业几何、精确磷光语义色板、48dp 建筑网格线与黑底 CRT 点阵高光色。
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
    val accentSecondary: Color = accent,
    val accentSecondarySoft: Color = accentSoft,
    val onAccentSecondary: Color = onAccent,
    val crosshair: Color = Color.Transparent,
    val crtAccent: Color = accent,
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

/* ---- Marathon UESC-UI v2.0 原版五套工业色板（逐字对齐 marathon-ui.html） ---- */

private val MarathonVoltPalette = BkColors(
    isDark = true,
    background = Color(0xFF090A0D),
    surface = Color(0xFF12141A),
    surfaceElevated = Color(0xFF1A1D26),
    surfaceMuted = Color(0xFF242834),
    border = Color(0x2BFFFFFF),
    borderStrong = Color(0x57FFFFFF),
    textPrimary = Color(0xFFF3F5F8),
    textSecondary = Color(0xFFADB6C4),
    textTertiary = Color(0xFF828C9D),
    accent = Color(0xFFC5F82A),
    accentSoft = Color(0x21C5F82A),
    onAccent = Color(0xFF090A0D),
    gold = Color(0xFFF2C94C),
    goldSoft = Color(0x29F2C94C),
    ok = Color(0xFF24D685),
    okSoft = Color(0x2624D685),
    warn = Color(0xFFF2C94C),
    warnSoft = Color(0x29F2C94C),
    danger = Color(0xFFFF4466),
    dangerSoft = Color(0x2BFF4466),
    accentSecondary = Color(0xFF8B5CF6),
    accentSecondarySoft = Color(0x2E8B5CF6),
    onAccentSecondary = Color(0xFFFFFFFF),
    crosshair = Color(0x0EFFFFFF),
    crtAccent = Color(0xFFC5F82A),
)

private val MarathonEtherPalette = BkColors(
    isDark = true,
    background = Color(0xFF070C14),
    surface = Color(0xFF0F1726),
    surfaceElevated = Color(0xFF162238),
    surfaceMuted = Color(0xFF20304D),
    border = Color(0x3882AFFF),
    borderStrong = Color(0x6B96C2FF),
    textPrimary = Color(0xFFEDF3FF),
    textSecondary = Color(0xFFA9BCE0),
    textTertiary = Color(0xFF7F97C4),
    accent = Color(0xFF45A2FF),
    accentSoft = Color(0x2B45A2FF),
    onAccent = Color(0xFF050B14),
    gold = Color(0xFFF5CB42),
    goldSoft = Color(0x29F5CB42),
    ok = Color(0xFF2AE08D),
    okSoft = Color(0x262AE08D),
    warn = Color(0xFFF5CB42),
    warnSoft = Color(0x29F5CB42),
    danger = Color(0xFFFF4D6D),
    dangerSoft = Color(0x2BFF4D6D),
    accentSecondary = Color(0xFF2EE6C5),
    accentSecondarySoft = Color(0x262EE6C5),
    onAccentSecondary = Color(0xFF041012),
    crosshair = Color(0x1082AFFF),
    crtAccent = Color(0xFF45A2FF),
)

private val MarathonStandbyPalette = BkColors(
    isDark = true,
    background = Color(0xFF0B1020),
    surface = Color(0xFF121A30),
    surfaceElevated = Color(0xFF1A2542),
    surfaceMuted = Color(0xFF243359),
    border = Color(0x40A0BEFF),
    borderStrong = Color(0x75B9D0FF),
    textPrimary = Color(0xFFF4F7FF),
    textSecondary = Color(0xFFB3C2E6),
    textTertiary = Color(0xFF8599C7),
    accent = Color(0xFF6C9CFF),
    accentSoft = Color(0x2E6C9CFF),
    onAccent = Color(0xFF070D1C),
    gold = Color(0xFFF5CF47),
    goldSoft = Color(0x29F5CF47),
    ok = Color(0xFF34E095),
    okSoft = Color(0x2634E095),
    warn = Color(0xFFF5CF47),
    warnSoft = Color(0x29F5CF47),
    danger = Color(0xFFFF5272),
    dangerSoft = Color(0x2BFF5272),
    accentSecondary = Color(0xFFE2EBFF),
    accentSecondarySoft = Color(0x29E2EBFF),
    onAccentSecondary = Color(0xFF0B1020),
    crosshair = Color(0x1387AFFF),
    crtAccent = Color(0xFF6C9CFF),
)

private val MarathonAlarmPalette = BkColors(
    isDark = true,
    background = Color(0xFF0C0B0E),
    surface = Color(0xFF151318),
    surfaceElevated = Color(0xFF1F1C24),
    surfaceMuted = Color(0xFF2B2732),
    border = Color(0x2EFFFFFF),
    borderStrong = Color(0x5CFFFFFF),
    textPrimary = Color(0xFFF7F4F6),
    textSecondary = Color(0xFFBFB6BE),
    textTertiary = Color(0xFF8E848D),
    accent = Color(0xFFFF5470),
    accentSoft = Color(0x2BFF5470),
    onAccent = Color(0xFF0C0B0E),
    gold = Color(0xFFF5CB42),
    goldSoft = Color(0x29F5CB42),
    ok = Color(0xFF24D685),
    okSoft = Color(0x2624D685),
    warn = Color(0xFFF5CB42),
    warnSoft = Color(0x29F5CB42),
    danger = Color(0xFFFF5470),
    dangerSoft = Color(0x2BFF5470),
    accentSecondary = Color(0xFFD6F848),
    accentSecondarySoft = Color(0x29D6F848),
    onAccentSecondary = Color(0xFF0C0B0E),
    crosshair = Color(0x0EFFFFFF),
    crtAccent = Color(0xFFFF5470),
)

private val MarathonSpecPalette = BkColors(
    isDark = false,
    background = Color(0xFFF3F4F0),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEAEDE7),
    surfaceMuted = Color(0xFFDDE1D9),
    border = Color(0x33121418),
    borderStrong = Color(0x7A121418),
    textPrimary = Color(0xFF121418),
    textSecondary = Color(0xFF424954),
    textTertiary = Color(0xFF68717E),
    accent = Color(0xFF121418),
    accentSoft = Color(0x14121418),
    onAccent = Color(0xFFC5F82A),
    gold = Color(0xFFB87E00),
    goldSoft = Color(0x24B87E00),
    ok = Color(0xFF0D9454),
    okSoft = Color(0x1F0D9454),
    warn = Color(0xFFB87E00),
    warnSoft = Color(0x24B87E00),
    danger = Color(0xFFDC2645),
    dangerSoft = Color(0x1FDC2645),
    accentSecondary = Color(0xFF5B3DF5),
    accentSecondarySoft = Color(0x1F5B3DF5),
    onAccentSecondary = Color(0xFFFFFFFF),
    crosshair = Color(0x12121418),
    crtAccent = Color(0xFFC5F82A),
)

/** 返回指定 Marathon 色板的精确原版令牌，供主题引擎与设置色卡共用。 */
fun marathonPaletteOf(theme: MarathonTheme): BkColors = when (theme) {
    MarathonTheme.VOLT -> MarathonVoltPalette
    MarathonTheme.ETHER -> MarathonEtherPalette
    MarathonTheme.STANDBY -> MarathonStandbyPalette
    MarathonTheme.ALARM -> MarathonAlarmPalette
    MarathonTheme.SPEC -> MarathonSpecPalette
}

val LocalBkColors = staticCompositionLocalOf { LightPalette }
val LocalBkUiStyle = staticCompositionLocalOf { UiStyle.CLASSIC }
val LocalMarathonTheme = staticCompositionLocalOf { MarathonTheme.VOLT }

object BkTheme {
    val colors: BkColors
        @Composable get() = LocalBkColors.current

    val uiStyle: UiStyle
        @Composable get() = LocalBkUiStyle.current

    val isMarathon: Boolean
        @Composable get() = LocalBkUiStyle.current == UiStyle.MARATHON

    val marathonTheme: MarathonTheme
        @Composable get() = LocalMarathonTheme.current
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

private val MarathonTypography = Typography(
    displaySmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 33.sp, letterSpacing = 0.2.sp),
    headlineMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 28.sp, letterSpacing = 0.3.sp),
    headlineSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = 0.4.sp),
    titleLarge = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = 0.3.sp),
    titleMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.25.sp),
    titleSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, lineHeight = 18.sp, letterSpacing = 0.25.sp),
    bodyLarge = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.5.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = MonoFamily, fontWeight = FontWeight.Normal, fontSize = 11.5.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.5.sp),
    labelMedium = TextStyle(fontFamily = MonoFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.6.sp),
    labelSmall = TextStyle(fontFamily = MonoFamily, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.7.sp),
)

private val BoxKeyShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** 失落星船 Marathon 严格 0px 锐角几何（`--radius-*: 0px`）。 */
private val MarathonShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)

@Composable
fun BoxKeyTheme(
    darkTheme: Boolean = false,
    uiStyle: UiStyle = UiStyle.CLASSIC,
    marathonTheme: MarathonTheme = MarathonTheme.VOLT,
    content: @Composable () -> Unit
) {
    val isMarathon = uiStyle == UiStyle.MARATHON
    val target = if (isMarathon) {
        marathonPaletteOf(marathonTheme)
    } else {
        if (darkTheme) DarkPalette else LightPalette
    }
    val effectiveDark = target.isDark
    val animSpec = tween<Color>(durationMillis = 220)

    val bg by animateColorAsState(target.background, animSpec, label = "bg")
    val surface by animateColorAsState(target.surface, animSpec, label = "surface")
    val surfaceMuted by animateColorAsState(target.surfaceMuted, animSpec, label = "surfaceMuted")
    val border by animateColorAsState(target.border, animSpec, label = "border")
    val textPrimary by animateColorAsState(target.textPrimary, animSpec, label = "textPrimary")
    val textSecondary by animateColorAsState(target.textSecondary, animSpec, label = "textSecondary")
    val accent by animateColorAsState(target.accent, animSpec, label = "accent")

    val colors = target.copy(
        background = bg,
        surface = surface,
        surfaceMuted = surfaceMuted,
        border = border,
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        accent = accent,
    )

    val scheme = if (effectiveDark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = colors.accentSoft,
            onPrimaryContainer = colors.accent,
            secondary = colors.accentSecondary,
            onSecondary = colors.onAccentSecondary,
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
            secondary = colors.accentSecondary,
            onSecondary = colors.onAccentSecondary,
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

    CompositionLocalProvider(
        LocalBkColors provides colors,
        LocalBkUiStyle provides uiStyle,
        LocalMarathonTheme provides marathonTheme
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = if (isMarathon) MarathonTypography else BoxKeyTypography,
            shapes = if (isMarathon) MarathonShapes else BoxKeyShapes
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.background)
            ) {
                if (isMarathon) {
                    MarathonBackgroundGrid(gridColor = colors.crosshair)
                }
                content()
                if (isMarathon) {
                    MarathonThemeShutterOverlay(
                        triggerKey = uiStyle to marathonTheme,
                        accentColor = colors.crtAccent
                    )
                }
            }
        }
    }
}
