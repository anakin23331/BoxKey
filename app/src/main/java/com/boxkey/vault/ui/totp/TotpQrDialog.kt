package com.boxkey.vault.ui.totp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.qr.QrEncoder
import com.boxkey.vault.qr.QrMatrix
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.MarathonActionSlab
import com.boxkey.vault.ui.theme.MarathonHatchBar
import com.boxkey.vault.ui.theme.MarathonMicroMatrix
import com.boxkey.vault.ui.theme.MarathonModalShell
import com.boxkey.vault.ui.theme.MicroMatrixShape
import com.boxkey.vault.ui.theme.MicroMatrixVariant
import com.boxkey.vault.ui.theme.tactileClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 二维码区域永远是纯白底，因此错误文字也用固定的深红，避免深色主题下浅色文字不可读。 */
private val QrErrorColor = Color(0xFFB42318)

/**
 * 2FA 二维码导出弹窗（HomeScreen 长按菜单与 TotpEditScreen 顶栏共用）。
 *
 * 设计要点：
 * - 二维码由 [QrEncoder] 在 [Dispatchers.Default] 异步编码，主线程零阻塞；
 * - 绘制走 Canvas 逐模块画纯黑方块，无 Bitmap 分配，任意 DPI 下都是矢量级锐利；
 * - 展示区固定纯白底 + 纯黑码，深色模式下依然可被任何相机稳定识别；
 * - 链接含明文密钥，复制走系统剪贴板并提示「仅限本人设备扫码迁移」。
 */
