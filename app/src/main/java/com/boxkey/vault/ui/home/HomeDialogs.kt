package com.boxkey.vault.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.boxkey.vault.R
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.data.db.VaultGroup
import com.boxkey.vault.ui.components.BatchGroupSheet
import com.boxkey.vault.ui.components.BkQrGlyph
import com.boxkey.vault.ui.components.BkSheetAction
import com.boxkey.vault.ui.components.EntryActionSheet
import com.boxkey.vault.ui.components.PasswordGeneratorSheet
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.MarathonActionSlab
import com.boxkey.vault.ui.theme.MarathonModalShell
import com.boxkey.vault.ui.totp.TotpQrDialog

/* ============ 首页各类底部面板与确认框（从 HomeScreen 拆出，行为保持不变） ============ */

/**
 * 批量 / 单条「移至分组」面板：统一从分组列表解析出展示用名称，避免调用方重复拼装。
 *
 * [selectedCount] 为 1 时面板文案自动切成「设置{域}分组」，与单条快捷移动共用同一套 UI。
 */
@Composable
internal fun HomeBatchMoveSheet(
    scopeLabel: String,
    selectedCount: Int,
    groups: List<VaultGroup>,
    onDismiss: () -> Unit,
    onApplyGroup: (Long?, String) -> Unit,
    onCreateAndApply: (String) -> Unit
) {
    BatchGroupSheet(
        scopeLabel = scopeLabel,
        selectedCount = selectedCount,
        groups = groups,
        onDismiss = onDismiss,
        onApplyGroup = { gid ->
            val label = groups.firstOrNull { it.id == gid }?.name.orEmpty()
            onApplyGroup(gid, label)
        },
        onCreateAndApply = onCreateAndApply
    )
}

/**
 * 条目长按操作面板：置顶 / 移至分组 / 批量选择 / 编辑 / 复制一份 / 导出二维码 / 删除。
 *
 * 所有动作都由调用方以 lambda 注入，面板本身不持有 ViewModel，便于聚合搜索页与 Tab 列表复用。
 */
