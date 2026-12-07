package com.boxkey.vault.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.R
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.DotMatrixDensity
import com.boxkey.vault.ui.theme.DotMatrixTone
import com.boxkey.vault.ui.theme.DotMatrixVariant
import com.boxkey.vault.ui.theme.MarathonActionSlab
import com.boxkey.vault.ui.theme.MarathonCardStrip
import com.boxkey.vault.ui.theme.MarathonCrtViewport
import com.boxkey.vault.ui.theme.MarathonDotMatrix
import com.boxkey.vault.ui.theme.MarathonHatchBar
import com.boxkey.vault.ui.theme.MarathonMicroMatrix
import com.boxkey.vault.ui.theme.MarathonScanSweepBox
import com.boxkey.vault.ui.theme.MarathonSnapEasing
import com.boxkey.vault.ui.theme.MarathonSplitBadge
import com.boxkey.vault.ui.theme.MarathonSwitch
import com.boxkey.vault.ui.theme.MarathonVaultCard
import com.boxkey.vault.ui.theme.MicroMatrixShape
import com.boxkey.vault.ui.theme.MicroMatrixVariant
import com.boxkey.vault.ui.theme.ScanDirection
import com.boxkey.vault.ui.theme.marathonClickBurst
import com.boxkey.vault.ui.theme.rememberMarathonBurstState
import com.boxkey.vault.ui.theme.tactileClickable
import kotlinx.coroutines.delay

/* ============ 0. 双风格自适应开关 ============ */

@Composable
fun BkSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (BkTheme.isMarathon) {
        MarathonSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled
        )
    } else {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled
        )
    }
}

/* ============ 1. 克制莫兰迪徽章头像 / Marathon 0dp 工业铭牌 ============ */

private val AVATAR_LIGHT = listOf(
    Color(0xFFEAF0FF) to Color(0xFF2855C8),
    Color(0xFFE7F6EE) to Color(0xFF177245),
    Color(0xFFFEF2E4) to Color(0xFFB45309),
    Color(0xFFF3ECFF) to Color(0xFF6B3FD1),
    Color(0xFFE6F5F8) to Color(0xFF0E7490),
    Color(0xFFFCEBF0) to Color(0xFFBE185D),
)

private val AVATAR_DARK = listOf(
    Color(0xFF1C2847) to Color(0xFF8AB4FF),
    Color(0xFF132E22) to Color(0xFF6EE7B7),
    Color(0xFF312211) to Color(0xFFFCD34D),
    Color(0xFF271E3E) to Color(0xFFC4B5FD),
    Color(0xFF122B33) to Color(0xFF67E8F9),
    Color(0xFF351925) to Color(0xFFF9A8D4),
)

private fun nameHash(name: String): Int {
    var h = 0
    for (c in name) h = h * 31 + c.code
    return h and 0x7FFFFFFF
}

@Composable
fun BkAvatar(
    name: String,
    size: Dp = 42.dp,
    pinned: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c = BkTheme.colors
    val clean = name.trim().ifEmpty { "新" }
    val letter = clean.first().uppercase()

    if (BkTheme.isMarathon) {
        val accentPool = listOf(c.accent, c.accentSecondary, c.ok, c.gold)
        val chipAccent = if (pinned) c.accent else accentPool[nameHash(clean) % accentPool.size]
        Box(modifier.size(size)) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(c.background)
                    .border(1.dp, if (pinned) c.accent else c.borderStrong),
                contentAlignment = Alignment.Center
            ) {
                // 顶部 2dp 工业标色条
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(chipAccent)
                )
                Text(
                    text = letter,
                    color = if (pinned) c.accent else c.textPrimary,
                    fontSize = (size.value * 0.4f).sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = c.monoFamily
                )
            }
            if (pinned) {
                // 锐利 0dp 置顶锚块
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp)
                        .size(8.dp)
                        .background(c.accent)
                        .border(1.dp, c.background)
                )
            }
        }
        return
    }

    val palette = if (c.isDark) AVATAR_DARK else AVATAR_LIGHT
    val (bg, fg) = palette[nameHash(clean) % palette.size]
    val radius = (size * 0.28f).coerceIn(10.dp, 18.dp)

    Box(modifier.size(size)) {
        Box(
            Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(radius))
                .background(bg)
                .border(0.5.dp, fg.copy(alpha = if (c.isDark) 0.22f else 0.14f), RoundedCornerShape(radius)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = letter,
                color = fg,
                fontSize = (size.value * 0.4f).sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (pinned) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(c.surface)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(c.gold)
            )
        }
    }
}

/* ============ 2. 底部四栏导航栏（经典弹簧胶囊 / Marathon 1:1 顶轨工业底栏） ============ */

