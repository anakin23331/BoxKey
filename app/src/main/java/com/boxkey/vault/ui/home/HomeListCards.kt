package com.boxkey.vault.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.R
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpCode
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.AccountListRow
import com.boxkey.vault.data.AccountPlatformGrouper
import com.boxkey.vault.data.db.AccountWithTags
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.PromptSummary
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkCopyButton
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.GroupPill
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.DotMatrixDensity
import com.boxkey.vault.ui.theme.DotMatrixTone
import com.boxkey.vault.ui.theme.DotMatrixVariant
import com.boxkey.vault.ui.theme.MarathonCardStrip
import com.boxkey.vault.ui.theme.MarathonDotMatrix
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.MarathonListItemRow
import com.boxkey.vault.ui.theme.MarathonMicroMatrix
import com.boxkey.vault.ui.theme.MarathonReticlePlus
import com.boxkey.vault.ui.theme.MarathonScanSweepBox
import com.boxkey.vault.ui.theme.MarathonScrambleText
import com.boxkey.vault.ui.theme.MarathonSolidBadge
import com.boxkey.vault.ui.theme.MarathonSplitBadge
import com.boxkey.vault.ui.theme.MarathonVaultCard
import com.boxkey.vault.ui.theme.MicroMatrixShape
import com.boxkey.vault.ui.theme.MicroMatrixVariant
import com.boxkey.vault.ui.theme.ScanDirection
import com.boxkey.vault.ui.theme.marathonClickBurst
import com.boxkey.vault.ui.theme.rememberMarathonBurstState
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.ui.theme.tactileCombinedClickable
import kotlinx.coroutines.delay

/* ============ 2FA 卡片（整卡点击即复制 + 联动绿色态变反馈 + 显式菜单入口） ============ */

