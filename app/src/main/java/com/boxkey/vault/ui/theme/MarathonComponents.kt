package com.boxkey.vault.ui.theme

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/* ============================================================================
 * MARATHON // UESC-UI v2.0 — 1:1 GRAPHIC REALISM UI COMPONENT LIBRARY
 *
 * 逐像素复刻 marathon-ui.html 核心工业组件：
 *   1. MarathonSplitBadge       (.mui-tag--split: [■ 2x2像素标 | 高反差白底黑字标签])
 *   2. MarathonSolidBadge       (.mui-tag--solid: 实心酸性伏特/危险红/薄荷绿标签)
 *   3. MarathonReticlePlus      (.mui-reticle-plus: 26dp 四角 L 型准星括弧 [+])
 *   4. MarathonCheckerAnchor    (.mui-checker-anchor: 2x2 工业棋盘锚点)
 *   5. MarathonKeycap           (.mui-kbd: 战术键帽标签 [COPY] / [EDIT] / [CSV])
 *   6. MarathonVaultCard        (.mui-card: 3px 顶色条 + 顶白扫光 + Header/Body/Footer + ReticlePlus + ClickBurst)
 *   7. MarathonSectorCrtCard    (完全复刻官方 6 联 CRT 点阵卡，融入真实功能指标)
 *   8. MarathonHudSnackbarHost  (.mui-toast: 44dp 左侧实心色块 + HUD 编码 + 底部节段式倒计时进度条)
 *   9. MarathonModalShell       (.mui-modal: 实心主色/危险红顶栏 + 底部双角 9dp 准星绘制动效 + 纯黑底脚)
 *  10. MarathonListItemRow      (.mui-list-item: 左侧 3dp 主色纵条弹入 + 右移反馈 + 指尖 ClickBurst)
 * ============================================================================ */

enum class MarathonCardStrip {
    VOLT,
    MINT,
    VIOLET,
    DANGER,
    WHITE,
    NONE
}

@Composable
fun MarathonCardStrip.resolveColor(): Color {
    val c = BkTheme.colors
    return when (this) {
        MarathonCardStrip.VOLT -> c.accent
        MarathonCardStrip.MINT -> c.ok
        MarathonCardStrip.VIOLET -> c.accentSecondary
        MarathonCardStrip.DANGER -> c.danger
        MarathonCardStrip.WHITE -> c.textPrimary
        MarathonCardStrip.NONE -> Color.Transparent
    }
}

/* ============ 1. Iconic Split Two-Tone Badge（1:1 `.mui-tag--split`） ============ */

/**
 * 1:1 复刻 Marathon 官方双色拼装徽章 `[■ PIXEL | LABEL]`：
 * 左侧 24×24dp 纯黑方框配 2×2 像素图标（或矢量图标），右侧纯白实心块配纯黑大写粗体等宽字。
 */