data class BkNavTab(
    val label: String,
    val count: Int,
    /** 跨 Tab 搜索命中数；null = 未处于搜索态，底栏保持零额外元素。 */
    val matchBadge: Int? = null,
    val icon: @Composable (tint: Color) -> Unit
)

@Composable
fun BkBottomNavBar(
    tabs: List<BkNavTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val count = tabs.size.coerceAtLeast(1)

    if (BkTheme.isMarathon) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            color = c.surface,
            shadowElevation = 0.dp
        ) {
            Column(Modifier.navigationBarsPadding()) {
                HorizontalDivider(thickness = 1.dp, color = c.border)
                BoxWithConstraints(
                    Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                ) {
                    val tabWidth = maxWidth / count
                    val indicatorOffset by animateDpAsState(
                        targetValue = tabWidth * selected.coerceIn(0, count - 1),
                        animationSpec = tween(200, easing = MarathonSnapEasing),
                        label = "mNavOffset"
                    )

                    // 1:1 `.mui-phone-tab--active`：整格主色半透填充 + 顶部 2dp 实心主色滑轨
                    Box(
                        Modifier
                            .offset(x = indicatorOffset)
                            .width(tabWidth)
                            .fillMaxHeight()
                            .background(c.accentSoft)
                    ) {
                        Box(
                            Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(c.accent)
                        )
                    }

                    Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
                        tabs.forEachIndexed { i, item ->
                            val isSel = i == selected
                            val tint by animateColorAsState(
                                targetValue = if (isSel) c.accent else c.textTertiary,
                                animationSpec = tween(140),
                                label = "mNavTint"
                            )
                            val burstState = rememberMarathonBurstState()
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .marathonClickBurst(burstState, BurstVariant.RETICLE, c.accent)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (!isSel) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            burstState.fire()
                                            onSelect(i)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        item.icon(tint)
                                        val badge = item.matchBadge ?: 0
                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = badge > 0,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 13.dp, y = (-5).dp),
                                            enter = scaleIn(tween(150, easing = MarathonSnapEasing)) + fadeIn(tween(120)),
                                            exit = scaleOut(tween(100)) + fadeOut(tween(100))
                                        ) {
                                            Box(
                                                Modifier
                                                    .height(15.dp)
                                                    .widthIn(min = 16.dp)
                                                    .background(c.accent)
                                                    .border(1.dp, c.background)
                                                    .padding(horizontal = 3.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = if (badge > 99) "99+" else "$badge",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontFamily = c.monoFamily,
                                                    color = c.onAccent,
                                                    lineHeight = 11.sp,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = item.label,
                                        fontSize = 10.5.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.SemiBold,
                                        letterSpacing = 0.4.sp,
                                        color = tint,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = c.surface,
        shadowElevation = if (c.isDark) 0.dp else 6.dp
    ) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 0.5.dp, color = c.border)
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                val tabWidth = maxWidth / count
                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * selected.coerceIn(0, count - 1),
                    animationSpec = BkMotion.smooth(),
                    label = "navPillOffset"
                )

                // 弹性滑动高亮胶囊背景
                Box(
                    Modifier
                        .offset(x = indicatorOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.accentSoft)
                )

                Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
                    tabs.forEachIndexed { i, item ->
                        val isSel = i == selected
                        val tint by animateColorAsState(
                            targetValue = if (isSel) c.accent else c.textTertiary,
                            animationSpec = tween(180),
                            label = "navTint"
                        )
                        val labelColor by animateColorAsState(
                            targetValue = if (isSel) c.accent else c.textSecondary,
                            animationSpec = tween(180),
                            label = "navLabel"
                        )
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (!isSel) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelect(i)
                                    }
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                item.icon(tint)
                                val badge = item.matchBadge ?: 0
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = badge > 0,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 12.dp, y = (-5).dp),
                                    enter = scaleIn(BkMotion.snappy()) + fadeIn(tween(140)),
                                    exit = scaleOut(tween(100)) + fadeOut(tween(100))
                                ) {
                                    Box(
                                        Modifier
                                            .height(15.dp)
                                            .widthIn(min = 16.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(c.accent)
                                            .then(
                                                if (!isSel) {
                                                    Modifier.border(1.dp, c.surface, RoundedCornerShape(999.dp))
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (badge > 99) "99+" else "$badge",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = c.monoFamily,
                                            color = c.onAccent,
                                            lineHeight = 11.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = item.label,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                                color = labelColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ============ 3. 滑动弹簧分段控制器 / Marathon 1:1 `.mui-segmented` ============ */

@Composable
fun BkSegmented(
    tabs: List<Pair<String, Int>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val count = tabs.size.coerceAtLeast(1)
    val isMarathon = BkTheme.isMarathon

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(if (isMarathon) 40.dp else 44.dp)
            .then(
                if (isMarathon) {
                    Modifier
                        .background(c.background)
                        .border(1.dp, c.border)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(13.dp))
                        .background(c.surfaceMuted)
                }
            )
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / count
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selected.coerceIn(0, count - 1),
            animationSpec = if (isMarathon) tween(200, easing = MarathonSnapEasing) else BkMotion.smooth(),
            label = "segmentIndicator"
        )

        Box(
            Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .then(
                    if (isMarathon) {
                        Modifier.background(c.accent)
                    } else {
                        Modifier
                            .then(
                                if (!c.isDark) Modifier.shadow(
                                    2.dp,
                                    RoundedCornerShape(10.dp),
                                    ambientColor = Color(0x14000000),
                                    spotColor = Color(0x18000000)
                                ) else Modifier
                            )
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (c.isDark) c.surfaceElevated else c.surface)
                            .border(
                                width = 0.5.dp,
                                color = if (c.isDark) c.borderStrong else Color(0x0D000000),
                                shape = RoundedCornerShape(10.dp)
                            )
                    }
                )
        )

        Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, (label, badge) ->
                val isSelected = i == selected
                val textColor by animateColorAsState(
                    targetValue = when {
                        isMarathon && isSelected -> c.onAccent
                        isSelected -> c.textPrimary
                        else -> c.textSecondary
                    },
                    animationSpec = tween(150),
                    label = "segText"
                )
                val badgeColor by animateColorAsState(
                    targetValue = when {
                        isMarathon && isSelected -> c.onAccent
                        isSelected -> c.accent
                        else -> c.textTertiary
                    },
                    animationSpec = tween(150),
                    label = "segBadge"
                )
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!isSelected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(i)
                            }
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        fontSize = if (isMarathon) 12.5.sp else 13.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = if (isMarathon) 0.4.sp else 0.sp,
                        color = textColor,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(5.dp))
                    AnimatedContent(
                        targetState = badge,
                        transitionSpec = {
                            (slideInVertically { -it / 2 } + fadeIn(tween(160)))
                                .togetherWith(slideOutVertically { it / 2 } + fadeOut(tween(120)))
                        },
                        label = "segCount"
                    ) { num ->
                        Text(
                            text = "$num",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = c.monoFamily,
                            color = badgeColor
                        )
                    }
                }
            }
        }
    }
}