@Composable
internal fun TotpCard(
    entry: TotpEntry,
    groupName: String?,
    nowMs: Long,
    onCopy: (String) -> Unit,
    onMenu: () -> Unit,
    /** 非空时整卡点按改为进入详情（聚合搜索页用），复制仍由卡内一键复制按钮承担。 */
    onOpen: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val haptics = LocalHapticFeedback.current
    var scanTrigger by remember { mutableIntStateOf(0) }
    val period = entry.period.coerceAtLeast(1)
    val periodMs = period * 1000L
    // 与 TotpGenerator 完全一致的整数窗口计算：floorDiv / floorMod，跨窗口瞬间不抖动
    val window = Math.floorDiv(nowMs / 1000L, period.toLong())
    val elapsedMs = Math.floorMod(nowMs, periodMs)

    val totp: TotpCode? = remember(entry.secret, entry.algorithm, entry.digits, entry.period, window) {
        runCatching {
            TotpGenerator.generateCode(
                secret = entry.secret,
                nowMs = window * periodMs,
                period = period,
                digits = entry.digits,
                algorithm = TotpAlgorithm.from(entry.algorithm)
            )
        }.getOrNull()
    }

    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }

    fun triggerCopy() {
        totp?.let {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCopy(it.code)
            copied = true
            if (isMarathon) scanTrigger++
        }
    }

    val remainingMs = periodMs - elapsedMs
    val remaining = ((remainingMs + 999) / 1000L).toInt().coerceIn(1, period)
    val progress = remainingMs.toFloat() / periodMs.toFloat()
    val urgent = remaining <= 5

    // 只在最后 5 秒预览下一周期码：key 含 window + urgent，每个周期最多算 1 次
    val nextTotp: TotpCode? = remember(
        entry.secret,
        entry.algorithm,
        entry.digits,
        entry.period,
        window,
        urgent
    ) {
        if (!urgent) {
            null
        } else {
            runCatching {
                TotpGenerator.generateCode(
                    secret = entry.secret,
                    nowMs = (window + 1L) * periodMs,
                    period = period,
                    digits = entry.digits,
                    algorithm = TotpAlgorithm.from(entry.algorithm)
                )
            }.getOrNull()
        }
    }

    var nextCopied by remember { mutableStateOf(false) }
    LaunchedEffect(nextCopied) {
        if (nextCopied) {
            delay(1400)
            nextCopied = false
        }
    }
    // 跨周期立刻收掉「已复制下一码」态，避免新码显示成旧的复制反馈
    LaunchedEffect(window) { nextCopied = false }

    // 退场动画期间 nextTotp 已为 null，用最后一次有效值撑住收起过程，内容不瞬间消失
    var lastNextTotp by remember { mutableStateOf<TotpCode?>(null) }
    LaunchedEffect(nextTotp) {
        if (nextTotp != null) lastNextTotp = nextTotp
    }

    val codeColor by animateColorAsState(
        targetValue = when {
            copied -> c.ok
            urgent -> c.danger
            else -> c.textPrimary
        },
        animationSpec = tween(260),
        label = "totpCodeColor"
    )

    val untitledTotp = stringResource(R.string.home_totp_untitled)
    val subtitle = entry.account.takeIf { it.isNotBlank() }
        ?: entry.notes?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.home_totp_tap_to_copy)

    val marked = selectionMode && selected
    val cardBg by animateColorAsState(
        targetValue = when {
            marked -> c.accentSoft.copy(alpha = 0.25f)
            copied -> c.okSoft.copy(alpha = if (c.isDark) 0.22f else 0.45f)
            else -> c.surface
        },
        animationSpec = tween(200),
        label = "totpCardBg"
    )
    val cardBorder by animateColorAsState(
        targetValue = when {
            marked -> c.accent
            copied -> c.ok.copy(alpha = 0.55f)
            else -> c.border
        },
        animationSpec = tween(200),
        label = "totpCardBorder"
    )
    val cardBorderWidth by animateDpAsState(
        targetValue = when {
            isMarathon -> 1.dp
            marked || copied -> 1.2.dp
            else -> 0.5.dp
        },
        animationSpec = tween(180),
        label = "totpCardBorderWidth"
    )
    val totpStripColor = when {
        copied -> c.ok
        urgent -> c.danger
        else -> c.accent
    }

    if (isMarathon) {
        MarathonVaultCard(
            stripColorOverride = totpStripColor,
            active = marked || copied,
            burstVariant = BurstVariant.CROSSHAIR,
            scanTrigger = scanTrigger,
            bodyPadding = 12.dp,
            onClick = {
                if (selectionMode) {
                    onToggleSelect()
                } else {
                    val open = onOpen
                    if (open != null) open() else triggerCopy()
                }
            },
            onLongClick = if (selectionMode) null else onMenu
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(
                    visible = selectionMode,
                    enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                    exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SelectionIndicator(selected = selected)
                        Spacer(Modifier.width(10.dp))
                    }
                }
                BkAvatar(name = entry.issuer.ifBlank { "2FA" }, size = 42.dp, pinned = entry.pinned)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (copied) "OK // COPIED" else if (urgent) "WARN // ${remaining}S" else "TOTP // ${period}S",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = c.monoFamily,
                            letterSpacing = 1.sp,
                            color = totpStripColor,
                            maxLines = 1
                        )
                        if (groupName != null) {
                            GroupPill(name = groupName, compact = true)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = entry.issuer.ifBlank { untitledTotp },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        fontSize = 11.5.sp,
                        fontFamily = c.monoFamily,
                        color = c.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(5.dp))
                    MarathonScrambleText(
                        text = totp?.formatted ?: "— — —",
                        replayKey = window,
                        stepMs = 20L,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        letterSpacing = 1.6.sp,
                        color = codeColor,
                        activeColor = c.accent
                    )
                    Spacer(Modifier.height(4.dp))
                    MarathonMicroMatrix(
                        variant = MicroMatrixVariant.SIGNAL_BAR,
                        width = 88.dp,
                        height = 7.dp,
                        color = totpStripColor,
                        shape = MicroMatrixShape.TRIANGLE,
                        progress = (progress * 100f).coerceIn(0f, 100f)
                    )
                    AnimatedVisibility(
                        visible = urgent && nextTotp != null,
                        enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                        exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(130))
                    ) {
                        val next = nextTotp ?: lastNextTotp
                        if (next != null) {
                            Spacer(Modifier.height(5.dp))
                            MarathonKeycap(
                                label = "${if (nextCopied) "OK" else "NEXT"} ${next.formatted}",
                                highlighted = nextCopied,
                                accentColor = c.ok,
                                onClick = if (selectionMode) null else {
                                    {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onCopy(next.code)
                                        nextCopied = true
                                        scanTrigger++
                                    }
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                CountdownRing(
                    progress = progress,
                    seconds = remaining,
                    danger = urgent,
                    diameter = 34.dp
                )
                AnimatedVisibility(
                    visible = !selectionMode,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(120))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(start = 4.dp)
                    ) {
                        BkCopyButton(
                            onCopy = { triggerCopy() },
                            compact = true,
                            externalCopied = copied,
                            contentDescription = stringResource(R.string.home_cd_copy_code)
                        )
                        Box(
                            Modifier
                                .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onMenu)
                                .padding(2.dp)
                        ) {
                            MarathonReticlePlus(
                                symbol = "+",
                                active = copied || urgent,
                                size = 28.dp,
                                accentColor = totpStripColor
                            )
                        }
                    }
                }
            }
        }
        return
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        border = BorderStroke(cardBorderWidth, cardBorder),
        shadowElevation = if (c.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileCombinedClickable(
                onClick = {
                    if (selectionMode) {
                        onToggleSelect()
                    } else {
                        val open = onOpen
                        if (open != null) open() else triggerCopy()
                    }
                },
                onLongClick = if (selectionMode) null else onMenu
            )
    ) {
        Box {
            Column {
                Row(
                    Modifier.padding(
                        start = if (selectionMode) 11.dp else 14.dp,
                        end = 8.dp,
                        top = 13.dp,
                        bottom = 13.dp
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
            AnimatedVisibility(
                visible = selectionMode,
                enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SelectionIndicator(selected = selected)
                    Spacer(Modifier.width(10.dp))
                }
            }
            BkAvatar(name = entry.issuer.ifBlank { "2FA" }, size = 44.dp, pinned = entry.pinned)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = entry.issuer.ifBlank { untitledTotp },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (groupName != null) {
                        GroupPill(name = groupName, compact = true)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                AnimatedContent(
                    targetState = totp?.formatted ?: "— — —",
                    transitionSpec = {
                        (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(180)))
                            .togetherWith(slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "totpCode"
                ) { formatted ->
                    Text(
                        text = formatted,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        letterSpacing = 1.5.sp,
                        color = codeColor
                    )
                }
                AnimatedVisibility(
                    visible = urgent && nextTotp != null,
                    enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                    exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(130))
                ) {
                    val next = nextTotp ?: lastNextTotp
                    if (next != null) {
                        Row(
                            Modifier
                                .padding(top = 5.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (nextCopied) c.okSoft else c.surfaceMuted)
                                .then(
                                    if (selectionMode) {
                                        Modifier
                                    } else {
                                        Modifier.tactileClickable(pressedScale = 0.94f) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onCopy(next.code)
                                            nextCopied = true
                                        }
                                    }
                                )
                                .padding(horizontal = 7.dp, vertical = 2.5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (nextCopied) {
                                    stringResource(R.string.home_totp_next_copied)
                                } else {
                                    stringResource(R.string.home_totp_next_code)
                                },
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (nextCopied) c.ok else c.textTertiary
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = next.formatted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = c.monoFamily,
                                letterSpacing = 0.6.sp,
                                color = if (nextCopied) c.ok else c.textSecondary
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            CountdownRing(
                progress = progress,
                seconds = remaining,
                danger = urgent,
                diameter = 34.dp
            )
            AnimatedVisibility(
                visible = !selectionMode,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(120))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BkCopyButton(
                        onCopy = { triggerCopy() },
                        compact = true,
                        externalCopied = copied,
                        contentDescription = stringResource(R.string.home_cd_copy_code),
                        modifier = Modifier.padding(start = 2.dp)
                    )
                    Box(
                        Modifier
                            .padding(start = 2.dp)
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surfaceMuted.copy(alpha = 0.65f))
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onMenu),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.home_cd_more_actions),
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
                }
            }
        }
    }
}

@Composable
internal fun CountdownRing(
    progress: Float,
    seconds: Int,
    danger: Boolean,
    diameter: Dp = 36.dp
) {
    val c = BkTheme.colors
    val arcColor by animateColorAsState(
        targetValue = if (danger) c.danger else c.accent,
        animationSpec = tween(420),
        label = "totpRingColor"
    )
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(220, easing = LinearEasing),
        label = "totpRingProgress"
    )
    val secondsColor by animateColorAsState(
        targetValue = if (danger) c.danger else c.textSecondary,
        animationSpec = tween(420),
        label = "totpRingSeconds"
    )

    if (BkTheme.isMarathon) {
        Box(
            modifier = Modifier
                .size(diameter + 8.dp)
                .background(Color.Black)
                .border(1.dp, if (danger) c.danger else c.borderStrong),
            contentAlignment = Alignment.Center
        ) {
            // 有机融入 1-Bit 磷光抖动环：实时耦合当前 2FA 令牌剩余 30s 周期，零额外占位
            MarathonDotMatrix(
                variant = DotMatrixVariant.DITHER_RING,
                size = diameter + 4.dp,
                tone = if (danger) DotMatrixTone.DANGER else DotMatrixTone.PRIMARY,
                density = DotMatrixDensity.LOW,
                progress = (animated * 100f).coerceIn(0f, 100f),
                crt = false,
                onDarkViewport = true
            )
            Text(
                text = "$seconds",
                fontSize = (diameter.value * 0.28f).sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = c.monoFamily,
                color = if (danger) c.danger else Color.White
            )
        }
        return
    }

    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = 2.8.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            drawArc(
                color = c.surfaceMuted,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            if (animated > 0.002f) {
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animated,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
        }
        Text(
            text = "$seconds",
            fontSize = (diameter.value * 0.31f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = c.monoFamily,
            color = secondsColor
        )
    }
}

/* ============ 通用条目卡片（账号 / AI / 提示词） ============ */

@Composable
internal fun VaultEntryCard(
    avatarName: String,
    title: String,
    pinned: Boolean,
    subtitle: String,
    groupName: String? = null,
    monoSubtitle: Boolean = false,
    badge: (@Composable () -> Unit)? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    marathonCode: String? = null,
    marathonStrip: MarathonCardStrip? = null,
    marathonScanTrigger: Int = 0
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val marked = selectionMode && selected

    if (isMarathon) {
        val resolvedStrip = marathonStrip ?: if (pinned || marked) MarathonCardStrip.VOLT else MarathonCardStrip.WHITE
        val codeText = marathonCode ?: if (pinned) "VAULT // PINNED" else "VAULT // NODE"
        MarathonVaultCard(
            strip = resolvedStrip,
            active = marked,
            burstVariant = BurstVariant.SHARDS,
            scanTrigger = marathonScanTrigger,
            bodyPadding = 12.dp,
            onClick = { if (selectionMode) onToggleSelect() else onClick() },
            onLongClick = if (selectionMode) null else onLongClick
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(
                    visible = selectionMode,
                    enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                    exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SelectionIndicator(selected = selected)
                        Spacer(Modifier.width(10.dp))
                    }
                }
                BkAvatar(name = avatarName, size = 42.dp, pinned = pinned)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = codeText.uppercase(),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = c.monoFamily,
                            letterSpacing = 1.sp,
                            color = if (pinned || marked) c.accent else c.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (badge != null) {
                            badge()
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = title,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (groupName != null) {
                            GroupPill(name = groupName, compact = true)
                        }
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            fontFamily = c.monoFamily,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                if (trailingAction != null && !selectionMode) {
                    trailingAction()
                    Spacer(Modifier.width(4.dp))
                }
                if (!selectionMode) {
                    MarathonReticlePlus(
                        symbol = ">",
                        active = pinned,
                        size = 24.dp
                    )
                }
            }
        }
        return
    }

    val cardBg by animateColorAsState(
        targetValue = if (marked) c.accentSoft.copy(alpha = 0.25f) else c.surface,
        animationSpec = tween(180),
        label = "entryCardBg"
    )
    val cardBorder by animateColorAsState(
        targetValue = if (marked) c.accent else c.border,
        animationSpec = tween(180),
        label = "entryCardBorder"
    )
    val cardBorderWidth by animateDpAsState(
        targetValue = if (marked) 1.2.dp else 0.5.dp,
        animationSpec = tween(180),
        label = "entryCardBorderWidth"
    )
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        border = BorderStroke(cardBorderWidth, cardBorder),
        shadowElevation = if (c.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileCombinedClickable(
                onClick = { if (selectionMode) onToggleSelect() else onClick() },
                onLongClick = if (selectionMode) null else onLongClick
            )
    ) {
        Column {
            Row(
                Modifier.padding(
                    start = if (selectionMode) 11.dp else 14.dp,
                    end = 10.dp,
                    top = 13.dp,
                    bottom = 13.dp
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
            AnimatedVisibility(
                visible = selectionMode,
                enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SelectionIndicator(selected = selected)
                    Spacer(Modifier.width(10.dp))
                }
            }
            BkAvatar(name = avatarName, size = 44.dp, pinned = pinned)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (badge != null) {
                        Spacer(Modifier.width(7.dp))
                        badge()
                    }
                }
                Spacer(Modifier.height(3.5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (groupName != null) {
                        GroupPill(name = groupName, compact = true)
                    }
                    Text(
                        text = subtitle,
                        fontSize = 13.sp,
                        fontFamily = if (monoSubtitle) c.monoFamily else null,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            if (trailingAction != null) {
                AnimatedVisibility(
                    visible = !selectionMode,
                    enter = fadeIn(tween(160)) + expandHorizontally(BkMotion.smooth()),
                    exit = fadeOut(tween(120)) + shrinkHorizontally(BkMotion.smooth())
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(4.dp))
                        trailingAction()
                    }
                }
            }
            if (trailingAction == null || selectionMode) {
                Spacer(Modifier.width(6.dp))
            }
        }
        }
    }
}

