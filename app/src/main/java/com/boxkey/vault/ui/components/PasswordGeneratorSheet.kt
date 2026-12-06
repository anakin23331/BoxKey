package com.boxkey.vault.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.crypto.PasswordGenerator
import com.boxkey.vault.crypto.PasswordOptions
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable

/** 密码生成器（PRD 3.5）：SecureRandom + 实时熵强度条 + 字符类型语法着色 + 旋转弹簧刷新。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasswordGeneratorSheet(
    onDismiss: () -> Unit,
    onUse: (String) -> Unit
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    // 生成器偏好跨会话复用：上次的长度/字符集/易混淆排除在打开面板时原样恢复。
    val settings = remember(context) {
        (context.applicationContext as BoxKeyApp).container.settings
    }
    var options by remember(settings) { mutableStateOf(settings.getPasswordOptions()) }
    var lengthValue by remember(settings) { mutableFloatStateOf(options.length.toFloat()) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var spinTrigger by remember { mutableIntStateOf(0) }
    val spinAngle = remember { Animatable(0f) }

    /** 应用新配置：立即持久化并重新生成，开关与滑块共用同一条路径。 */
    fun generate(next: PasswordOptions) {
        options = next
        settings.savePasswordOptions(next)
        val generated = PasswordGenerator.generate(next)
        password = generated
        error = if (generated.isEmpty()) "至少选择一组字符集" else null
    }

    LaunchedEffect(Unit) { generate(options) }
    LaunchedEffect(spinTrigger) {
        if (spinTrigger > 0) {
            spinAngle.snapTo(0f)
            spinAngle.animateTo(360f, animationSpec = BkMotion.smooth())
        }
    }

    // 熵值随真实字符池变化：排除易混淆字符后池子变小，强度同步下降。
    val entropy = PasswordGenerator.entropyBits(options)
    val strengthFraction by animateFloatAsState(
        targetValue = (entropy / 110.0).toFloat().coerceIn(0f, 1f),
        animationSpec = BkMotion.smooth(),
        label = "strength"
    )
    val (strengthLabel, strengthTargetColor) = when {
        entropy <= 0.0 -> "无效" to c.textTertiary
        entropy < 55.0 -> "较弱" to c.danger
        entropy < 78.0 -> "良好" to c.warn
        entropy < 100.0 -> "强" to c.ok
        else -> "极强" to c.accent
    }
    val strengthColor by animateColorAsState(strengthTargetColor, tween(200), label = "strengthColor")

    // 排除易混淆字符时，副标题同步展示缩减后的实际可用区间。
    val upperSample = if (options.excludeAmbiguous) "A – Z（不含 I / O）" else "A – Z"
    val lowerSample = if (options.excludeAmbiguous) "a – z（不含 l）" else "a – z"
    val digitSample = if (options.excludeAmbiguous) "2 – 9" else "0 – 9"

    // 跳过半展开态：打开即完整展开，无需二次上拉即可直接看到并点击「填入此密码」。
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // 配置区可滚动且按实际内容收缩；底部「填入此密码」常驻固定，小屏/大字号下也永不被挤出首屏。
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "密码生成器",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    BkPill(
                        text = "$strengthLabel · ${entropy.toInt()} bit",
                        style = when {
                            entropy < 55.0 -> PillStyle.ERR
                            entropy < 78.0 -> PillStyle.WARN
                            entropy < 100.0 -> PillStyle.OK
                            else -> PillStyle.BRAND
                        },
                        withDot = true
                    )
                }

                // 预览框：字母主色 / 数字蓝 / 符号琥珀，清晰辨识
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.surfaceMuted)
                        .border(0.5.dp, c.border, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val colored = remember(password, c.textPrimary, c.accent, c.gold) {
                            buildAnnotatedString {
                                password.forEach { ch ->
                                    val col = when {
                                        ch.isDigit() -> c.accent
                                        !ch.isLetter() -> c.gold
                                        else -> c.textPrimary
                                    }
                                    withStyle(SpanStyle(color = col)) { append(ch) }
                                }
                            }
                        }
                        Text(
                            text = if (password.isBlank()) buildAnnotatedString {
                                withStyle(SpanStyle(color = c.textTertiary)) { append("无可生成") }
                            } else colored,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = c.monoFamily,
                            lineHeight = 24.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(c.surface)
                                .border(0.5.dp, c.border, CircleShape)
                                .tactileClickable(pressedScale = 0.88f) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    spinTrigger++
                                    generate(options)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "重新生成",
                                tint = c.textPrimary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer { rotationZ = spinAngle.value }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.border)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(strengthFraction)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(strengthColor)
                        )
                    }
                }

                if (error != null) {
                    Text(error!!, color = c.danger, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }

                // 长度调节
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "密码长度",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${lengthValue.toInt()} 位",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = c.monoFamily,
                            color = c.accent
                        )
                    }
                    Slider(
                        value = lengthValue,
                        onValueChange = {
                            lengthValue = it
                            val nextLength = it.toInt()
                            if (nextLength != options.length) {
                                generate(options.copy(length = nextLength))
                            }
                        },
                        valueRange = PasswordGenerator.MIN_LENGTH.toFloat()..PasswordGenerator.MAX_LENGTH.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = c.accent,
                            activeTrackColor = c.accent,
                            inactiveTrackColor = c.surfaceMuted
                        )
                    )
                }

                BkGroupCard {
                    CharToggleRow("大写字母", upperSample, options.upper) {
                        generate(options.copy(upper = it))
                    }
                    BkGroupDivider()
                    CharToggleRow("小写字母", lowerSample, options.lower) {
                        generate(options.copy(lower = it))
                    }
                    BkGroupDivider()
                    CharToggleRow("数字", digitSample, options.digits) {
                        generate(options.copy(digits = it))
                    }
                    BkGroupDivider()
                    CharToggleRow("特殊符号", "!@#\$%&*", options.symbols) {
                        generate(options.copy(symbols = it))
                    }
                    BkGroupDivider()
                    CharToggleRow("排除易混淆字符", "移除 0 / O / 1 / l / I", options.excludeAmbiguous) {
                        generate(options.copy(excludeAmbiguous = it))
                    }
                }
            }

            // 固定底栏：主操作按钮始终一屏可见，无需再上拉面板
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp)
            ) {
                BkPrimaryButton(
                    text = "填入此密码",
                    enabled = password.isNotEmpty(),
                    onClick = { onUse(password) }
                )
            }
        }
    }
}

@Composable
private fun CharToggleRow(
    title: String,
    sample: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.textPrimary)
            Text(sample, fontSize = 11.5.sp, fontFamily = c.monoFamily, color = c.textTertiary)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