/* ============ 4. 聚焦高亮搜索栏 / Marathon 1:1 `.mui-input-wrap` + 底部 2dp 激光展开轨 + 微点阵 ============ */

@Composable
fun BkSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    var focused by remember { mutableStateOf(false) }

    if (isMarathon) {
        val borderColor by animateColorAsState(
            targetValue = if (focused) c.textPrimary else c.border,
            animationSpec = tween(120),
            label = "mSearchBorder"
        )
        val bgColor by animateColorAsState(
            targetValue = if (focused) c.surface else c.background,
            animationSpec = tween(120),
            label = "mSearchBg"
        )
        val railScale by animateFloatAsState(
            targetValue = if (focused || value.isNotEmpty()) 1f else 0f,
            animationSpec = tween(200, easing = MarathonSnapEasing),
            label = "mSearchRail"
        )
        Box(
            modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(bgColor)
                .border(1.dp, borderColor)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(start = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = if (focused || value.isNotEmpty()) c.accent else c.textTertiary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(9.dp))
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = c.textPrimary,
                        fontSize = 14.sp,
                        fontFamily = c.monoFamily
                    ),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { focused = it.isFocused }
                ) { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                fontSize = 13.sp,
                                fontFamily = c.monoFamily,
                                color = c.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        inner()
                    }
                }
                if (value.isNotEmpty()) {
                    // 活跃检索态嵌入 1:1 `orbit-4` 四象限跃迁核微点阵（与 marathon-ui.html 手机检索框一致）
                    MarathonMicroMatrix(
                        variant = MicroMatrixVariant.ORBIT_4,
                        size = 13.dp,
                        color = c.accent,
                        shape = MicroMatrixShape.TRIANGLE,
                        speed = 1.15f
                    )
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .size(28.dp)
                            .tactileClickable(pressedScale = 0.88f) { onValueChange("") },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "清空",
                            tint = c.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                trailing?.invoke()
            }
            // 底部 2dp 左→右激光聚焦展开条（1:1 `.mui-input-wrap::after`）
            if (railScale > 0.01f) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(railScale)
                        .height(2.dp)
                        .background(c.accent)
                )
            }
        }
        return
    }

    val borderColor by animateColorAsState(
        targetValue = if (focused) c.accent else c.border,
        animationSpec = tween(160),
        label = "searchBorder"
    )
    val bgColor by animateColorAsState(
        targetValue = c.surface,
        animationSpec = tween(160),
        label = "searchBg"
    )

    Row(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .then(
                if (!c.isDark) Modifier.shadow(
                    elevation = if (focused) 2.dp else 0.75.dp,
                    shape = RoundedCornerShape(14.dp),
                    ambientColor = Color(0x10000000),
                    spotColor = Color(0x12000000)
                ) else Modifier
            )
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(if (focused) 1.4.dp else 0.75.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = if (focused) c.accent else c.textTertiary,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = c.textPrimary,
                fontSize = 14.5.sp
            ),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
        ) { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 14.sp,
                        color = c.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                inner()
            }
        }
        AnimatedVisibility(
            visible = value.isNotEmpty(),
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.7f, animationSpec = BkMotion.snappy()),
            exit = fadeOut(tween(100)) + scaleOut(targetScale = 0.7f)
        ) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .tactileClickable(pressedScale = 0.88f) { onValueChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "清空",
                    tint = c.textTertiary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        trailing?.invoke()
    }
}