@Composable
internal fun AccountCard(
    w: AccountWithTags,
    groupName: String?,
    onOpen: () -> Unit,
    onCopyPassword: () -> Unit,
    onLongClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val noUsername = stringResource(R.string.home_account_no_username)
    val sub = listOfNotNull(
        w.entry.username.takeIf { it.isNotBlank() },
        w.entry.email?.takeIf { it.isNotBlank() && it != w.entry.username }
    ).joinToString(" · ").ifBlank { noUsername }
    val copyPasswordDescription = stringResource(R.string.home_cd_copy_password)
    var scanTrigger by remember { mutableIntStateOf(0) }

    VaultEntryCard(
        avatarName = w.entry.title,
        title = w.entry.title,
        pinned = w.entry.pinned,
        subtitle = sub,
        groupName = groupName,
        trailingAction = if (w.entry.password.isNotBlank()) {
            {
                BkCopyButton(
                    onCopy = {
                        scanTrigger++
                        onCopyPassword()
                    },
                    compact = true,
                    contentDescription = copyPasswordDescription
                )
            }
        } else null,
        onClick = onOpen,
        onLongClick = onLongClick,
        selectionMode = selectionMode,
        selected = selected,
        onToggleSelect = onToggleSelect,
        marathonCode = if (w.entry.pinned) "ACC // PINNED" else "ACC // VAULT",
        marathonStrip = if (w.entry.pinned) MarathonCardStrip.VOLT else MarathonCardStrip.WHITE,
        marathonScanTrigger = scanTrigger
    )
}