@Composable
fun MarathonSplitBadge(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    pixelGlyphSeed: Int = 0
) {
    val c = BkTheme.colors
    Row(
        modifier = modifier
            .height(24.dp)
            .background(Color.White),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(Color.Black)
                .border(1.dp, Color.White.copy(alpha = 0.24f)),
            contentAlignment = Alignment.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            } else {
                // 1:1 截图中的 2×2 / 3×3 像素阵列标志（每张卡对应微调像素格局）
                Canvas(Modifier.size(10.dp)) {
                    val cell = size.width / 3f
                    val gap = 0.7f
                    val pattern = when (pixelGlyphSeed % 4) {
                        0 -> intArrayOf(1, 0, 1, 0, 1, 0, 1, 0, 1) // X 像素阵
                        1 -> intArrayOf(1, 1, 0, 1, 0, 1, 0, 1, 1) // 对角芯片阵
                        2 -> intArrayOf(0, 1, 0, 1, 1, 1, 0, 1, 0) // 十字准星阵
                        else -> intArrayOf(1, 1, 1, 1, 0, 1, 1, 1, 1) // 框型核心阵
                    }
                    for (r in 0 until 3) {
                        for (col in 0 until 3) {
                            if (pattern[r * 3 + col] == 1) {
                                drawRect(
                                    color = Color.White,
                                    topLeft = Offset(col * cell + gap * 0.5f, r * cell + gap * 0.5f),
                                    size = Size(cell - gap, cell - gap)
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            text = label.uppercase(),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = c.monoFamily,
            letterSpacing = 0.85.sp,
            color = Color.Black,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

/* ============ 2. Solid High-Contrast Badge（1:1 `.mui-tag--solid`） ============ */

@Composable
fun MarathonSolidBadge(
    label: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = BkTheme.colors.accent,
    contentColor: Color = BkTheme.colors.onAccent
) {
    val c = BkTheme.colors
    Box(
        modifier = modifier
            .height(24.dp)
            .background(backgroundColor)
            .border(1.dp, backgroundColor)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label.uppercase(),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = c.monoFamily,
            letterSpacing = 0.85.sp,
            color = contentColor,
            maxLines = 1
        )
    }
}

/* ============ 3. Corner-Bracketed [ + ] Expand Reticle（1:1 `.mui-reticle-plus`） ============ */

@Composable
fun MarathonReticlePlus(
    modifier: Modifier = Modifier,
    symbol: String = "+",
    active: Boolean = false,
    size: Dp = 26.dp,
    accentColor: Color = BkTheme.colors.accent
) {
    val c = BkTheme.colors
    val inkColor by animateColorAsState(
        targetValue = if (active) accentColor else c.textSecondary,
        animationSpec = tween(140),
        label = "reticlePlusColor"
    )
    val bracketAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0.48f,
        animationSpec = tween(140),
        label = "reticlePlusAlpha"
    )
    val outset by animateDpAsState(
        targetValue = if (active) (-1.5).dp else 0.dp,
        animationSpec = tween(160, easing = MarathonSnapEasing),
        label = "reticlePlusOutset"
    )

    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                val arm = 5.dp.toPx()
                val stroke = 1.2.dp.toPx()
                val pad = outset.toPx()
                val col = inkColor.copy(alpha = bracketAlpha)
                val l = pad
                val t = pad
                val r = this.size.width - pad
                val b = this.size.height - pad
                // 四角 L 型瞄准括弧
                drawLine(col, Offset(l, t), Offset(l + arm, t), stroke)
                drawLine(col, Offset(l, t), Offset(l, t + arm), stroke)
                drawLine(col, Offset(r - arm, t), Offset(r, t), stroke)
                drawLine(col, Offset(r, t), Offset(r, t + arm), stroke)
                drawLine(col, Offset(l, b - arm), Offset(l, b), stroke)
                drawLine(col, Offset(l, b), Offset(l + arm, b), stroke)
                drawLine(col, Offset(r - arm, b), Offset(r, b), stroke)
                drawLine(col, Offset(r, b - arm), Offset(r, b), stroke)
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = c.monoFamily,
            color = inkColor,
            lineHeight = 14.sp
        )
    }
}

/* ============ 4. 2×2 Checkerboard Anchor（1:1 `.mui-checker-anchor`） ============ */

@Composable
fun MarathonCheckerAnchor(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = BkTheme.colors.textPrimary,
    borderColor: Color = BkTheme.colors.borderStrong
) {
    Canvas(
        modifier = modifier
            .size(size)
            .border(1.dp, borderColor)
    ) {
        val hw = this.size.width * 0.5f
        val hh = this.size.height * 0.5f
        drawRect(tint, Offset.Zero, Size(hw, hh))
        drawRect(tint, Offset(hw, hh), Size(hw, hh))
    }
}

/* ============ 5. Tactile Keycap Hint / Action Chip（1:1 `.mui-kbd`） ============ */

@Composable
fun MarathonKeycap(
    label: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    accentColor: Color = BkTheme.colors.accent,
    onClick: (() -> Unit)? = null
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val burstState = rememberMarathonBurstState()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val bg = when {
        highlighted -> accentColor
        pressed -> c.surfaceMuted
        else -> c.surfaceElevated
    }
    val fg = if (highlighted) c.onAccent else c.textPrimary
    val border = if (highlighted || pressed) accentColor else c.borderStrong

    Box(
        modifier = modifier
            .heightIn(min = 24.dp)
            .background(bg)
            .border(1.dp, border)
            .clipToBounds()
            .then(
                if (onClick != null) {
                    Modifier
                        .marathonClickBurst(
                            state = burstState,
                            variant = BurstVariant.SHARDS,
                            color = if (highlighted) c.onAccent else accentColor
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            burstState.fire()
                            onClick()
                        }
                } else Modifier
            )
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label.uppercase(),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = c.monoFamily,
            letterSpacing = 0.6.sp,
            color = fg,
            maxLines = 1
        )
    }
}

/* ============ 6. Complete 1:1 Marathon Vault Card（`.mui-card`） ============ */

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MarathonVaultCard(
    modifier: Modifier = Modifier,
    strip: MarathonCardStrip = MarathonCardStrip.VOLT,
    stripColorOverride: Color? = null,
    active: Boolean = false,
    code: String? = null,
    title: String? = null,
    subtitle: String? = null,
    badge: (@Composable () -> Unit)? = null,
    footerLeft: (@Composable RowScope.() -> Unit)? = null,
    footerCaption: String? = null,
    reticleSymbol: String? = null,
    burstVariant: BurstVariant = BurstVariant.SHARDS,
    scanTrigger: Int = 0,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    bodyPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val burstState = rememberMarathonBurstState()
    val gleamAnim = remember { Animatable(0f) }
    var gleamTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(gleamTick) {
        if (gleamTick > 0) {
            gleamAnim.snapTo(0f)
            gleamAnim.animateTo(1f, tween(240, easing = MarathonSnapEasing))
            gleamAnim.animateTo(0f, tween(180))
        }
    }

    val stripColor = stripColorOverride ?: strip.resolveColor()
    val highlighted = active || pressed
    val borderColor by animateColorAsState(
        targetValue = when {
            active -> c.accent
            pressed -> c.textPrimary
            else -> c.border
        },
        animationSpec = tween(140, easing = MarathonSnapEasing),
        label = "mCardBorder"
    )
    val liftY by animateDpAsState(
        targetValue = if (pressed && onClick != null) (-1.5).dp else 0.dp,
        animationSpec = tween(120, easing = MarathonSnapEasing),
        label = "mCardLift"
    )
    val interactive = onClick != null || onLongClick != null

    val cardBase = modifier
        .fillMaxWidth()
        .graphicsLayer { translationY = liftY.toPx() }
        .background(c.surface)
        .border(1.dp, borderColor)
        .clipToBounds()
        .then(
            if (interactive) {
                Modifier
                    .marathonClickBurst(
                        state = burstState,
                        variant = burstVariant,
                        color = if (stripColor != Color.Transparent) stripColor else c.accent
                    )
                    .combinedClickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            gleamTick++
                            burstState.fire()
                            onClick?.invoke()
                        },
                        onLongClick = onLongClick?.let { longAction ->
                            {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                burstState.fire()
                                longAction()
                            }
                        }
                    )
            } else Modifier
        )

    MarathonScanSweepBox(
        modifier = cardBase,
        direction = ScanDirection.HORIZONTAL,
        color = if (stripColor != Color.Transparent) stripColor else c.accent,
        triggerKey = scanTrigger
    ) {
        Column(Modifier.fillMaxWidth()) {
            // 1:1 Signature 3px Vault Rarity Top Strip + Interactive White Scanning Gleam (`.mui-card--interactive::before`)
            if (strip != MarathonCardStrip.NONE || stripColorOverride != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(stripColor)
                ) {
                    val gleamFrac = if (pressed) 1f else gleamAnim.value
                    if (gleamFrac > 0.01f) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(gleamFrac.coerceIn(0f, 1f))
                                .background(c.textPrimary)
                        )
                    }
                }
            }

            // Optional 1:1 `.mui-card-header`
            if (code != null || title != null || badge != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f)) {
                        if (code != null) {
                            Text(
                                text = code.uppercase(),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = c.monoFamily,
                                letterSpacing = 1.2.sp,
                                color = if (active || strip == MarathonCardStrip.VOLT) c.accent else stripColor.takeIf { it != Color.Transparent } ?: c.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (title != null) {
                            if (code != null) Spacer(Modifier.height(3.dp))
                            Text(
                                text = title,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (subtitle != null) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                fontSize = 11.5.sp,
                                color = c.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (badge != null) {
                        Spacer(Modifier.width(10.dp))
                        badge()
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = c.border)
            }

            // Card Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bodyPadding),
                content = content
            )

            // Optional 1:1 `.mui-card-footer`（#1A1D26 Elevated 底栏 + 左等宽副注 + 右 `[+]` 瞄准准星）
            if (footerLeft != null || footerCaption != null || reticleSymbol != null) {
                HorizontalDivider(thickness = 1.dp, color = c.border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.surfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (footerLeft != null) {
                            footerLeft()
                        } else if (footerCaption != null) {
                            Text(
                                text = footerCaption,
                                fontSize = 11.sp,
                                fontFamily = c.monoFamily,
                                letterSpacing = 0.5.sp,
                                color = c.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (reticleSymbol != null) {
                        Spacer(Modifier.width(10.dp))
                        MarathonReticlePlus(
                            symbol = reticleSymbol,
                            active = highlighted,
                            accentColor = if (stripColor != Color.Transparent) stripColor else c.accent
                        )
                    }
                }
            }
        }
    }
}

/* ============ 7. 1:1 Official Marathon Sector CRT Dot-Matrix Telemetry Card ============ */

data class MarathonSectorKpi(
    val label: String,
    val value: Int,
    val suffix: String = "",
    val padZero: Int = 2,
    val accent: Boolean = false
)

/**
 * 1:1 复刻用户截图中官方 6 联 CRT 点阵卡的完整骨架与视觉冲击力，
 * 并与密盒真实业务指标（条目总数/置顶/2FA 倒计时/审计健康度/回收站统计等）深度融合，
 * 点击可触发业务跳转或刷新扫描，非孤立演示玩具。
 */
@Composable
fun MarathonSectorCrtCard(
    code: String,
    title: String,
    badgeLabel: String,
    variant: DotMatrixVariant,
    tone: DotMatrixTone,
    strip: MarathonCardStrip,
    footerCaption: String,
    kpis: List<MarathonSectorKpi>,
    modifier: Modifier = Modifier,
    solidBadge: Boolean = false,
    active: Boolean = false,
    dotShape: DotMatrixShape = DotMatrixShape.TRIANGLE,
    progress: Float? = null,
    speed: Float = 0.92f,
    pixelGlyphSeed: Int = 0,
    reticleSymbol: String = "+",
    scanTrigger: Int = 0,
    onClick: (() -> Unit)? = null
) {
    val c = BkTheme.colors
    val crtHeight = 118.dp
    val matrixSize = 98.dp
    val matrixWidth = if (variant == DotMatrixVariant.COLUMN) 142.dp else matrixSize

    MarathonVaultCard(
        modifier = modifier,
        strip = strip,
        active = active,
        code = code,
        title = title,
        badge = {
            if (solidBadge) {
                MarathonSolidBadge(label = badgeLabel)
            } else {
                MarathonSplitBadge(label = badgeLabel, pixelGlyphSeed = pixelGlyphSeed)
            }
        },
        footerCaption = footerCaption,
        reticleSymbol = reticleSymbol,
        scanTrigger = scanTrigger,
        bodyPadding = 12.dp,
        onClick = onClick
    ) {
        // 1:1 截图中的纯黑 CRT 点阵视口 + 右侧工业遥测 KPI 纵列
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MarathonCrtViewport(
                modifier = Modifier
                    .weight(1.35f)
                    .height(crtHeight),
                borderColor = if (active) c.accent.copy(alpha = 0.55f) else c.border
            ) {
                MarathonDotMatrix(
                    variant = variant,
                    width = matrixWidth,
                    height = matrixSize,
                    tone = tone,
                    shape = dotShape,
                    density = DotMatrixDensity.MEDIUM,
                    progress = progress,
                    speed = speed,
                    crt = true,
                    onDarkViewport = true
                )
            }

            if (kpis.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(0.95f)
                        .height(crtHeight),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    kpis.take(2).forEach { kpi ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .background(c.background)
                                .border(1.dp, if (kpi.accent) c.accent.copy(alpha = 0.6f) else c.border)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = kpi.label.uppercase(),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = c.monoFamily,
                                letterSpacing = 0.8.sp,
                                color = c.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            MarathonNumberTicker(
                                targetValue = kpi.value,
                                suffix = kpi.suffix,
                                padZero = kpi.padZero,
                                color = if (kpi.accent) c.accent else c.textPrimary,
                                flashColor = c.accent,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ============ 8. In-Game HUD Snackbar Host（1:1 `.mui-toast`） ============ */

/**
 * 1:1 复刻 Marathon 游戏内右上/底部 HUD 通知条（`.mui-toast`）：
 * 左侧 44dp 实心语义色图标柱 + `[HUD_CODE]` 编码 + 粗体消息 + 战术键帽操作按钮 +
 * 底部节段式像素倒计时条（`repeating-linear-gradient`）。
 * 经典模式下原样退回原生 `SnackbarHost`。
 */
@Composable
fun BkAdaptiveSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    if (!BkTheme.isMarathon) {
        SnackbarHost(hostState = hostState, modifier = modifier)
        return
    }

    val c = BkTheme.colors
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
    ) { data: SnackbarData ->
        val msg = data.visuals.message
        val isError = msg.contains("失败") || msg.contains("错误") || msg.contains("无效") ||
            msg.contains("error", ignoreCase = true) || msg.contains("failed", ignoreCase = true)
        val isWarn = !isError && (msg.contains("删除") || msg.contains("清空") || msg.contains("回收站") ||
            msg.contains("deleted", ignoreCase = true) || msg.contains("trash", ignoreCase = true))
        val colBg = when {
            isError -> c.danger
            isWarn -> c.warn
            else -> c.ok
        }
        val colFg = if (isError) Color.White else Color.Black
        val hudCode = when {
            isError -> "ERR // SIGNAL_FAULT"
            isWarn -> "WARN // VAULT_STATE"
            else -> "OK // 0x00_SYNC"
        }
        val icon = when {
            isError -> Icons.Filled.Warning
            isWarn -> Icons.Filled.Info
            else -> Icons.Filled.Check
        }
        val durationMs = when (data.visuals.duration) {
            SnackbarDuration.Long -> 6500
            SnackbarDuration.Indefinite -> 9000
            SnackbarDuration.Short -> 3600
        }
        val timerProgress = remember(data) { Animatable(1f) }
        LaunchedEffect(data) {
            timerProgress.snapTo(1f)
            timerProgress.animateTo(0f, tween(durationMs, easing = LinearEasing))
        }

        AnimatedContent(
            targetState = data,
            transitionSpec = {
                (slideInHorizontally(tween(220, easing = MarathonSnapEasing)) { it / 3 } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(tween(180, easing = MarathonSnapEasing)) { it / 3 } + fadeOut(tween(150)))
            },
            label = "marathonHudToast"
        ) { current ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .background(c.surface)
                    .border(1.dp, c.borderStrong)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .heightIn(min = 54.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左侧 44dp 实心语义色柱
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .fillMaxHeight()
                            .background(colBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = colFg,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // 正文 + HUD 编码
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 11.dp)
                    ) {
                        Text(
                            text = hudCode,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = c.monoFamily,
                            letterSpacing = 1.sp,
                            color = colBg,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = current.visuals.message,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // 可选操作键帽
                    current.visuals.actionLabel?.let { actionText ->
                        Box(Modifier.padding(end = 10.dp)) {
                            MarathonKeycap(
                                label = actionText,
                                highlighted = true,
                                accentColor = colBg,
                                onClick = { current.performAction() }
                            )
                        }
                    }
                }

                // 底部 3dp 节段式像素倒计时条（1:1 `.mui-toast-timer`）
                Canvas(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 44.dp)
                        .height(3.dp)
                ) {
                    drawRect(c.border)
                    val activeW = size.width * timerProgress.value.coerceIn(0f, 1f)
                    val segW = 5.dp.toPx()
                    val step = 7.dp.toPx()
                    var sx = 0f
                    while (sx < activeW) {
                        drawRect(colBg, Offset(sx, 0f), Size(minOf(segW, activeW - sx), size.height))
                        sx += step
                    }
                }
            }
        }
    }
}

/* ============ 9. Faction Contract Modal Shell（1:1 `.mui-modal`） ============ */

/**
 * 1:1 复刻 Marathon 阵营合约弹窗（`.mui-modal`）：
 * 顶部实心主色/危险红通栏带 `[CODE]` 编码 + 大标题 + `[✕]` 关闭键，
 * 底部左右双角 9dp 准星括弧开场从 1.6× 收缩锁定（`mui-modal-reticle`, 260ms），
 * 底部 `#090A0D` Void 操作区。
 */
@Composable
fun MarathonModalShell(
    code: String,
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    darkHeader: Boolean = false,
    footer: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = BkTheme.colors
    val reticleAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        reticleAnim.animateTo(1f, tween(260, easing = MarathonSnapEasing))
    }
    val headBg = when {
        danger -> c.danger
        darkHeader -> c.background
        else -> c.accent
    }
    val headFg = when {
        danger -> Color.White
        darkHeader -> c.textPrimary
        else -> c.onAccent
    }
    val reticleColor = if (danger) c.danger else c.accent

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(c.surface)
            .border(1.dp, if (danger) c.danger else c.borderStrong)
            .drawWithContent {
                drawContent()
                // 1:1 `.mui-modal::before / ::after` 底部双角 9dp 准星绘制锁定动效
                val p = reticleAnim.value
                val scale = 1.6f - 0.6f * p
                val arm = 9.dp.toPx() * scale
                val stroke = 2.dp.toPx()
                val pad = 4.dp.toPx()
                val alpha = 0.85f * p
                val col = reticleColor.copy(alpha = alpha)
                val h = size.height
                val w = size.width
                // 左下
                drawLine(col, Offset(pad, h - pad - arm), Offset(pad, h - pad), stroke)
                drawLine(col, Offset(pad, h - pad), Offset(pad + arm, h - pad), stroke)
                // 右下
                drawLine(col, Offset(w - pad - arm, h - pad), Offset(w - pad, h - pad), stroke)
                drawLine(col, Offset(w - pad, h - pad - arm), Offset(w - pad, h - pad), stroke)
            }
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (darkHeader) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(if (danger) c.danger else c.accent)
                )
            }
            // Bold Marathon Contract Solid Header Band
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headBg)
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = code.uppercase(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        letterSpacing = 1.2.sp,
                        color = headFg.copy(alpha = 0.78f),
                        maxLines = 1
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = headFg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(Color.Black.copy(alpha = 0.14f))
                        .border(1.dp, headFg.copy(alpha = 0.28f))
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        tint = headFg,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (darkHeader) {
                HorizontalDivider(thickness = 1.dp, color = c.border)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                content = content
            )

            if (footer != null) {
                HorizontalDivider(thickness = 1.dp, color = c.border)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.background)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    content = footer
                )
            }
        }
    }
}