/* ============ 5. 过滤标签芯片 / Marathon 1:1 实心工业选签 ============ */

@Composable
fun BkFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon

    if (isMarathon) {
        val bg by animateColorAsState(
            targetValue = if (selected) c.accent else c.surface,
            animationSpec = tween(120),
            label = "mChipBg"
        )
        val fg by animateColorAsState(
            targetValue = if (selected) c.onAccent else c.textSecondary,
            animationSpec = tween(120),
            label = "mChipFg"
        )
        val stroke by animateColorAsState(
            targetValue = if (selected) c.accent else c.border,
            animationSpec = tween(120),
            label = "mChipStroke"
        )
        val pillHeight = if (compact) 30.dp else 36.dp
        val hPad = if (compact) 11.dp else 14.dp
        MarathonActionSlab(
            onClick = onClick,
            backgroundColor = bg,
            borderColor = stroke,
            burstColor = if (selected) c.onAccent else c.accent,
            burstVariant = BurstVariant.RETICLE,
            modifier = modifier.height(pillHeight)
        ) {
            Text(
                text = label,
                fontSize = if (compact) 11.5.sp else 12.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                letterSpacing = 0.4.sp,
                color = fg,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = hPad)
            )
        }
        return
    }

    val bg by animateColorAsState(
        targetValue = if (selected) c.accent else c.surface,
        animationSpec = tween(160),
        label = "chipBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) c.onAccent else c.textPrimary.copy(alpha = 0.82f),
        animationSpec = tween(160),
        label = "chipFg"
    )
    val stroke by animateColorAsState(
        targetValue = if (selected) c.accent else c.borderStrong.copy(alpha = 0.75f),
        animationSpec = tween(160),
        label = "chipStroke"
    )
    val pillHeight = if (compact) 32.dp else 38.dp
    val hPad = if (compact) 12.dp else 16.dp
    val textSize = if (compact) 12.5.sp else 13.5.sp

    Box(
        modifier
            .height(pillHeight)
            .then(
                if (selected && !c.isDark) {
                    Modifier.shadow(
                        elevation = 2.dp,
                        shape = RoundedCornerShape(999.dp),
                        ambientColor = c.accent.copy(alpha = 0.28f),
                        spotColor = c.accent.copy(alpha = 0.25f)
                    )
                } else Modifier
            )
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(0.75.dp, stroke, RoundedCornerShape(999.dp))
            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
            .padding(horizontal = hPad),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = textSize,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}

/* ============ 6. 分组卡片与极细分割线 / Marathon 1:1 0dp Vault 卡片 ============ */

@Composable
fun BkGroupCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    marathonStripColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(0.dp),
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            shadowElevation = 0.dp
        ) {
            Column {
                // Vault 2.5dp 顶部色条（显式传入用指定语义色，否则用高反差结构顶边）
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(if (marathonStripColor != null) 3.dp else 2.dp)
                        .background(marathonStripColor ?: c.borderStrong)
                )
                Column(Modifier.padding(contentPadding), content = content)
            }
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = c.surface,
        border = BorderStroke(0.5.dp, c.border),
        shadowElevation = if (c.isDark) 0.dp else 1.dp
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun BkGroupDivider(startIndent: Dp = 16.dp) {
    val isMarathon = BkTheme.isMarathon
    HorizontalDivider(
        modifier = Modifier.padding(start = if (isMarathon) 0.dp else startIndent),
        thickness = if (isMarathon) 1.dp else 0.5.dp,
        color = BkTheme.colors.border
    )
}

/* ============ 7. 态变复制按钮 / Marathon ClickBurst 几何反馈 ============ */

