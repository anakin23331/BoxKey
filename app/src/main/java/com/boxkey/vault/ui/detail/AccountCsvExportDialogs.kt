package com.boxkey.vault.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.R
import com.boxkey.vault.data.AccountSibling
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSearchField
import com.boxkey.vault.ui.theme.BkAdaptiveBottomSheet
import com.boxkey.vault.ui.theme.BkAdaptiveDialog
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.MarathonCheckbox
import com.boxkey.vault.ui.theme.MarathonHatchBar
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.MarathonListItemRow
import com.boxkey.vault.ui.theme.MarathonMicroMatrix
import com.boxkey.vault.ui.theme.MicroMatrixShape
import com.boxkey.vault.ui.theme.MicroMatrixVariant
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.util.PinyinSearch
import com.boxkey.vault.vault.ExportDirectoryManager

/**
 * 同平台多账号批量 CSV 导出选择面板：
 * - 内置实时搜索（支持用户名 / 邮箱 / 标题 / 备注 / 离线拼音）；
 * - 提供「全选」与「取消全选」快捷按钮；
 * - 底部常驻当前 CSV 导出目录选择条与「验证并导出 CSV」主操作按钮。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BatchCsvExportPickerSheet(
    siblings: List<AccountSibling>,
    csvDirUri: String?,
    csvDirValid: Boolean,
    onPickExportDir: () -> Unit,
    onConfirmSelection: (List<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    // 默认全选同平台全部账号，用户可一键「取消全选」或搜索后精细勾选；不以 siblings 作 key，避免后台重组冲掉勾选
    var selectedIds by remember {
        mutableStateOf(siblings.map { it.entry.id }.toSet())
    }

    val filtered = remember(siblings, query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            siblings
        } else {
            siblings.mapNotNull { sibling ->
                val e = sibling.entry
                val score = PinyinSearch.matchScore(
                    trimmed,
                    sibling.chipLabel,
                    e.username,
                    e.email,
                    e.title,
                    e.notes
                )
                if (score > 0) sibling to score else null
            }
                .sortedWith(
                    compareByDescending<Pair<AccountSibling, Int>> { it.second }
                        .thenByDescending { it.first.entry.pinned }
                        .thenByDescending { it.first.entry.lastUsedAt }
                )
                .map { it.first }
        }
    }

    val isMarathon = BkTheme.isMarathon
    val dirLabel = remember(csvDirUri, csvDirValid) {
        if (csvDirValid) ExportDirectoryManager.formatTreeUri(csvDirUri) else null
    }

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = "批量导出同平台账号（CSV）",
        code = "EXPORT // BATCH_CSV",
        subtitle = "已选 ${selectedIds.size} / ${siblings.size} 个账号 · 导出前需验证身份",
        sheetState = sheetState
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
        ) {
            // 经典模式保留原有顶部标题与关闭按钮（Marathon 模式由 BkAdaptiveBottomSheet 合约顶栏承担）
            if (!isMarathon) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "批量导出同平台账号（CSV）",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            color = c.textPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "已选 ${selectedIds.size} / ${siblings.size} 个账号 · 导出前需验证身份",
                            fontSize = 12.sp,
                            color = c.textTertiary
                        )
                    }
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(c.surfaceMuted)
                            .tactileClickable(pressedScale = 0.9f, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭",
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }

            // 实时拼音搜索框
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                BkSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索用户名、邮箱、标题、备注或拼音…"
                )
            }

            // 全选 / 取消全选操作条
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val filteredIds = remember(filtered) { filtered.map { it.entry.id }.toSet() }
                val allVisibleSelected = filteredIds.isNotEmpty() && selectedIds.containsAll(filteredIds)
                if (isMarathon) {
                    MarathonKeycap(
                        label = if (query.isBlank()) "全选" else "全选匹配(${filteredIds.size})",
                        highlighted = !allVisibleSelected,
                        onClick = { selectedIds = selectedIds + filteredIds }
                    )
                    MarathonKeycap(
                        label = "取消全选",
                        highlighted = false,
                        onClick = { selectedIds = emptySet() }
                    )
                } else {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (allVisibleSelected) c.surfaceMuted else c.accentSoft)
                            .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                selectedIds = selectedIds + filteredIds
                            }
                            .padding(horizontal = 11.dp, vertical = 5.5.dp)
                    ) {
                        Text(
                            text = if (query.isBlank()) "全选" else "全选匹配（${filteredIds.size}）",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (allVisibleSelected) c.textTertiary else c.accent
                        )
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(c.surfaceMuted)
                            .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                selectedIds = emptySet()
                            }
                            .padding(horizontal = 11.dp, vertical = 5.5.dp)
                    ) {
                        Text(
                            text = "取消全选",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (selectedIds.isEmpty()) c.textTertiary else c.textPrimary
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (isMarathon) "SEL ${selectedIds.size}/${siblings.size}" else "已选 ${selectedIds.size} 项",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = if (isMarathon) c.monoFamily else null,
                    color = if (isMarathon) c.accent else c.textSecondary
                )
            }

            // 可勾选账号列表
            if (filtered.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "未找到匹配「${query.trim()}」的账号",
                        fontSize = 13.5.sp,
                        color = c.textSecondary
                    )
                    if (isMarathon) {
                        MarathonKeycap(
                            label = "清空搜索",
                            highlighted = true,
                            onClick = { query = "" }
                        )
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.accentSoft)
                                .tactileClickable(pressedScale = 0.94f) { query = "" }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "清空搜索",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(filtered, key = { it.entry.id }) { sibling ->
                        val e = sibling.entry
                        val checked = e.id in selectedIds
                        val subInfo = buildString {
                            val title = e.title.trim()
                            if (title.isNotEmpty() && !title.equals(sibling.chipLabel, ignoreCase = true)) {
                                append(title)
                            }
                            val email = e.email?.trim().orEmpty()
                            if (email.isNotEmpty() &&
                                !email.equals(sibling.chipLabel, ignoreCase = true) &&
                                !email.equals(e.username.trim(), ignoreCase = true)
                            ) {
                                if (isNotEmpty()) append(" · ")
                                append(email)
                            }
                            val notes = e.notes?.trim()?.replace('\n', ' ').orEmpty()
                            if (notes.isNotEmpty()) {
                                if (isNotEmpty()) append(" · ")
                                append(notes)
                            }
                        }

                        if (isMarathon) {
                            MarathonListItemRow(
                                selected = checked,
                                onClick = {
                                    selectedIds = if (checked) selectedIds - e.id else selectedIds + e.id
                                },
                                burstVariant = BurstVariant.RETICLE,
                                modifier = Modifier
                                    .border(
                                        width = 1.dp,
                                        color = if (checked) c.accent.copy(alpha = 0.65f) else c.border
                                    )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    MarathonCheckbox(checked = checked, size = 19.dp)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = sibling.chipLabel,
                                            fontSize = 14.sp,
                                            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                            color = c.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (subInfo.isNotEmpty()) {
                                            Text(
                                                text = subInfo,
                                                fontSize = 11.5.sp,
                                                fontFamily = c.monoFamily,
                                                color = c.textTertiary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (checked) c.accentSoft.copy(alpha = 0.65f) else c.surfaceMuted.copy(alpha = 0.55f))
                                    .border(
                                        width = if (checked) 1.dp else 0.5.dp,
                                        color = if (checked) c.accent.copy(alpha = 0.45f) else c.border,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .tactileClickable(pressedScale = 0.985f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedIds = if (checked) selectedIds - e.id else selectedIds + e.id
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(21.dp)
                                        .clip(CircleShape)
                                        .background(if (checked) c.accent else c.surface)
                                        .border(
                                            width = if (checked) 0.dp else 1.2.dp,
                                            color = if (checked) c.accent else c.borderStrong,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (checked) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = "已选中",
                                            tint = c.onAccent,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = sibling.chipLabel,
                                        fontSize = 14.sp,
                                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (subInfo.isNotEmpty()) {
                                        Text(
                                            text = subInfo,
                                            fontSize = 11.5.sp,
                                            color = c.textTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 底部固定区：CSV 导出目录条 + 确认按钮
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val dirShape = RoundedCornerShape(if (isMarathon) 0.dp else 11.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(dirShape)
                        .background(if (isMarathon) c.background else c.surfaceMuted)
                        .border(if (isMarathon) 1.dp else 0.5.dp, if (isMarathon) c.borderStrong else c.border, dirShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (isMarathon) "CSV_TARGET_DIR" else "CSV 导出目录",
                            fontSize = if (isMarathon) 10.sp else 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = if (isMarathon) c.monoFamily else null,
                            color = if (isMarathon) c.accent else c.textSecondary
                        )
                        Text(
                            text = dirLabel ?: "未指定（导出时手动选择位置）",
                            fontSize = 12.sp,
                            fontFamily = if (isMarathon && dirLabel != null) c.monoFamily else null,
                            color = if (dirLabel != null) c.textPrimary else c.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isMarathon) {
                        MarathonKeycap(
                            label = if (dirLabel != null) "更换目录" else "选择目录",
                            highlighted = true,
                            onClick = onPickExportDir
                        )
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.accentSoft)
                                .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onPickExportDir)
                                .padding(horizontal = 9.dp, vertical = 4.5.dp)
                        ) {
                            Text(
                                text = if (dirLabel != null) "更换目录" else "选择目录",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent
                            )
                        }
                    }
                }

                BkPrimaryButton(
                    text = if (selectedIds.isEmpty()) "请至少选择一个账号" else "验证并导出 CSV（${selectedIds.size}）",
                    enabled = selectedIds.isNotEmpty(),
                    onClick = {
                        // 按列表原有顺序提交，导出文件行序可预期
                        val ordered = siblings.map { it.entry.id }.filter { it in selectedIds }
                        onConfirmSelection(ordered)
                    }
                )
            }
        }
    }
}

/**
 * CSV 明文导出确认与身份鉴权弹窗（生物识别优先，主密码兜底）：
 * - 显式提示明文密码风险；
 * - 内置 CSV 导出目录选择/更换/清除；
 * - 只有完成本机生物识别硬件解密校验或主密码验证后才会写出文件。
 */