@Composable
fun TotpQrDialog(
    issuer: String,
    account: String,
    secret: String,
    algorithm: TotpAlgorithm,
    digits: Int,
    period: Int,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    // 先构造标准 Key URI：密钥非法时这里返回 null，UI 展示友好错误而不是崩溃
    val otpUri = remember(issuer, account, secret, algorithm, digits, period) {
        runCatching {
            TotpGenerator.buildOtpAuthUri(
                issuer = issuer,
                account = account,
                secret = secret,
                algorithm = algorithm,
                digits = digits,
                period = period
            )
        }.getOrNull()
    }

    // 编码在 Default 线程：QR 生成涉及矩阵搜索，放主线程会掉帧
    val matrix by produceState<QrMatrix?>(initialValue = null, key1 = otpUri) {
        value = otpUri?.let { uri ->
            withContext(Dispatchers.Default) { QrEncoder.encode(uri) }
        }
    }

    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }

    val isMarathon = BkTheme.isMarathon

    // 二维码内含明文密钥：无视全局「允许截图」设置，强制 FLAG_SECURE 防截屏与录屏
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)
    ) {
        if (isMarathon) {
            MarathonModalShell(
                code = "2FA // OTP_MIGRATE",
                title = issuer.ifBlank { "未命名 2FA" },
                onDismiss = onDismiss,
                modifier = Modifier.widthIn(max = 330.dp),
                footer = {
                    MarathonActionSlab(
                        onClick = {
                            val uri = otpUri ?: return@MarathonActionSlab
                            copyToClipboard(context, "2FA 迁移链接", uri)
                            copied = true
                        },
                        enabled = otpUri != null,
                        backgroundColor = if (copied) c.okSoft else c.surfaceElevated,
                        borderColor = if (copied) c.ok else c.borderStrong,
                        burstColor = if (copied) c.ok else c.accent,
                        burstVariant = BurstVariant.RETICLE
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (copied) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = c.ok,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(
                                text = if (copied) "已复制链接" else "复制链接",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (copied) c.ok else c.textPrimary
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    MarathonActionSlab(
                        onClick = onDismiss,
                        backgroundColor = c.accent,
                        borderColor = c.accent,
                        burstColor = c.onAccent,
                        burstVariant = BurstVariant.SHARDS
                    ) {
                        Text(
                            text = "完成",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.onAccent,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                        )
                    }
                }
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (account.isNotBlank()) {
                        Text(
                            text = account,
                            fontSize = 12.sp,
                            fontFamily = c.monoFamily,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // 固定纯白底 0dp 锐角二维码视口，深色模式也保证相机稳定识别
                    Box(
                        modifier = Modifier
                            .background(Color.White)
                            .border(2.dp, c.accent)
                            .padding(14.dp)
                            .size(216.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val current = matrix
                        when {
                            otpUri == null -> Text(
                                text = "密钥无效，无法生成二维码",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = QrErrorColor,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            current == null -> MarathonMicroMatrix(
                                variant = MicroMatrixVariant.MICRO_3X3,
                                size = 28.dp,
                                color = Color.Black,
                                shape = MicroMatrixShape.SQUARE,
                                speed = 1.2f
                            )
                            else -> Canvas(Modifier.size(216.dp)) {
                                val count = current.size
                                if (count <= 0) return@Canvas
                                val cell = size.width / count
                                for (y in 0 until count) {
                                    val top = y * cell
                                    for (x in 0 until count) {
                                        if (current.get(x, y)) {
                                            drawRect(
                                                color = Color.Black,
                                                topLeft = Offset(x * cell, top),
                                                size = Size(cell + 0.5f, cell + 0.5f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "${algorithm.label} // $digits DIGITS // ${period}S",
                        fontSize = 11.sp,
                        fontFamily = c.monoFamily,
                        color = c.textTertiary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.warnSoft)
                            .border(1.dp, c.warn.copy(alpha = 0.65f))
                    ) {
                        MarathonHatchBar(color = c.warn.copy(alpha = 0.7f), height = 3.dp)
                        Text(
                            text = "含明文密钥，仅限本人设备扫码迁移",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.warn,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            return@Dialog
        }

        Surface(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = c.surface,
            border = BorderStroke(0.5.dp, c.border)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                /* ---------- 顶部标题区 ---------- */
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BkAvatar(name = issuer.ifBlank { "2FA" }, size = 40.dp)

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = issuer.ifBlank { "未命名 2FA" },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (account.isNotBlank()) {
                            Text(
                                text = account,
                                fontSize = 12.5.sp,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(c.surfaceMuted)
                            .tactileClickable(pressedScale = 0.9f, haptic = true, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭",
                            tint = c.textTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                /* ---------- 二维码展示区（固定纯白底，深色模式也一致） ---------- */
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(0.75.dp, c.border)
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(14.dp)
                                .size(216.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val current = matrix
                            when {
                                otpUri == null -> Text(
                                    text = "密钥无效，无法生成二维码",
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    color = QrErrorColor,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                )
                                current == null -> CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    color = c.accent,
                                    strokeWidth = 2.dp
                                )
                                else -> Canvas(Modifier.size(216.dp)) {
                                    val count = current.size
                                    if (count <= 0) return@Canvas
                                    val cell = size.width / count
                                    for (y in 0 until count) {
                                        val top = y * cell
                                        for (x in 0 until count) {
                                            if (current.get(x, y)) {
                                                drawRect(
                                                    color = Color.Black,
                                                    topLeft = Offset(x * cell, top),
                                                    // 宽高各加 0.5px，盖住相邻格之间的抗锯齿白缝
                                                    size = Size(cell + 0.5f, cell + 0.5f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                /* ---------- 参数与安全提示 ---------- */
                Text(
                    text = "${algorithm.label} · $digits 位 · $period 秒",
                    fontSize = 11.5.sp,
                    fontFamily = c.monoFamily,
                    color = c.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.warnSoft)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "含明文密钥，仅限本人设备扫码迁移",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.warn,
                        textAlign = TextAlign.Center
                    )
                }

                /* ---------- 底部双按钮 ---------- */
                val copyBg by animateColorAsState(
                    targetValue = if (copied) c.okSoft else c.surfaceMuted,
                    animationSpec = tween(160),
                    label = "qrCopyBg"
                )
                val copyFg by animateColorAsState(
                    targetValue = when {
                        otpUri == null -> c.textTertiary
                        copied -> c.ok
                        else -> c.textSecondary
                    },
                    animationSpec = tween(160),
                    label = "qrCopyFg"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(copyBg)
                            .tactileClickable(enabled = otpUri != null, pressedScale = 0.97f) {
                                val uri = otpUri ?: return@tactileClickable
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                copyToClipboard(context, "2FA 迁移链接", uri)
                                copied = true
                            },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (copied) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = copyFg,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "已复制链接",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = copyFg,
                                maxLines = 1
                            )
                        } else {
                            Text(
                                text = "复制链接",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = copyFg,
                                maxLines = 1
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(0.75f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(c.accent)
                            .tactileClickable(pressedScale = 0.97f, haptic = true, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "完成",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.onAccent
                        )
                    }
                }
            }
        }
    }
}