@Composable
fun BkCopyButton(
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    contentDescription: String = "复制",
    externalCopied: Boolean? = null
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    var internalCopied by remember { mutableStateOf(false) }

    LaunchedEffect(internalCopied) {
        if (internalCopied) {
            delay(1400)
            internalCopied = false
        }
    }

    val copied = externalCopied ?: internalCopied

    if (BkTheme.isMarathon) {
        val bg by animateColorAsState(
            targetValue = if (copied) c.ok else c.surfaceElevated,
            animationSpec = tween(130),
            label = "mCopyBg"
        )
        val fg by animateColorAsState(
            targetValue = if (copied) Color(0xFF090A0D) else c.textSecondary,
            animationSpec = tween(130),
            label = "mCopyFg"
        )
        val borderCol by animateColorAsState(
            targetValue = if (copied) c.ok else c.border,
            animationSpec = tween(130),
            label = "mCopyBorder"
        )
        val burstState = rememberMarathonBurstState()
        Box(
            modifier
                .height(if (compact) 32.dp else 36.dp)
                .widthIn(min = if (compact) 34.dp else 38.dp)
                .background(bg)
                .border(1.dp, borderCol)
                .marathonClickBurst(burstState, BurstVariant.SHARDS, c.ok)
                .tactileClickable(pressedScale = 0.92f) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    burstState.fire()
                    onCopy()
                    if (externalCopied == null) internalCopied = true
                }
                .padding(horizontal = if (copied && !compact) 10.dp else 9.dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = copied,
                transitionSpec = {
                    (scaleIn(initialScale = 0.72f, animationSpec = tween(140, easing = MarathonSnapEasing)) + fadeIn(tween(120)))
                        .togetherWith(scaleOut(targetScale = 0.75f) + fadeOut(tween(90)))
                },
                label = "mCopyIcon"
            ) { isCopied ->
                if (isCopied) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "已复制",
                            tint = fg,
                            modifier = Modifier.size(15.dp)
                        )
                        if (!compact) {
                            Text(
                                text = "OK",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = c.monoFamily,
                                color = fg
                            )
                        }
                    }
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_copy),
                        contentDescription = contentDescription,
                        tint = fg,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        return
    }

    val bg by animateColorAsState(
        targetValue = if (copied) c.okSoft else Color.Transparent,
        animationSpec = tween(160),
        label = "copyBg"
    )
    val fg by animateColorAsState(
        targetValue = if (copied) c.ok else c.textTertiary,
        animationSpec = tween(160),
        label = "copyFg"
    )

    Box(
        modifier
            .height(if (compact) 34.dp else 38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .tactileClickable(pressedScale = 0.9f) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCopy()
                if (externalCopied == null) internalCopied = true
            }
            .padding(horizontal = if (copied && !compact) 10.dp else 9.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = copied,
            transitionSpec = {
                (scaleIn(initialScale = 0.65f, animationSpec = BkMotion.bouncy()) + fadeIn(tween(140)))
                    .togetherWith(scaleOut(targetScale = 0.7f) + fadeOut(tween(100)))
            },
            label = "copyIcon"
        ) { isCopied ->
            if (isCopied) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "已复制",
                        tint = fg,
                        modifier = Modifier.size(16.dp)
                    )
                    if (!compact) {
                        Text(
                            text = "已复制",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = fg
                        )
                    }
                }
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_copy),
                    contentDescription = contentDescription,
                    tint = fg,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** 极简扫码取景框矢量图标（零扩展图标库依赖，全站复用）。 */
@Composable
fun BkQrGlyph(tint: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier) {
        val stroke = 1.8.dp.toPx()
        val inset = stroke / 2f
        val arm = size.minDimension * 0.3f
        val w = size.width
        val h = size.height
        val cap = StrokeCap.Round
        drawLine(tint, Offset(inset, inset), Offset(inset + arm, inset), stroke, cap)
        drawLine(tint, Offset(inset, inset), Offset(inset, inset + arm), stroke, cap)
        drawLine(tint, Offset(w - inset - arm, inset), Offset(w - inset, inset), stroke, cap)
        drawLine(tint, Offset(w - inset, inset), Offset(w - inset, inset + arm), stroke, cap)
        drawLine(tint, Offset(inset, h - inset - arm), Offset(inset, h - inset), stroke, cap)
        drawLine(tint, Offset(inset, h - inset), Offset(inset + arm, h - inset), stroke, cap)
        drawLine(tint, Offset(w - inset - arm, h - inset), Offset(w - inset, h - inset), stroke, cap)
        drawLine(tint, Offset(w - inset, h - inset - arm), Offset(w - inset, h - inset), stroke, cap)
        drawLine(tint, Offset(w * 0.24f, h * 0.5f), Offset(w * 0.76f, h * 0.5f), stroke * 0.9f, cap)
    }
}