@Composable
internal fun CsvExportAuthDialog(
    ui: AccountDetailViewModel.CsvExportUi,
    biometricBound: Boolean,
    csvDirUri: String?,
    onPickExportDir: () -> Unit,
    onClearExportDir: () -> Unit,
    onVerifyBiometric: () -> Unit,
    onSwitchToPassword: () -> Unit,
    onVerifyPassword: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    var pw by remember(ui.authDialogOpen, ui.passwordMode) { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    val dirLabel = remember(csvDirUri, ui.csvDirValid) {
        if (ui.csvDirValid) ExportDirectoryManager.formatTreeUri(csvDirUri) else null
    }
    val useBiometric = biometricBound && !ui.passwordMode
    val count = ui.targetIds.size

    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = if (count > 1) "导出 $count 个账号为 CSV" else "导出当前账号为 CSV",
        code = "EXPORT // CSV_AUTH",
        confirmText = if (useBiometric) "生物识别验证" else "验证并导出",
        onConfirm = if (useBiometric) onVerifyBiometric else ({ onVerifyPassword(pw) }),
        confirmEnabled = if (useBiometric) !ui.busy else (pw.isNotEmpty() && !ui.busy),
        dismissText = "取消",
        dismissEnabled = !ui.busy
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 明文安全提示
            val warnShape = RoundedCornerShape(if (isMarathon) 0.dp else 10.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(warnShape)
                    .background(c.warnSoft)
                    .border(
                        width = if (isMarathon) 1.dp else 0.5.dp,
                        color = c.warn.copy(alpha = if (isMarathon) 0.7f else 0.35f),
                        shape = warnShape
                    )
            ) {
                if (isMarathon) {
                    MarathonHatchBar(color = c.warn.copy(alpha = 0.7f), height = 4.dp)
                }
                Text(
                    text = "安全提醒：CSV 为明文格式，包含所选账号的密码与关联 2FA。请妥善保管导出文件，使用后及时清理。",
                    fontSize = 12.sp,
                    color = c.warn,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                )
            }

            // CSV 导出目录卡片
            val dirCardShape = RoundedCornerShape(if (isMarathon) 0.dp else 11.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(dirCardShape)
                    .background(if (isMarathon) c.background else c.surfaceMuted)
                    .border(
                        width = if (isMarathon) 1.dp else 0.5.dp,
                        color = if (isMarathon) c.borderStrong else c.border,
                        shape = dirCardShape
                    )
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (isMarathon) "EXPORT_DIR" else "导出目录",
                        fontSize = if (isMarathon) 10.5.sp else 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (isMarathon) c.monoFamily else null,
                        color = if (isMarathon) c.accent else c.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    if (dirLabel != null) {
                        if (isMarathon) {
                            MarathonKeycap(
                                label = "重置",
                                highlighted = false,
                                onClick = onClearExportDir
                            )
                        } else {
                            Text(
                                text = "每次手动选",
                                fontSize = 11.5.sp,
                                color = c.textTertiary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .tactileClickable(pressedScale = 0.94f, onClick = onClearExportDir)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    if (isMarathon) {
                        MarathonKeycap(
                            label = if (dirLabel != null) "更换目录" else "选择目录",
                            highlighted = true,
                            onClick = onPickExportDir
                        )
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.accentSoft)
                                .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onPickExportDir)
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (dirLabel != null) "更换目录" else "选择目录",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent
                            )
                        }
                    }
                }
                Text(
                    text = dirLabel ?: "未指定（验证通过后由系统选择保存位置）",
                    fontSize = 12.sp,
                    fontFamily = if (isMarathon && dirLabel != null) c.monoFamily else null,
                    color = if (dirLabel != null) c.textPrimary else c.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (useBiometric) {
                Text(
                    text = "请验证本机生物识别密钥，确认本人操作后立即导出。",
                    fontSize = 12.5.sp,
                    color = c.textSecondary,
                    lineHeight = 18.sp
                )
                if (ui.error != null) {
                    Text(
                        text = ui.error,
                        fontSize = 12.sp,
                        color = c.danger,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (isMarathon) {
                    MarathonKeycap(
                        label = "改用主密码验证",
                        highlighted = false,
                        onClick = onSwitchToPassword
                    )
                } else {
                    Text(
                        text = "改用主密码验证",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .tactileClickable(pressedScale = 0.95f, onClick = onSwitchToPassword)
                            .padding(vertical = 3.dp, horizontal = 2.dp)
                    )
                }
            } else {
                OutlinedTextField(
                    value = pw,
                    onValueChange = { pw = it },
                    label = { Text("主密码") },
                    singleLine = true,
                    shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.borderStrong,
                        errorBorderColor = c.danger
                    ),
                    isError = ui.error != null,
                    supportingText = ui.error?.let { err -> ({ Text(err) }) },
                    visualTransformation = if (revealed) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    trailingIcon = {
                        IconButton(onClick = { revealed = !revealed }) {
                            Icon(
                                painter = painterResource(if (revealed) R.drawable.ic_eye_off else R.drawable.ic_eye),
                                contentDescription = if (revealed) "隐藏密码" else "显示密码",
                                tint = if (revealed) c.accent else c.textTertiary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (ui.busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isMarathon) {
                        MarathonMicroMatrix(
                            variant = MicroMatrixVariant.MICRO_3X3,
                            size = 15.dp,
                            color = c.accent,
                            shape = MicroMatrixShape.SQUARE,
                            speed = 1.2f
                        )
                    } else {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("正在验证并生成 CSV…", fontSize = 12.5.sp, color = c.textSecondary)
                }
            }
        }
    }
}