/**
 * 同平台多账号折叠卡片（方案 A）：
 * - 收起态：视觉几何与 [VaultEntryCard] 完全统一，展示平台标题 +「N 个账号」徽标 + 前两条账号预览；
 * - 展开态：原地弹簧展开紧凑子账号列表，每行支持一键复制「账号」、一键复制「密码」、点整行进详情、长按呼出操作菜单。
 */
@Composable
internal fun AccountPlatformGroupCard(
    group: AccountListRow.PlatformGroup,
    expanded: Boolean,
    showGroupBadgeOnCard: Boolean,
    groupMap: Map<Long, String>,
    onToggleExpand: () -> Unit,
    onOpenAccount: (Long) -> Unit,
    onCopyUsername: (AccountWithTags, String) -> Unit,
    onCopyPassword: (AccountWithTags) -> Unit,
    onLongClickAccount: (AccountWithTags) -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val cardBorder by animateColorAsState(
        targetValue = if (expanded) c.accent.copy(alpha = if (isMarathon) 0.85f else 0.35f) else c.border,
        animationSpec = tween(180),
        label = "platformGroupBorder"
    )
    val cardBorderWidth by animateDpAsState(
        targetValue = if (isMarathon) 1.dp else if (expanded) 0.85.dp else 0.5.dp,
        animationSpec = tween(180),
        label = "platformGroupBorderWidth"
    )
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = BkMotion.smooth(),
        label = "platformGroupArrow"
    )
    val noUsername = stringResource(R.string.home_account_no_username)
    val countLabel = stringResource(R.string.home_platform_group_count, group.items.size)
    val toggleDesc = stringResource(
        if (expanded) R.string.home_platform_group_collapse else R.string.home_platform_group_expand
    )

    if (isMarathon) {
        val headerBurst = rememberMarathonBurstState()
        Surface(
            shape = RoundedCornerShape(0.dp),
            color = c.surface,
            border = BorderStroke(1.dp, if (expanded) c.accent else c.border),
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                // 3dp Vault 顶色条（展开/置顶为酸性伏特，常态为紫罗兰簇）
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(if (expanded || group.anyPinned) c.accent else c.accentSecondary)
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .marathonClickBurst(headerBurst, BurstVariant.RETICLE, if (expanded) c.accent else c.accentSecondary)
                        .tactileClickable(pressedScale = 0.99f, haptic = true) {
                            headerBurst.fire()
                            onToggleExpand()
                        }
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BkAvatar(name = group.displayTitle, size = 42.dp, pinned = group.anyPinned)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "CLUSTER // %02d".format(group.items.size),
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = c.monoFamily,
                                    letterSpacing = 1.sp,
                                    color = if (expanded || group.anyPinned) c.accent else c.accentSecondary
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = group.displayTitle,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = group.subtitlePreview.ifBlank { noUsername },
                                fontSize = 11.5.sp,
                                fontFamily = c.monoFamily,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        MarathonSplitBadge(
                            label = "${group.items.size}X",
                            pixelGlyphSeed = 1
                        )
                        Spacer(Modifier.width(8.dp))
                        MarathonReticlePlus(
                            symbol = if (expanded) "−" else "+",
                            active = expanded,
                            size = 26.dp
                        )
                    }
                }

                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(170)),
                    exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
                ) {
                    Column(Modifier.background(c.surfaceElevated)) {
                        BkGroupDivider(startIndent = 0.dp)
                        group.items.forEachIndexed { idx, item ->
                            key(item.entry.id) {
                                if (idx > 0) BkGroupDivider(startIndent = 0.dp)
                                PlatformSubAccountRow(
                                    w = item,
                                    parentTitle = group.displayTitle,
                                    groupName = if (showGroupBadgeOnCard) {
                                        item.entry.groupId?.let { groupMap[it] }
                                    } else null,
                                    onOpen = { onOpenAccount(item.entry.id) },
                                    onCopyUsername = { value -> onCopyUsername(item, value) },
                                    onCopyPassword = { onCopyPassword(item) },
                                    onLongClick = { onLongClickAccount(item) }
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surface,
        border = BorderStroke(cardBorderWidth, cardBorder),
        shadowElevation = if (c.isDark) 0.dp else 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            // 折叠组头部：点整行即原地展开 / 收起
            Row(
                Modifier
                    .fillMaxWidth()
                    .tactileClickable(pressedScale = 0.99f, haptic = true, onClick = onToggleExpand)
                    .padding(start = 14.dp, end = 12.dp, top = 13.dp, bottom = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BkAvatar(name = group.displayTitle, size = 44.dp, pinned = group.anyPinned)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = group.displayTitle,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(7.dp))
                        BkPill(text = countLabel, style = PillStyle.BRAND, withDot = false)
                    }
                    Spacer(Modifier.height(3.5.dp))
                    Text(
                        text = group.subtitlePreview.ifBlank { noUsername },
                        fontSize = 12.5.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (expanded) c.accentSoft else c.surfaceMuted),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = toggleDesc,
                        tint = if (expanded) c.accent else c.textSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = arrowRotation }
                    )
                }
            }

            // 展开区：原地列出同平台全部子账号
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(170)),
                exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
            ) {
                Column {
                    BkGroupDivider(startIndent = 0.dp)
                    group.items.forEachIndexed { idx, item ->
                        // 按账号主键绑定子树组合状态：即便顺序变动，「✓ 已复制」态变也严守对应账号，绝不留在原下标。
                        key(item.entry.id) {
                            if (idx > 0) BkGroupDivider(startIndent = 14.dp)
                            PlatformSubAccountRow(
                                w = item,
                                parentTitle = group.displayTitle,
                                groupName = if (showGroupBadgeOnCard) {
                                    item.entry.groupId?.let { groupMap[it] }
                                } else null,
                                onOpen = { onOpenAccount(item.entry.id) },
                                onCopyUsername = { value -> onCopyUsername(item, value) },
                                onCopyPassword = { onCopyPassword(item) },
                                onLongClick = { onLongClickAccount(item) }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 折叠卡展开后的单条子账号行：主标识 + 可选副说明 + 「账号 / 密码」双快抄胶囊。 */
@Composable
private fun PlatformSubAccountRow(
    w: AccountWithTags,
    parentTitle: String,
    groupName: String?,
    onOpen: () -> Unit,
    onCopyUsername: (String) -> Unit,
    onCopyPassword: () -> Unit,
    onLongClick: () -> Unit
) {
    val c = BkTheme.colors
    val noUsername = stringResource(R.string.home_account_no_username)
    val userLabel = stringResource(R.string.home_account_copy_user_pill)
    val passLabel = stringResource(R.string.home_account_copy_pass_pill)
    val copiedLabel = stringResource(R.string.home_account_copied_pill)

    val primary = AccountPlatformGrouper.accountIdentifier(w.entry).ifBlank { noUsername }
    val copyableUser = w.entry.username.trim().ifEmpty { w.entry.email?.trim().orEmpty() }
    val secondaryHint = buildString {
        val trimmedTitle = w.entry.title.trim()
        if (trimmedTitle.isNotEmpty() && !trimmedTitle.equals(parentTitle, ignoreCase = true) &&
            !trimmedTitle.equals(primary, ignoreCase = true)
        ) {
            append(trimmedTitle)
        }
        val email = w.entry.email?.trim().orEmpty()
        if (email.isNotEmpty() && !email.equals(primary, ignoreCase = true)) {
            if (isNotEmpty()) append(" · ")
            append(email)
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .tactileCombinedClickable(onClick = onOpen, onLongClick = onLongClick)
            .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (w.entry.pinned) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(c.gold)
                    )
                }
                Text(
                    text = primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (groupName != null || secondaryHint.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (groupName != null) {
                        GroupPill(name = groupName, compact = true)
                    }
                    if (secondaryHint.isNotEmpty()) {
                        Text(
                            text = secondaryHint,
                            fontSize = 11.5.sp,
                            color = c.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (copyableUser.isNotEmpty()) {
                SubAccountCopyPill(
                    stateKey = w.entry.id to "user",
                    label = userLabel,
                    copiedLabel = copiedLabel,
                    accentTone = false,
                    onCopy = { onCopyUsername(copyableUser) }
                )
            }
            if (w.entry.password.isNotBlank()) {
                SubAccountCopyPill(
                    stateKey = w.entry.id to "pass",
                    label = passLabel,
                    copiedLabel = copiedLabel,
                    accentTone = true,
                    onCopy = onCopyPassword
                )
            }
        }
    }
}

/** 子账号行内紧凑快抄胶囊：点击触觉反馈 + 1.2s 翡翠绿「✓ 已复制」态变（状态严格绑定账号 ID）。 */
@Composable
private fun SubAccountCopyPill(
    stateKey: Any,
    label: String,
    copiedLabel: String,
    accentTone: Boolean,
    onCopy: () -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val haptics = LocalHapticFeedback.current
    var copied by remember(stateKey) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1200)
            copied = false
        }
    }

    val bg by animateColorAsState(
        targetValue = when {
            copied -> if (isMarathon) c.ok else c.okSoft
            accentTone -> c.accentSoft
            else -> c.surfaceMuted
        },
        animationSpec = tween(150),
        label = "subCopyBg"
    )
    val fg by animateColorAsState(
        targetValue = when {
            copied -> if (isMarathon) Color(0xFF090A0D) else c.ok
            accentTone -> c.accent
            else -> c.textSecondary
        },
        animationSpec = tween(150),
        label = "subCopyFg"
    )

    Row(
        Modifier
            .clip(RoundedCornerShape(if (isMarathon) 0.dp else 9.dp))
            .background(bg)
            .tactileClickable(pressedScale = 0.92f) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCopy()
                copied = true
            }
            .padding(horizontal = 9.dp, vertical = 5.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (copied) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(12.dp)
            )
        }
        Text(
            text = if (copied) copiedLabel else label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
internal fun AiConfigCard(
    w: AiConfigWithTags,
    groupName: String?,
    onOpen: () -> Unit,
    onCopyFirstKey: (() -> Unit)?,
    onLongClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val status = w.entry.lastTestStatus
    val okLabel = stringResource(R.string.home_ai_status_ok)
    val statusBadge: (@Composable () -> Unit)? = when {
        status == null -> null
        status == "OK" || status.startsWith("OK(") || status.startsWith("OK ") -> {
            { BkPill(okLabel, PillStyle.OK, withDot = true) }
        }
        else -> {
            val shortErr = status
                .removePrefix("FAIL ")
                .substringBefore(" ·")
                .removePrefix("HTTP_")
                .trim()
                .ifEmpty { "FAIL" }
            val badge: @Composable () -> Unit = { BkPill(shortErr, PillStyle.ERR, withDot = true) }
            badge
        }
    }
    val host = w.entry.baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
    val firstModel = w.keys.firstOrNull()?.models?.firstOrNull()
    val sub = if (firstModel != null) "$host · $firstModel" else "$host · ${w.keys.size} Key"
    val copyKeyDescription = stringResource(R.string.home_cd_copy_first_key)
    var scanTrigger by remember { mutableIntStateOf(0) }
    val aiHealthy = status != null && (status == "OK" || status.startsWith("OK(") || status.startsWith("OK "))
    val aiFailed = status != null && !aiHealthy

    VaultEntryCard(
        avatarName = w.entry.title,
        title = w.entry.title,
        pinned = w.entry.pinned,
        subtitle = sub,
        groupName = groupName,
        monoSubtitle = true,
        badge = statusBadge,
        trailingAction = onCopyFirstKey?.let { copy ->
            {
                BkCopyButton(
                    onCopy = {
                        scanTrigger++
                        copy()
                    },
                    compact = true,
                    contentDescription = copyKeyDescription
                )
            }
        },
        onClick = onOpen,
        onLongClick = onLongClick,
        selectionMode = selectionMode,
        selected = selected,
        onToggleSelect = onToggleSelect,
        marathonCode = when {
            aiHealthy -> "AI // ONLINE"
            aiFailed -> "AI // FAULT"
            else -> "AI // ${w.keys.size} KEYS"
        },
        marathonStrip = when {
            aiFailed -> MarathonCardStrip.DANGER
            aiHealthy -> MarathonCardStrip.MINT
            w.entry.pinned -> MarathonCardStrip.VOLT
            else -> MarathonCardStrip.MINT
        },
        marathonScanTrigger = scanTrigger
    )
}

@Composable
internal fun PromptCard(
    w: PromptSummary,
    groupName: String?,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val type = PromptType.from(w.entry.type)
    val (typeLabel, pillStyle) = when (type) {
        PromptType.IMAGEGEN -> stringResource(R.string.home_prompt_type_image) to PillStyle.BRAND
        PromptType.CUSTOM -> stringResource(R.string.home_prompt_type_custom) to PillStyle.WARN
        PromptType.REGULAR -> stringResource(R.string.home_prompt_type_regular) to PillStyle.MUT
    }
    // 轻量投影：只读三个子表计数，不再触达 images / fields / items 实体
    val fallbackSub = when (type) {
        PromptType.IMAGEGEN -> if (w.imageCount > 0) {
            stringResource(R.string.home_prompt_sub_image_refs, w.imageCount)
        } else {
            stringResource(R.string.home_prompt_sub_image)
        }
        PromptType.CUSTOM -> if (w.imageCount > 0) {
            stringResource(R.string.home_prompt_sub_custom_refs, w.fieldCount, w.imageCount)
        } else {
            stringResource(R.string.home_prompt_sub_custom, w.fieldCount)
        }
        PromptType.REGULAR -> stringResource(R.string.home_prompt_sub_regular, w.itemCount)
    }
    VaultEntryCard(
        avatarName = w.entry.title,
        title = w.entry.title,
        pinned = w.entry.pinned,
        subtitle = w.entry.notes?.takeIf { it.isNotBlank() } ?: fallbackSub,
        groupName = groupName,
        badge = { BkPill(typeLabel, pillStyle, withDot = false) },
        onClick = onOpen,
        onLongClick = onLongClick,
        selectionMode = selectionMode,
        selected = selected,
        onToggleSelect = onToggleSelect,
        marathonCode = when (type) {
            PromptType.IMAGEGEN -> "PROMPT // IMG"
            PromptType.CUSTOM -> "PROMPT // TPL"
            PromptType.REGULAR -> "PROMPT // TXT"
        },
        marathonStrip = when (type) {
            PromptType.IMAGEGEN -> MarathonCardStrip.VIOLET
            PromptType.CUSTOM -> MarathonCardStrip.VOLT
            PromptType.REGULAR -> MarathonCardStrip.WHITE
        }
    )
}
