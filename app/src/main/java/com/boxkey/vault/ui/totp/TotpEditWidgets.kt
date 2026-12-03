package com.boxkey.vault.ui.totp

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.crypto.RecoveryCodeCodec
import com.boxkey.vault.crypto.RecoveryCodeItem
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpCode
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.ui.components.BkCopyButton
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import kotlinx.coroutines.delay

/* ============ 备用恢复码卡片（导入 / 逐条复制 / 标记已用） ============ */

/**
 * 2FA 备用恢复码（v10）：平台给的一次性码，登录受阻时用来救场。
 *
 * - 标题行右侧给「剩余 X / Y」统计与「批量导入」，不占正文空间；
 * - 空态只留一句引导 + 一个导入按钮，不渲染无意义的空卡片；
 * - 每行左侧圆点即「已使用」勾选（点一下未用 ↔ 已用），已用灰态并加删除线；
 * - 恢复码属于敏感内容，复制统一按 sensitive 写剪贴板，系统预览不显示明文。
 */
@Composable
internal fun RecoveryCodesSection(
    codes: List<RecoveryCodeItem>,
    feedback: String?,
    onToggleUsed: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
    onImport: (String) -> Unit
) {
    val c = BkTheme.colors
    val context = LocalContext.current
    var showAll by remember { mutableStateOf(true) }
    var importOpen by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val unused = RecoveryCodeCodec.unusedCount(codes)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.borderStrong,
        errorBorderColor = c.danger
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BkSectionLabel(
            text = "备用恢复码",
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (codes.isNotEmpty()) {
                        Text(
                            text = "剩余 $unused / ${codes.size}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (unused > 0) c.ok else c.textTertiary
                        )
                    }
                    Text(
                        text = "批量导入",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .tactileClickable(pressedScale = 0.94f) {
                                importText = ""
                                importOpen = true
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        )

        if (codes.isEmpty()) {
            // 空态：一句引导 + 一个入口，保持页面清爽
            BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "可粘贴平台提供的一次性备用恢复码，逐条复制并标记已使用",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = c.textTertiary
                    )
                    BkSecondaryButton(
                        text = "粘贴导入恢复码",
                        onClick = {
                            importText = ""
                            importOpen = true
                        }
                    )
                }
            }
        } else {
            BkGroupCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "点左侧圆点标记已使用",
                        fontSize = 11.sp,
                        color = c.textTertiary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (showAll) "隐藏全部" else "显示全部",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .tactileClickable(pressedScale = 0.94f) { showAll = !showAll }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                codes.forEachIndexed { index, item ->
                    BkGroupDivider(startIndent = 0.dp)
                    RecoveryCodeRow(
                        item = item,
                        visible = showAll,
                        onToggleUsed = { onToggleUsed(index) },
                        onCopy = { copyToClipboard(context, "2FA 恢复码", item.code, sensitive = true) },
                        onRemove = { onRemove(index) }
                    )
                }
                BkGroupDivider(startIndent = 0.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "清空全部恢复码",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.danger,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .tactileClickable(pressedScale = 0.94f) { confirmClear = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        feedback?.let {
            Text(
                text = it,
                fontSize = 12.sp,
                color = c.textSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    if (importOpen) {
        AlertDialog(
            onDismissRequest = { importOpen = false },
            containerColor = c.surface,
            title = { Text("批量导入恢复码", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "支持多行粘贴，序号会被自动去除；重复的恢复码不会重复添加。",
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        placeholder = {
                            Text(
                                text = "每行一条，或用逗号/空格分隔，自动去除序号",
                                fontSize = 13.sp,
                                color = c.textTertiary
                            )
                        },
                        minLines = 4,
                        maxLines = 8,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        // 一次性恢复码等同凭据：Password 键盘语义 + 关闭自动纠错，避免被输入法缓存
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onImport(importText)
                    importText = ""
                    importOpen = false
                }) {
                    Text("导入", color = c.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton({ importOpen = false }) { Text("取消", color = c.textSecondary) }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = c.surface,
            title = { Text("清空全部恢复码？", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Text(
                    text = "将移除当前条目的 ${codes.size} 条备用恢复码，保存前仍可放弃更改。",
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton({
                    confirmClear = false
                    onClear()
                }) {
                    Text("清空", color = c.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton({ confirmClear = false }) { Text("取消", color = c.textSecondary) }
            }
        )
    }
}

/** 单条恢复码：左侧「已使用」圆点 + 等宽码值 + 复制 / 删除。 */
@Composable
internal fun RecoveryCodeRow(
    item: RecoveryCodeItem,
    visible: Boolean,
    onToggleUsed: () -> Unit,
    onCopy: () -> Unit,
    onRemove: () -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (item.used) c.surfaceMuted else c.accentSoft)
                .border(
                    width = 0.75.dp,
                    color = if (item.used) c.border else c.accent.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(999.dp)
                )
                .tactileClickable(pressedScale = 0.9f, haptic = true, onClick = onToggleUsed),
            contentAlignment = Alignment.Center
        ) {
            if (item.used) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "标记为未使用",
                    tint = c.ok,
                    modifier = Modifier.size(14.dp)
                )
            } else {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(c.accent)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = if (visible) item.code else "••••-••••-••••",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = c.monoFamily,
                letterSpacing = 0.4.sp,
                textDecoration = if (item.used) TextDecoration.LineThrough else TextDecoration.None,
                color = if (item.used) c.textTertiary else c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (item.used) "已使用" else "未使用",
                fontSize = 11.sp,
                color = if (item.used) c.textTertiary else c.ok
            )
        }
        BkCopyButton(
            onCopy = onCopy,
            compact = true,
            contentDescription = "复制恢复码",
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .tactileClickable(pressedScale = 0.9f, onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "删除恢复码",
                tint = c.textTertiary,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
internal fun LiveCodePreview(
    secret: String,
    digits: Int,
    period: Int,
    algorithm: TotpAlgorithm
) {
    val c = BkTheme.colors
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var copied by remember { mutableStateOf(false) }
    var nextCopied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }
    LaunchedEffect(nextCopied) {
        if (nextCopied) {
            delay(1400)
            nextCopied = false
        }
    }
    LaunchedEffect(secret, digits, period, algorithm) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(250)
        }
    }

    val code: TotpCode? = remember(secret, digits, period, algorithm, nowMs) {
        runCatching {
            TotpGenerator.generateCode(
                secret = secret,
                nowMs = nowMs,
                period = period,
                digits = digits,
                algorithm = algorithm
            )
        }.getOrNull()
    }
    if (code == null) return

    val urgent = code.remainingSeconds <= 5

    // 末 5 秒预显下一窗口验证码：按「周期窗口」做 remember 键，窗口内不重复计算 HMAC
    val safePeriod = period.coerceAtLeast(1)
    val periodMs = safePeriod * 1000L
    val window = Math.floorDiv(nowMs / 1000L, safePeriod.toLong())
    val nextCode: TotpCode? = remember(secret, digits, safePeriod, algorithm, window, urgent) {
        if (!urgent) null
        else runCatching {
            TotpGenerator.generateCode(
                secret = secret,
                nowMs = (window + 1L) * periodMs,
                period = safePeriod,
                digits = digits,
                algorithm = algorithm
            )
        }.getOrNull()
    }

    val codeColor by animateColorAsState(
        targetValue = when {
            copied -> c.ok
            urgent -> c.danger
            else -> c.textPrimary
        },
        animationSpec = tween(260),
        label = "previewCodeColor"
    )

    fun copyNow() {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        copyToClipboard(context, "验证码", code.code)
        copied = true
    }

    BkGroupCard(
        modifier = Modifier.tactileClickable(pressedScale = 0.99f) { copyNow() },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "实时验证码 · 点击复制核对",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.textTertiary
                )
                Spacer(Modifier.height(4.dp))
                AnimatedContent(
                    targetState = code.formatted,
                    transitionSpec = {
                        (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(180)))
                            .togetherWith(slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "previewCode"
                ) { formatted ->
                    Text(
                        text = formatted,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        letterSpacing = 1.5.sp,
                        color = codeColor
                    )
                }
                // 末 5 秒把下一窗口的码提前摆出来，避免用户抄到一半撞上跳变
                AnimatedVisibility(
                    visible = urgent && nextCode != null,
                    enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                    exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(130))
                ) {
                    nextCode?.let { next ->
                        Row(
                            Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (nextCopied) c.okSoft else c.surfaceMuted)
                                .tactileClickable(pressedScale = 0.94f) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    copyToClipboard(context, "下一周期验证码", next.code)
                                    nextCopied = true
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = if (nextCopied) "已复制下一码" else "下一码",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (nextCopied) c.ok else c.textTertiary
                            )
                            Text(
                                text = next.formatted,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = c.monoFamily,
                                letterSpacing = 0.8.sp,
                                color = if (nextCopied) c.ok else c.textSecondary
                            )
                        }
                    }
                }
            }
            PreviewCountdownRing(
                progress = code.progress,
                seconds = code.remainingSeconds,
                danger = urgent,
                diameter = 42.dp
            )
            Spacer(Modifier.width(4.dp))
            BkCopyButton(
                onCopy = { copyNow() },
                compact = true,
                externalCopied = copied,
                contentDescription = "复制验证码"
            )
        }
    }
}

@Composable
internal fun PreviewCountdownRing(
    progress: Float,
    seconds: Int,
    danger: Boolean,
    diameter: Dp = 40.dp
) {
    val c = BkTheme.colors
    val arcColor by animateColorAsState(if (danger) c.danger else c.accent, tween(360), label = "ringColor")
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(220, easing = LinearEasing), label = "ringProg")
    val secondsColor by animateColorAsState(if (danger) c.danger else c.textSecondary, tween(360), label = "ringSec")

    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 3.dp.toPx()
            val inset = sw / 2f
            val arcSize = Size(size.width - sw, size.height - sw)
            drawArc(c.surfaceMuted, -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            if (animated > 0.002f) {
                drawArc(arcColor, -90f, 360f * animated, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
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

@Composable
internal fun ParamPicker(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val c = BkTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.textTertiary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { index, option ->
                BkFilterPill(
                    label = option,
                    selected = index == selectedIndex,
                    onClick = { onSelect(index) },
                    compact = true
                )
            }
        }
    }
}