/* ============ 10. Interactive Industrial List Row（1:1 `.mui-list-item`） ============ */

@Composable
fun MarathonListItemRow(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    accentColor: Color = BkTheme.colors.accent,
    burstVariant: BurstVariant = BurstVariant.RETICLE,
    content: @Composable RowScope.() -> Unit
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val burstState = rememberMarathonBurstState()
    val active = selected || pressed

    val barScale by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(150, easing = MarathonSnapEasing),
        label = "mListBarScale"
    )
    val nudgeX by animateDpAsState(
        targetValue = if (pressed && onClick != null) 4.dp else 0.dp,
        animationSpec = tween(140, easing = MarathonSnapEasing),
        label = "mListNudge"
    )
    val rowBg by animateColorAsState(
        targetValue = if (active) c.surfaceElevated else Color.Transparent,
        animationSpec = tween(120),
        label = "mListBg"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(rowBg)
            .clipToBounds()
            .then(
                if (onClick != null) {
                    Modifier
                        .marathonClickBurst(
                            state = burstState,
                            variant = burstVariant,
                            color = accentColor
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            burstState.fire()
                            onClick()
                        }
                } else Modifier
            )
            .drawWithContent {
                drawContent()
                // 左侧 3dp 主色纵条（1:1 `.mui-list-item::before`，纯绘制层零布局开销）
                if (barScale > 0.01f) {
                    val barH = size.height * barScale
                    val topY = (size.height - barH) * 0.5f
                    drawRect(
                        color = accentColor,
                        topLeft = Offset(0f, topY),
                        size = Size(3.dp.toPx(), barH)
                    )
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(x = nudgeX),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/* ============ 11. 顶栏紧凑 CRT 活体点阵徽章（0 额外纵高，有机融入各页标题） ============ */

/**
 * 28×28dp 纯黑 CRT 点阵徽章：直接替代顶栏静态图标，不占用一像素列表视野，
 * 让 6 大点阵引擎有机活在每个页面的标题锚点里。
 */
@Composable
fun MarathonTopCrtEmblem(
    variant: DotMatrixVariant,
    tone: DotMatrixTone = DotMatrixTone.PRIMARY,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    borderColor: Color = BkTheme.colors.borderStrong,
    shape: DotMatrixShape = DotMatrixShape.TRIANGLE,
    speed: Float = 0.92f
) {
    Box(
        modifier = modifier
            .size(size)
            .background(Color.Black)
            .border(1.dp, borderColor)
            .clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        MarathonDotMatrix(
            variant = variant,
            size = size - 4.dp,
            tone = tone,
            shape = shape,
            density = DotMatrixDensity.LOW,
            speed = speed,
            crt = false,
            onDarkViewport = true
        )
    }
}

/* ============ 12. 全局统一双风格对话框与底部面板适配器（1:1 Marathon 合约窗 / 经典原生弹窗） ============ */

/**
 * 全局统一双风格弹窗：
 * - 经典模式：原样渲染 Material3 `AlertDialog`；
 * - Marathon 模式：自动升级为 1:1 阵营合约弹窗（实心主色/危险红顶栏 + `[CODE]` 眉标 + `[✕]` +
 *   底部双角 9dp 准星收缩动效 + `#090A0D` Void 底脚与 `MarathonActionSlab` 按钮）。
 */
@Composable
fun BkAdaptiveDialog(
    onDismissRequest: () -> Unit,
    title: String,
    code: String = "VAULT // ACTION",
    danger: Boolean = false,
    darkHeader: Boolean = false,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    dismissText: String? = null,
    onDismissClick: (() -> Unit)? = onDismissRequest,
    dismissEnabled: Boolean = true,
    properties: DialogProperties = DialogProperties(),
    content: @Composable ColumnScope.() -> Unit
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = properties
        ) {
            MarathonModalShell(
                code = code,
                title = title,
                danger = danger,
                darkHeader = darkHeader,
                onDismiss = {
                    if (dismissEnabled) onDismissRequest()
                },
                footer = if (confirmText != null || dismissText != null) {
                    {
                        if (dismissText != null && onDismissClick != null) {
                            MarathonActionSlab(
                                onClick = onDismissClick,
                                enabled = dismissEnabled,
                                backgroundColor = c.surfaceElevated,
                                borderColor = c.borderStrong,
                                burstColor = c.accent,
                                burstVariant = BurstVariant.RETICLE
                            ) {
                                Text(
                                    text = dismissText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textSecondary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }
                        }
                        if (dismissText != null && confirmText != null) {
                            Spacer(Modifier.width(8.dp))
                        }
                        if (confirmText != null && onConfirm != null) {
                            val btnBg = if (danger) c.danger else c.accent
                            val btnFg = if (danger) Color.White else c.onAccent
                            MarathonActionSlab(
                                onClick = onConfirm,
                                enabled = confirmEnabled,
                                backgroundColor = if (confirmEnabled) btnBg else c.surfaceMuted,
                                borderColor = if (confirmEnabled) btnBg else c.border,
                                burstColor = btnFg,
                                burstVariant = BurstVariant.SHARDS
                            ) {
                                Text(
                                    text = confirmText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (confirmEnabled) btnFg else c.textTertiary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                } else null,
                content = content
            )
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
        containerColor = c.surface,
        title = {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        },
        confirmButton = {
            if (confirmText != null && onConfirm != null) {
                TextButton(onClick = onConfirm, enabled = confirmEnabled) {
                    Text(
                        text = confirmText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            !confirmEnabled -> c.textTertiary
                            danger -> c.danger
                            else -> c.accent
                        }
                    )
                }
            }
        },
        dismissButton = if (dismissText != null && onDismissClick != null) {
            {
                TextButton(onClick = onDismissClick, enabled = dismissEnabled) {
                    Text(
                        text = dismissText,
                        fontSize = 14.sp,
                        color = c.textSecondary
                    )
                }
            }
        } else null
    )
}

/**
 * 全局统一双风格底部面板：
 * - 经典模式：原样渲染圆角 `ModalBottomSheet`（带 DragHandle）；
 * - Marathon 模式：0dp 锐角 `ModalBottomSheet(dragHandle = null)` + 实心主色/危险红合约顶栏（带 `[CODE]` 眉标、大标题、可选副标题、`[✕]` 与自定义右侧扩展）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BkAdaptiveBottomSheet(
    onDismissRequest: () -> Unit,
    title: String,
    code: String = "VAULT // PANEL",
    subtitle: String? = null,
    danger: Boolean = false,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    headerTrailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = c.surface,
        dragHandle = if (isMarathon) null else { { BottomSheetDefaults.DragHandle() } },
        shape = if (isMarathon) RoundedCornerShape(0.dp) else BottomSheetDefaults.ExpandedShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            if (isMarathon) {
                val headBg = if (danger) c.danger else c.accent
                val headFg = if (danger) Color.White else c.onAccent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(headBg)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = code.uppercase(),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = c.monoFamily,
                            letterSpacing = 1.2.sp,
                            color = headFg.copy(alpha = 0.78f),
                            maxLines = 1
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = title,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = headFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                fontSize = 11.5.sp,
                                fontFamily = c.monoFamily,
                                color = headFg.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (headerTrailing != null) {
                        Spacer(Modifier.width(8.dp))
                        headerTrailing()
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .background(Color.Black.copy(alpha = 0.14f))
                            .border(1.dp, headFg.copy(alpha = 0.28f))
                            .clickable { onDismissRequest() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            tint = headFg,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            content()
        }
    }
}