/** 极简外链箭头：缺右上角的圆角方框 + 指向右上的斜箭头（零扩展图标库依赖）。 */
@Composable
fun BkOpenExternalGlyph(tint: Color, modifier: Modifier = Modifier.size(14.dp)) {
    Canvas(modifier) {
        val stroke = 1.6.dp.toPx()
        val cap = StrokeCap.Round
        val join = StrokeJoin.Round
        val style = Stroke(width = stroke, cap = cap, join = join)
        val inset = stroke / 2f
        val s = size.minDimension
        val r = s * 0.16f
        val gap = s * 0.26f
        val left = inset
        val top = s * 0.30f
        val right = s * 0.70f
        val bottom = s - inset

        val frame = Path().apply {
            moveTo(left + r, top)
            lineTo(right - gap, top)

            moveTo(right, top + gap)
            lineTo(right, bottom - r)
            arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
            lineTo(left + r, bottom)
            arcTo(Rect(left, bottom - 2 * r, left + 2 * r, bottom), 90f, 90f, false)
            lineTo(left, top + r)
            arcTo(Rect(left, top, left + 2 * r, top + 2 * r), 180f, 90f, false)
        }
        drawPath(frame, tint, style = style)

        val tipX = size.width - inset
        val tipY = s * 0.14f
        val head = s * 0.30f
        val arrow = Path().apply {
            moveTo(s * 0.36f, s * 0.64f)
            lineTo(tipX, tipY)
            moveTo(tipX - head, tipY)
            lineTo(tipX, tipY)
            lineTo(tipX, tipY + head)
        }
        drawPath(arrow, tint, style = style)
    }
}

/** 极简「局域网工作台」矢量图标（零扩展图标库依赖，全站复用）。 */
@Composable
fun BkLanWorkbenchGlyph(tint: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier) {
        val stroke = 1.6.dp.toPx()
        val inset = stroke / 2f
        val s = size.minDimension
        val w = size.width
        val h = size.height

        val screenBottom = h * 0.70f
        val radius = s * 0.16f
        drawRoundRect(
            color = tint,
            topLeft = Offset(inset, inset),
            size = Size(w - 2 * inset, screenBottom - inset),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        val cx = w * 0.5f
        val footHalf = s * 0.19f
        drawLine(tint, Offset(cx, screenBottom), Offset(cx, h - inset), stroke, StrokeCap.Round)
        drawLine(
            tint,
            Offset(cx - footHalf, h - inset),
            Offset(cx + footHalf, h - inset),
            stroke,
            StrokeCap.Round
        )

        drawCircle(tint, radius = s * 0.072f, center = Offset(cx, (inset + screenBottom) / 2f))
    }
}

/* ============ 8. 详情页字段行 ============ */

@Composable
fun BkFieldRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    revealed: Boolean = true,
    maskedText: String = "••••••••••••",
    onToggleReveal: (() -> Unit)? = null,
    copyable: Boolean = true,
    mono: Boolean = false,
    extraAction: (@Composable () -> Unit)? = null,
    onCopy: (() -> Unit)? = null
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val haptics = LocalHapticFeedback.current
    var scanTrigger by remember { mutableIntStateOf(0) }

    val rowContent: @Composable () -> Unit = {
        Row(
            modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (isMarathon) "// $label" else label,
                    fontSize = if (isMarathon) 11.sp else 12.sp,
                    fontWeight = if (isMarathon) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = if (isMarathon) c.monoFamily else null,
                    letterSpacing = if (isMarathon) 0.5.sp else 0.sp,
                    color = if (isMarathon) c.accent else c.textTertiary
                )
                Spacer(Modifier.height(3.dp))
                AnimatedContent(
                    targetState = if (onToggleReveal == null || revealed) value else maskedText,
                    transitionSpec = {
                        fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                    },
                    label = "fieldReveal"
                ) { displayText ->
                    Text(
                        text = displayText.ifBlank { "—" },
                        fontSize = if (mono) 14.5.sp else 15.5.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = if (mono) c.monoFamily else null,
                        color = if (value.isBlank()) c.textTertiary else c.textPrimary,
                        lineHeight = 22.sp
                    )
                }
            }
            if (onToggleReveal != null) {
                Box(
                    Modifier
                        .size(38.dp)
                        .then(
                            if (isMarathon) Modifier.border(1.dp, if (revealed) c.accent else c.border)
                            else Modifier.clip(RoundedCornerShape(10.dp))
                        )
                        .tactileClickable(pressedScale = 0.9f) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (isMarathon) scanTrigger++
                            onToggleReveal()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(if (revealed) R.drawable.ic_eye_off else R.drawable.ic_eye),
                        contentDescription = if (revealed) "隐藏" else "显示",
                        tint = if (revealed) c.accent else c.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (isMarathon) Spacer(Modifier.width(4.dp))
            }
            if (extraAction != null) {
                extraAction()
            }
            if (copyable && onCopy != null && value.isNotBlank()) {
                BkCopyButton(
                    onCopy = {
                        if (isMarathon) scanTrigger++
                        onCopy()
                    },
                    contentDescription = "复制$label"
                )
            }
        }
    }

    if (isMarathon) {
        MarathonScanSweepBox(
            direction = ScanDirection.HORIZONTAL,
            color = c.accent,
            triggerKey = scanTrigger
        ) {
            rowContent()
        }
    } else {
        rowContent()
    }
}

