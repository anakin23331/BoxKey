package com.boxkey.vault.quickfill

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.R
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.AiKey
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable

/* ============================== 列表行 ============================== */

/** 账号行：头像 + 标题 + 用户名 + 关联 2FA 徽标 + 两枚紧凑快捷动作。 */
@Composable
internal fun QuickAccountRow(
    entry: AccountEntry,
    hasTotp: Boolean,
    onOpen: () -> Unit,
    onCopyUsername: () -> Unit,
    onCopyPassword: () -> Unit
) {
    val c = BkTheme.colors
    val subtitle = listOfNotNull(
        entry.username.takeIf { it.isNotBlank() },
        entry.email?.takeIf { it.isNotBlank() && it != entry.username }
    ).joinToString(" · ").ifBlank { stringResource(R.string.qfill_row_no_username) }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(0.5.dp, c.border),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.99f, haptic = true, onClick = onOpen)
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BkAvatar(name = entry.title, size = 40.dp, pinned = entry.pinned)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.title.ifBlank {
                            stringResource(R.string.qfill_row_unnamed_account)
                        },
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (hasTotp) {
                        Spacer(Modifier.width(6.dp))
                        BkPill(
                            text = stringResource(R.string.qfill_label_totp),
                            style = PillStyle.BRAND,
                            withDot = false
                        )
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
            }
            Spacer(Modifier.width(6.dp))
            QuickMiniAction(
                labelRes = R.string.qfill_action_user,
                enabled = entry.username.isNotBlank(),
                onClick = onCopyUsername
            )
            Spacer(Modifier.width(4.dp))
            QuickMiniAction(
                labelRes = R.string.qfill_action_password,
                enabled = entry.password.isNotEmpty(),
                onClick = onCopyPassword
            )
        }
    }
}

/** 行内紧凑动作：只承载「复制并关闭」这类一击即走的语义。 */
@Composable
internal fun QuickMiniAction(@StringRes labelRes: Int, enabled: Boolean, onClick: () -> Unit) {
    val c = BkTheme.colors
    Box(
        Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (enabled) c.accentSoft else c.surfaceMuted)
            .tactileClickable(enabled = enabled, pressedScale = 0.92f) { onClick() }
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(labelRes),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.accent else c.textTertiary,
            maxLines = 1
        )
    }
}

/**
 * 行内接力条：通知发不出去时的降级路径。
 *
 * 刻意保留「复制用户名 / 复制密码 / 复制 2FA / 完成」四件事，让拒绝通知权限的用户
 * 依旧能一次停留内拿齐所需内容，而不是被逼回主界面。
 */
@Composable
internal fun QuickInlineRelay(
    hasUsername: Boolean,
    hasPassword: Boolean,
    hasTotp: Boolean,
    onCopyUsername: () -> Unit,
    onCopyPassword: () -> Unit,
    onCopyTotp: () -> Unit,
    onDone: () -> Unit
) {
    val c = BkTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(c.accentSoft)
            .padding(10.dp)
    ) {
        Text(
            text = stringResource(R.string.qfill_relay_inline_title),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.accent
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QuickInlineAction(
                labelRes = R.string.qfill_label_username,
                enabled = hasUsername,
                modifier = Modifier.weight(1f),
                onClick = onCopyUsername
            )
            QuickInlineAction(
                labelRes = R.string.qfill_action_password,
                enabled = hasPassword,
                modifier = Modifier.weight(1f),
                onClick = onCopyPassword
            )
            if (hasTotp) {
                QuickInlineAction(
                    labelRes = R.string.qfill_label_totp,
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    onClick = onCopyTotp
                )
            }
            QuickInlineAction(
                labelRes = R.string.common_done,
                enabled = true,
                modifier = Modifier.weight(1f),
                onClick = onDone
            )
        }
    }
}

@Composable
internal fun QuickInlineAction(
    @StringRes labelRes: Int,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    Box(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (enabled) c.accent else c.surfaceMuted)
            .tactileClickable(enabled = enabled, pressedScale = 0.94f) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(labelRes),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.onAccent else c.textTertiary,
            maxLines = 1
        )
    }
}

/** 2FA 行：200ms 心跳驱动的 6/8 位动态码 + 剩余秒数细进度条。 */
@Composable
internal fun QuickTotpRow(entry: TotpEntry, nowMs: Long, onCopy: () -> Unit) {
    val c = BkTheme.colors
    // 任何密钥异常（非法 Base32 / 空密钥）都只降级成占位文案，绝不把整页拖崩。
    val code = remember(entry.id, entry.secret, entry.period, entry.digits, entry.algorithm, nowMs) {
        runCatching {
            TotpGenerator.generateCode(
                secret = entry.secret,
                nowMs = nowMs,
                period = entry.period.coerceAtLeast(1),
                digits = entry.digits,
                algorithm = TotpAlgorithm.from(entry.algorithm)
            )
        }.getOrNull()
    }
    val urgent = code != null && code.remainingSeconds <= 5
    val codeColor = when {
        code == null -> c.textTertiary
        urgent -> c.danger
        else -> c.accent
    }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(0.5.dp, c.border),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.99f, haptic = true, onClick = onCopy)
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BkAvatar(
                name = entry.issuer.ifBlank { stringResource(R.string.qfill_label_totp) },
                size = 40.dp,
                pinned = entry.pinned
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.issuer.ifBlank { stringResource(R.string.qfill_label_totp) },
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = entry.account.ifBlank {
                        stringResource(R.string.qfill_row_totp_placeholder)
                    },
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = code?.formatted ?: "——— ———",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = c.monoFamily,
                    color = codeColor,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .width(62.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(c.border)
                ) {
                    if (code != null) {
                        Box(
                            Modifier
                                .fillMaxWidth(code.progress)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(codeColor)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (code != null) {
                        stringResource(R.string.qfill_row_seconds, code.remainingSeconds)
                    } else {
                        stringResource(R.string.qfill_row_totp_invalid)
                    },
                    fontSize = 10.sp,
                    color = c.textTertiary,
                    maxLines = 1
                )
            }
        }
    }
}

/** AI Key 行：平台名 + 每个 Key 一枚芯片，点芯片直接复制。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickAiRow(config: AiConfigWithTags, onCopyKey: (AiKey) -> Unit) {
    val c = BkTheme.colors
    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(0.5.dp, c.border),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BkAvatar(name = config.entry.title, size = 38.dp, pinned = config.entry.pinned)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = config.entry.title.ifBlank {
                            stringResource(R.string.qfill_row_unnamed_ai)
                        },
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (config.keys.isEmpty()) {
                            stringResource(R.string.qfill_row_no_key)
                        } else {
                            stringResource(R.string.qfill_row_key_count, config.keys.size)
                        },
                        fontSize = 11.5.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (config.keys.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    config.keys.forEach { key ->
                        Box(
                            Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(c.surfaceMuted)
                                .tactileClickable(pressedScale = 0.93f, haptic = true) {
                                    onCopyKey(key)
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = key.name.ifBlank {
                                    stringResource(R.string.qfill_row_default_key)
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