@Composable
internal fun EntryActionTargetSheet(
    target: ActionTarget,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onMoveToGroup: () -> Unit,
    onEnterSelection: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onExportQr: () -> Unit,
    onDelete: () -> Unit
) {
    // 所有文案在 Composable 作用域内整理解析，actions 只是纯数据列表
    val pinLabel = stringResource(
        if (target.pinned) R.string.home_action_unpin else R.string.home_action_pin
    )
    val moveGroupLabel = stringResource(R.string.home_action_move_group)
    val enterBatchLabel = stringResource(R.string.home_action_enter_batch)
    val editLabel = stringResource(R.string.common_edit)
    val duplicateLabel = stringResource(R.string.home_action_duplicate)
    val exportQrLabel = stringResource(R.string.home_action_export_qr)
    val deleteLabel = stringResource(R.string.common_delete)

    EntryActionSheet(
        title = target.title,
        subtitle = target.subtitle,
        actions = buildList {
            add(
                BkSheetAction(
                    label = pinLabel,
                    icon = Icons.Filled.Star,
                    onClick = onTogglePin
                )
            )
            add(
                BkSheetAction(
                    label = moveGroupLabel,
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = onMoveToGroup
                )
            )
            add(
                BkSheetAction(
                    label = enterBatchLabel,
                    icon = Icons.Filled.Check,
                    onClick = onEnterSelection
                )
            )
            add(
                BkSheetAction(
                    label = editLabel,
                    icon = Icons.Filled.Edit,
                    onClick = onEdit
                )
            )
            // 编辑之后、导出二维码 / 删除之前：一键完整克隆
            add(
                BkSheetAction(
                    label = duplicateLabel,
                    customIcon = { tint ->
                        Icon(
                            painter = painterResource(R.drawable.ic_copy),
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = onDuplicate
                )
            )
            // 仅 2FA 条目：编辑之后、删除之前插入「导出二维码」
            if (target.totpEntry != null) {
                add(
                    BkSheetAction(
                        label = exportQrLabel,
                        customIcon = { tint -> BkQrGlyph(tint = tint, modifier = Modifier.size(19.dp)) },
                        onClick = onExportQr
                    )
                )
            }
            add(
                BkSheetAction(
                    label = deleteLabel,
                    icon = Icons.Filled.Delete,
                    danger = true,
                    onClick = onDelete
                )
            )
        },
        onDismiss = onDismiss
    )
}

/** 批量删除二次确认：明确告知「进回收站保留 30 天」，2FA 额外说明不影响平台侧绑定。 */
@Composable
internal fun BatchDeleteConfirmDialog(
    count: Int,
    scopeLabel: String,
    isTotpTab: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val c = BkTheme.colors
    val baseMessage = stringResource(R.string.home_batch_delete_message, count, scopeLabel)
    val totpNote = if (isTotpTab) stringResource(R.string.home_batch_delete_totp_note) else null
    val batchMessage = if (totpNote != null) "$baseMessage\n$totpNote" else baseMessage
    if (BkTheme.isMarathon) {
        Dialog(onDismissRequest = onDismiss) {
            MarathonModalShell(
                code = "WARN // BATCH_TRASH",
                title = stringResource(R.string.home_trash_dialog_title),
                danger = true,
                onDismiss = onDismiss,
                footer = {
                    MarathonActionSlab(
                        onClick = onDismiss,
                        backgroundColor = c.surfaceElevated,
                        borderColor = c.borderStrong,
                        burstColor = c.accent,
                        burstVariant = BurstVariant.RETICLE
                    ) {
                        Text(
                            stringResource(R.string.common_cancel),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textSecondary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    MarathonActionSlab(
                        onClick = onConfirm,
                        backgroundColor = c.danger,
                        borderColor = c.danger,
                        burstColor = Color.White,
                        burstVariant = BurstVariant.SHARDS
                    ) {
                        Text(
                            stringResource(R.string.home_batch_delete_confirm, count),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                }
            ) {
                Text(text = batchMessage, fontSize = 13.5.sp, color = c.textSecondary, lineHeight = 20.sp)
            }
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                text = stringResource(R.string.home_trash_dialog_title),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
            Text(
                text = batchMessage,
                fontSize = 14.sp,
                color = c.textSecondary
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.home_batch_delete_confirm, count),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.danger
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel), fontSize = 14.sp, color = c.textSecondary)
            }
        }
    )
}

/** 单条删除二次确认：与批量确认共用同一套「回收站 30 天」口径。 */
@Composable
internal fun PendingDeleteDialog(
    item: HomeViewModel.PendingDelete,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        Dialog(onDismissRequest = onDismiss) {
            MarathonModalShell(
                code = "WARN // SOFT_DELETE",
                title = stringResource(R.string.home_trash_dialog_title),
                danger = true,
                onDismiss = onDismiss,
                footer = {
                    MarathonActionSlab(
                        onClick = onDismiss,
                        backgroundColor = c.surfaceElevated,
                        borderColor = c.borderStrong,
                        burstColor = c.accent,
                        burstVariant = BurstVariant.RETICLE
                    ) {
                        Text(
                            stringResource(R.string.common_cancel),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textSecondary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    MarathonActionSlab(
                        onClick = onConfirm,
                        backgroundColor = c.danger,
                        borderColor = c.danger,
                        burstColor = Color.White,
                        burstVariant = BurstVariant.SHARDS
                    ) {
                        Text(
                            stringResource(R.string.home_trash_move),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                }
            ) {
                Text(
                    stringResource(R.string.home_delete_message, item.title),
                    fontSize = 13.5.sp,
                    color = c.textSecondary,
                    lineHeight = 20.sp
                )
            }
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                stringResource(R.string.home_trash_dialog_title),
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
            Text(
                stringResource(R.string.home_delete_message, item.title),
                color = c.textSecondary
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.home_trash_move),
                    color = c.danger,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel), color = c.textSecondary)
            }
        }
    )
}

/** 2FA 导出二维码弹窗：把条目字段映射成生成器参数，保留原有 6/8 位与周期兜底规则。 */
@Composable
internal fun TotpQrExportDialog(entry: TotpEntry, onDismiss: () -> Unit) {
    TotpQrDialog(
        issuer = entry.issuer,
        account = entry.account,
        secret = entry.secret,
        algorithm = TotpAlgorithm.from(entry.algorithm),
        digits = if (entry.digits == 8) 8 else 6,
        period = entry.period.coerceAtLeast(1),
        onDismiss = onDismiss
    )
}

/**
 * 桌面快捷方式「生成密码」直达面板：不落库，采用后由调用方复制到剪贴板并给出反馈。
 */
@Composable
internal fun QuickPasswordGeneratorSheet(
    onDismiss: () -> Unit,
    onUse: (String) -> Unit
) {
    PasswordGeneratorSheet(
        onDismiss = onDismiss,
        onUse = { pw -> onUse(pw) }
    )
}