/* ============ 9. 小节标题 / Marathon 1:1 战术节码标头 ============ */

@Composable
fun BkSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        Row(
            modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 直角三角形工业导航锚标（1:1 `.mui-marquee-glyph`）
            Canvas(Modifier.size(7.dp)) {
                val p = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(p, c.accent)
            }
            Spacer(Modifier.width(7.dp))
            Text(
                text = "// $text",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = c.monoFamily,
                letterSpacing = 0.8.sp,
                color = c.textSecondary,
                modifier = Modifier.weight(1f)
            )
            trailing?.invoke()
        }
        return
    }

    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.1.sp,
            color = c.textSecondary,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/* ============ 10. 状态微标 / Marathon 1:1 锐利矩形战术铭签 ============ */

enum class PillStyle { OK, WARN, ERR, BRAND, MUT }

@Composable
fun BkPill(
    text: String,
    style: PillStyle = PillStyle.MUT,
    withDot: Boolean = true,
    modifier: Modifier = Modifier
) {
    val c = BkTheme.colors
    val (bg, fg) = when (style) {
        PillStyle.OK -> c.okSoft to c.ok
        PillStyle.WARN -> c.warnSoft to c.warn
        PillStyle.ERR -> c.dangerSoft to c.danger
        PillStyle.BRAND -> c.accentSoft to c.accent
        PillStyle.MUT -> c.surfaceMuted to c.textSecondary
    }
    if (BkTheme.isMarathon) {
        Row(
            modifier
                .background(bg)
                .border(1.dp, fg.copy(alpha = 0.45f))
                .padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (withDot) {
                Box(Modifier.size(5.dp).background(fg))
            }
            Text(
                text = text,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = c.monoFamily,
                letterSpacing = 0.3.sp,
                color = fg,
                maxLines = 1
            )
        }
        return
    }

    Row(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (withDot) {
            Box(Modifier.size(5.5.dp).clip(CircleShape).background(fg))
        }
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1
        )
    }
}

/* ============ 11. 弹性置顶星标按钮 ============ */

@Composable
fun BkPinButton(
    pinned: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val haptics = LocalHapticFeedback.current
    val scale = remember { Animatable(1f) }
    val tint by animateColorAsState(
        targetValue = if (pinned) (if (isMarathon) c.accent else c.gold) else c.textTertiary,
        animationSpec = tween(180),
        label = "pinTint"
    )

    LaunchedEffect(pinned) {
        if (pinned) {
            scale.animateTo(1.28f, BkMotion.snappy())
            scale.animateTo(1f, BkMotion.bouncy())
        }
    }

    Box(
        modifier
            .size(40.dp)
            .then(
                if (isMarathon) Modifier.border(1.dp, if (pinned) c.accent else c.border)
                else Modifier.clip(CircleShape)
            )
            .tactileClickable(pressedScale = 0.88f) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Star,
            contentDescription = if (pinned) "取消置顶" else "置顶",
            tint = tint,
            modifier = Modifier
                .size(21.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
        )
    }
}

/* ============ 12. 触感主按钮与次按钮 / Marathon 1:1 实心板 + 微点阵加载态 ============ */

@Composable
fun BkPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    height: Dp = 50.dp
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        val bg by animateColorAsState(
            targetValue = if (enabled) c.accent else c.surfaceMuted,
            animationSpec = tween(140),
            label = "mBtnBg"
        )
        val fg by animateColorAsState(
            targetValue = if (enabled) c.onAccent else c.textTertiary,
            animationSpec = tween(140),
            label = "mBtnFg"
        )
        MarathonActionSlab(
            onClick = onClick,
            enabled = enabled && !busy,
            backgroundColor = bg,
            borderColor = if (enabled) c.accent else c.border,
            burstColor = fg,
            burstVariant = BurstVariant.SHARDS,
            modifier = modifier
                .fillMaxWidth()
                .height(height)
        ) {
            AnimatedContent(
                targetState = busy,
                transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(100)) },
                label = "mBtnBusy"
            ) { loading ->
                if (loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        // 1:1 `.mui-btn--loading` 内嵌 3×3 战术脉冲微点阵
                        MarathonMicroMatrix(
                            variant = MicroMatrixVariant.MICRO_3X3,
                            size = 15.dp,
                            color = fg,
                            shape = MicroMatrixShape.SQUARE,
                            speed = 1.2f
                        )
                        Text(
                            stringResource(R.string.common_loading),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                            color = fg
                        )
                    }
                } else {
                    Text(
                        text = text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        color = fg
                    )
                }
            }
        }
        return
    }

    val bg by animateColorAsState(
        targetValue = if (enabled) c.accent else c.surfaceMuted,
        animationSpec = tween(160),
        label = "btnBg"
    )
    val fg by animateColorAsState(
        targetValue = if (enabled) c.onAccent else c.textTertiary,
        animationSpec = tween(160),
        label = "btnFg"
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .tactileClickable(enabled = enabled && !busy, pressedScale = 0.975f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = busy,
            transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(120)) },
            label = "btnBusy"
        ) { loading ->
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp,
                        color = fg
                    )
                    Text(stringResource(R.string.common_loading), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = fg)
                }
            } else {
                Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = fg)
            }
        }
    }
}

@Composable
fun BkSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    height: Dp = 44.dp
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        MarathonActionSlab(
            onClick = onClick,
            enabled = enabled,
            backgroundColor = c.surfaceElevated,
            borderColor = c.borderStrong,
            burstColor = c.accent,
            burstVariant = BurstVariant.RETICLE,
            modifier = modifier
                .fillMaxWidth()
                .height(height)
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = if (enabled) c.accent else c.textTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                }
                Text(
                    text = text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    color = if (enabled) c.textPrimary else c.textTertiary,
                    maxLines = 1
                )
            }
        }
        return
    }

    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(c.surface)
            .border(0.75.dp, c.borderStrong, RoundedCornerShape(12.dp))
            .tactileClickable(enabled = enabled, pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (enabled) c.accent else c.textTertiary,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.textPrimary else c.textTertiary,
            maxLines = 1
        )
    }
}

/* ============ 13. 空状态 / Marathon 1:1 CRT 轨道雷达点阵空扇区 ============ */

@Composable
fun BkEmpty(
    icon: ImageVector,
    title: String,
    desc: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        Box(
            modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 28.dp, start = 16.dp, end = 16.dp)
        ) {
            MarathonVaultCard(
                strip = MarathonCardStrip.MINT,
                code = "141S // TAU_CETI (4)",
                title = title,
                badge = { MarathonSplitBadge(label = "RADAR", pixelGlyphSeed = 3) },
                footerCaption = "SECTOR // ZERO_RECORDS",
                reticleSymbol = "+"
            ) {
                MarathonCrtViewport(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp),
                    borderColor = c.borderStrong
                ) {
                    MarathonDotMatrix(
                        variant = DotMatrixVariant.COLUMN,
                        width = 164.dp,
                        height = 100.dp,
                        tone = DotMatrixTone.PRIMARY,
                        density = DotMatrixDensity.MEDIUM,
                        speed = 0.72f,
                        crt = true
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = desc,
                    fontSize = 12.5.sp,
                    color = c.textSecondary,
                    lineHeight = 18.sp
                )
                if (action != null) {
                    Spacer(Modifier.height(14.dp))
                    action()
                }
            }
        }
        return
    }

    Column(
        modifier
            .fillMaxWidth()
            .padding(top = 64.dp, bottom = 32.dp, start = 36.dp, end = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(c.surfaceMuted),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = desc,
            fontSize = 13.5.sp,
            color = c.textSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            action()
        }
    }
}

/* ============ 14. 危险操作区 / Marathon 1:1 45° 斜纹告警面板 ============ */

@Composable
fun BkDangerBlock(
    title: String,
    desc: String,
    buttonText: String,
    onButton: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(0.dp),
            color = c.surface,
            border = BorderStroke(1.dp, c.danger.copy(alpha = 0.65f))
        ) {
            Column {
                MarathonHatchBar(color = c.danger, height = 5.dp, animated = false)
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "// $title",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        color = c.danger
                    )
                    Text(
                        text = desc,
                        fontSize = 12.5.sp,
                        color = c.textSecondary,
                        lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    MarathonActionSlab(
                        onClick = onButton,
                        backgroundColor = c.danger,
                        borderColor = c.danger,
                        burstColor = Color.White,
                        burstVariant = BurstVariant.SHARDS,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Text(
                            text = buttonText,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            color = Color.White
                        )
                    }
                }
            }
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = c.surface,
        border = BorderStroke(0.5.dp, c.danger.copy(alpha = 0.3f))
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.danger
            )
            Text(
                text = desc,
                fontSize = 12.5.sp,
                color = c.textSecondary,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.dangerSoft)
                    .tactileClickable(pressedScale = 0.98f, haptic = true, onClick = onButton),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = buttonText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.danger
                )
            }
        }
    }
}
