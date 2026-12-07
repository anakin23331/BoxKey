package com.boxkey.vault.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.R
import com.boxkey.vault.autofill.BrowserSignatureVerifier
import com.boxkey.vault.data.SettingsStore
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkAdaptiveBottomSheet
import com.boxkey.vault.ui.theme.BkAdaptiveDialog
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.MarathonMicroMatrix
import com.boxkey.vault.ui.theme.MicroMatrixShape
import com.boxkey.vault.ui.theme.MicroMatrixVariant
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.BackupManager
import com.boxkey.vault.vault.CsvFormat
import com.boxkey.vault.vault.ExportDirKind
import com.boxkey.vault.vault.ExportDirectoryManager
import com.boxkey.vault.vault.ExportedFolderFile

/*
 * 设置页的全部模态面板与确认弹窗。
 *
 * 约定：临时输入（密码 / 包名 / 服务器地址）由各弹窗自己 remember，关闭即随组合销毁复位；
 * 业务状态一律从 SettingsViewModel 读取并回写，这里不缓存任何副本。
 * 所有可见文案均来自 `R.string.settings_*` / `R.string.common_*`，随界面语言即时切换。
 */

/** 面板通用容器：统一水平留白、底部安全区与标题区排版。 */
@Composable
private fun SheetBody(
    title: String,
    subtitle: String,
    scrollable: Boolean = false,
    content: @Composable () -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = 20.dp)
            .padding(top = if (isMarathon) 14.dp else 0.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!isMarathon) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
                Text(subtitle, fontSize = 12.5.sp, color = c.textSecondary, lineHeight = 18.sp)
            }
        }
        content()
    }
}

/** 单选面板的一行：文案 + 取值。 */
private data class SheetOption(val title: String, val value: Int)

/** 两个「选一个数值」面板共用的骨架，避免把相同结构写两遍。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionSheet(
    title: String,
    subtitle: String,
    options: List<SheetOption>,
    current: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    code: String = "CFG // OPTION"
) {
    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = title,
        code = code,
        subtitle = subtitle
    ) {
        SheetBody(title, subtitle) {
            BkGroupCard {
                options.forEachIndexed { index, option ->
                    if (index > 0) BkGroupDivider(startIndent = 16.dp)
                    SheetOptionRow(option.title, current == option.value) { onSelect(option.value) }
                }
            }
        }
    }
}

/** 单密码输入弹窗：导出 / 导入校验 / 立即备份三个入口共用同一套骨架与校验反馈。 */
@Composable
private fun PasswordPromptDialog(
    title: String,
    message: String,
    label: String,
    confirmText: String,
    busy: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    error: String? = null,
    busyText: String? = null,
    code: String = "AUTH // VERIFY"
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val fieldColors = settingsFieldColors()
    var pw by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = title,
        code = code,
        confirmText = confirmText,
        onConfirm = { onConfirm(pw) },
        confirmEnabled = pw.isNotEmpty() && !busy,
        dismissText = stringResource(R.string.common_cancel),
        dismissEnabled = !busy
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(message, fontSize = 13.sp, color = c.textSecondary)
            SecretField(
                value = pw,
                onValueChange = { pw = it },
                label = label,
                colors = fieldColors,
                revealed = revealed,
                onToggleReveal = { revealed = !revealed },
                isError = error != null,
                supportingText = error?.let { err -> ({ Text(err) }) }
            )
            if (busy && busyText != null) {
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
                    Text(busyText, fontSize = 12.5.sp, color = c.textSecondary)
                }
            }
        }
    }
}

/** 开源协议与三方组件致谢面板。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OpenSourceInfoSheet(onDismiss: () -> Unit) {
    val c = BkTheme.colors
    val context = LocalContext.current
    val sheetTitle = stringResource(R.string.settings_open_source_title)
    val sheetSubtitle = stringResource(R.string.settings_oss_sheet_subtitle)
    // 组件名是品牌专有名词，保持原文；描述逐条本地化。
    val credits = remember(context) {
        listOf(
            "SQLCipher for Android" to context.getString(R.string.settings_oss_sqlcipher_desc),
            "AndroidX Jetpack" to context.getString(R.string.settings_oss_androidx_desc),
            "ZXing Core" to context.getString(R.string.settings_oss_zxing_desc),
            "OkHttp" to context.getString(R.string.settings_oss_okhttp_desc),
            "Inter & JetBrains Mono" to context.getString(R.string.settings_oss_fonts_desc)
        )
    }
    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = sheetTitle,
        code = "SYS // OPEN_SOURCE",
        subtitle = sheetSubtitle
    ) {
        SheetBody(
            title = sheetTitle,
            subtitle = sheetSubtitle,
            scrollable = true
        ) {
            BkGroupCard {
                credits.forEachIndexed { index, (name, desc) ->
                    if (index > 0) BkGroupDivider(startIndent = 16.dp)
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                        Text(desc, fontSize = 12.sp, color = c.textSecondary)
                    }
                }
            }
            Text(
                stringResource(R.string.settings_oss_footer),
                fontSize = 11.5.sp,
                color = c.textTertiary
            )
        }
    }
}

/** 重锁超时：0 秒等价于永不重锁，面板里必须显式标注不推荐。 */
@Composable
internal fun RelockTimeoutSheet(current: Int, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    OptionSheet(
        title = stringResource(R.string.settings_relock_title),
        subtitle = stringResource(R.string.settings_relock_sheet_subtitle),
        options = SettingsStore.OPTIONS.map { sec ->
            SheetOption(
                if (sec == 0) {
                    context.getString(R.string.settings_relock_never)
                } else {
                    relockLabel(context, sec)
                },
                sec
            )
        },
        current = current,
        onSelect = onSelect,
        onDismiss = onDismiss
    )
}

/** 剪贴板自动清空。 */
@Composable
internal fun ClipboardClearSheet(current: Int, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    OptionSheet(
        title = stringResource(R.string.settings_clipboard_title),
        subtitle = stringResource(R.string.settings_clipboard_sheet_subtitle),
        options = SettingsStore.CLIPBOARD_CLEAR_OPTIONS.map { sec ->
            val text = when (sec) {
                0 -> context.getString(R.string.settings_clipboard_off)
                30 -> context.getString(R.string.settings_clipboard_30s)
                60 -> context.getString(R.string.settings_clipboard_1m)
                else -> context.getString(R.string.settings_clipboard_n_sec, sec)
            }
            SheetOption(text, sec)
        },
        current = current,
        onSelect = onSelect,
        onDismiss = onDismiss
    )
}

/** 本地自动备份管理：查看 / 直接恢复 / 删除。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalBackupHistorySheet(
    localFiles: List<SettingsViewModel.LocalBackupItem>,
    onRestore: (String) -> Unit,
    onDeleteRequest: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val context = LocalContext.current
    val sheetTitle = stringResource(R.string.settings_local_backups_title)
    val sheetSubtitle = stringResource(R.string.settings_local_backups_subtitle, localFiles.size)
    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = sheetTitle,
        code = "VAULT // SNAPSHOTS",
        subtitle = sheetSubtitle
    ) {
        SheetBody(
            title = sheetTitle,
            subtitle = sheetSubtitle
        ) {
            if (localFiles.isEmpty()) {
                Text(
                    stringResource(R.string.settings_local_backups_empty),
                    fontSize = 13.sp,
                    color = c.textTertiary,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                BkGroupCard {
                    localFiles.forEachIndexed { index, item ->
                        if (index > 0) BkGroupDivider(startIndent = 14.dp)
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = if (isMarathon) 12.dp else 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isMarathon) 6.dp else 0.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.name,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    "${fmtTime(context, item.modifiedAt)} · ${formatSize(item.sizeBytes)}",
                                    fontSize = 12.sp,
                                    color = c.textSecondary
                                )
                            }
                            if (isMarathon) {
                                MarathonKeycap(
                                    label = stringResource(R.string.common_restore),
                                    highlighted = true,
                                    onClick = { onRestore(item.name) }
                                )
                                MarathonKeycap(
                                    label = stringResource(R.string.common_delete),
                                    highlighted = false,
                                    accentColor = c.danger,
                                    onClick = { onDeleteRequest(item.name) }
                                )
                            } else {
                                TextButton(onClick = { onRestore(item.name) }) {
                                    Text(
                                        stringResource(R.string.common_restore),
                                        color = c.accent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                TextButton(onClick = { onDeleteRequest(item.name) }) {
                                    Text(
                                        stringResource(R.string.common_delete),
                                        color = c.danger,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 删除本地备份二次确认。 */
@Composable
internal fun DeleteLocalBackupDialog(name: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val c = BkTheme.colors
    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_delete_backup_title),
        code = "VAULT // PURGE_BAK",
        danger = true,
        confirmText = stringResource(R.string.common_delete),
        onConfirm = { onConfirm(name) },
        dismissText = stringResource(R.string.common_cancel)
    ) {
        Text(
            stringResource(R.string.settings_delete_backup_message, name),
            fontSize = 13.sp,
            color = c.textSecondary,
            lineHeight = 19.sp
        )
    }
}

/**
 * 受信任浏览器面板：区块 A 为自动填充诊断，区块 B 为自定义包名的增删。
 *
 * 包名输入与错误提示都留在本面板内部（关闭即丢弃），避免污染设置页的状态槽；
 * 添加失败的错误文本由 [onAdd] 同步返回，输入框原地标红。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrustedBrowsersSheet(
    autofillEnabled: Boolean,
    builtInBrowserCount: Int,
    customBrowsers: Set<String>,
    customBrowserCertPins: Map<String, String>,
    pinnedBrowserCount: Int,
    onAdd: (String) -> String?,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetTitle = stringResource(R.string.settings_browsers_title)
    val sheetSubtitle = stringResource(R.string.settings_browsers_sheet_subtitle)
    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = sheetTitle,
        code = "AUTOFILL // TRUST",
        subtitle = sheetSubtitle
    ) {
        SheetBody(
            title = sheetTitle,
            subtitle = sheetSubtitle,
            scrollable = true
        ) {
            AutofillDiagnostics(autofillEnabled, builtInBrowserCount, pinnedBrowserCount)
            CustomBrowserEditor(customBrowsers, customBrowserCertPins, onAdd, onRemove)
        }
    }
}

/** 区块 A：系统服务 / 内联建议 / 内置表 / 官方签名钉扎四行诊断。 */
@Composable
private fun AutofillDiagnostics(
    autofillEnabled: Boolean,
    builtInBrowserCount: Int,
    pinnedBrowserCount: Int
) {
    val inlineSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BkSectionLabel(stringResource(R.string.settings_diagnostics_label))
        BkGroupCard {
            DiagnosticRow(title = stringResource(R.string.settings_diag_service_title)) {
                BkPill(
                    if (autofillEnabled) stringResource(R.string.settings_status_enabled)
                    else stringResource(R.string.settings_status_disabled),
                    if (autofillEnabled) PillStyle.OK else PillStyle.WARN
                )
            }
            BkGroupDivider(startIndent = 16.dp)
            DiagnosticRow(title = stringResource(R.string.settings_diag_inline_title)) {
                BkPill(
                    if (inlineSupported) stringResource(R.string.settings_status_supported)
                    else stringResource(R.string.settings_status_needs_android11),
                    if (inlineSupported) PillStyle.OK else PillStyle.MUT
                )
            }
            BkGroupDivider(startIndent = 16.dp)
            DiagnosticRow(
                title = stringResource(R.string.settings_diag_builtin_title),
                note = stringResource(R.string.settings_diag_builtin_note)
            ) {
                BkPill(
                    stringResource(R.string.settings_count_browsers, builtInBrowserCount),
                    PillStyle.BRAND,
                    withDot = false
                )
            }
            BkGroupDivider(startIndent = 16.dp)
            DiagnosticRow(
                title = stringResource(R.string.settings_diag_pinning_title),
                note = stringResource(R.string.settings_diag_pinning_note)
            ) {
                BkPill(
                    stringResource(R.string.settings_count_browsers, pinnedBrowserCount),
                    PillStyle.OK,
                    withDot = false
                )
            }
        }
    }
}

/** 区块 B：自定义受信任浏览器的增删，逐条显示是否已锁定唯一签名。 */
@Composable
private fun CustomBrowserEditor(
    customBrowsers: Set<String>,
    customBrowserCertPins: Map<String, String>,
    onAdd: (String) -> String?,
    onRemove: (String) -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val fieldColors = settingsFieldColors()
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BkSectionLabel(stringResource(R.string.settings_custom_browsers_label))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    if (error != null) error = null
                },
                placeholder = { Text(stringResource(R.string.settings_custom_browser_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                colors = fieldColors,
                isError = error != null,
                supportingText = error?.let { err -> ({ Text(err) }) },
                modifier = Modifier.weight(1f)
            )
            if (isMarathon) {
                Box(Modifier.padding(top = 10.dp)) {
                    MarathonKeycap(
                        label = stringResource(R.string.common_add),
                        highlighted = input.isNotBlank(),
                        onClick = {
                            if (input.isNotBlank()) {
                                val err = onAdd(input)
                                error = err
                                if (err == null) input = ""
                            }
                        }
                    )
                }
            } else {
                TextButton(
                    onClick = {
                        val err = onAdd(input)
                        error = err
                        if (err == null) input = ""
                    },
                    enabled = input.isNotBlank(),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Text(
                        stringResource(R.string.common_add),
                        color = if (input.isNotBlank()) c.accent else c.textTertiary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        // 自定义包名等于把该进程当作浏览器进程，滥用会让钓鱼 App 内嵌 WebView 骗取直出填充
        Text(
            stringResource(R.string.settings_custom_browser_warning),
            fontSize = 11.5.sp,
            color = c.warn,
            lineHeight = 16.5.sp,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        if (customBrowsers.isEmpty()) {
            Text(
                stringResource(R.string.settings_custom_browsers_empty),
                fontSize = 12.sp,
                color = c.textTertiary,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        } else {
            BkGroupCard {
                customBrowsers.sorted().forEachIndexed { index, pkg ->
                    if (index > 0) BkGroupDivider(startIndent = 14.dp)
                    CustomBrowserRow(pkg, customBrowserCertPins[pkg], onRemove)
                }
            }
        }
    }
}

/** 单个自定义浏览器条目：包名 + 签名钉扎状态 + 移除按钮。 */
@Composable
private fun CustomBrowserRow(pkg: String, pin: String?, onRemove: (String) -> Unit) {
    val c = BkTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                pkg,
                fontSize = 12.5.sp,
                fontFamily = FontFamily.Monospace,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            // TOFU 指纹存在即代表已锁定唯一签名；缺失说明该 APK 是多签名
            if (pin != null) {
                Text(
                    stringResource(
                        R.string.settings_browser_pinned,
                        BrowserSignatureVerifier.shortFingerprint(pin)
                    ),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = c.ok,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    stringResource(R.string.settings_browser_unpinned),
                    fontSize = 11.sp,
                    color = c.warn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        TextButton(onClick = { onRemove(pkg) }) {
            Text(
                stringResource(R.string.settings_remove),
                color = c.danger,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/** CSV 来源名称：Chrome / Edge、Bitwarden 为品牌名，通用表格随语言切换。 */
@Composable
private fun csvFormatLabel(format: CsvFormat): String = when (format) {
    CsvFormat.CHROME_EDGE -> stringResource(R.string.settings_csv_format_chrome)
    CsvFormat.BITWARDEN -> stringResource(R.string.settings_csv_format_bitwarden)
    CsvFormat.GENERIC -> stringResource(R.string.settings_csv_format_generic)
}

/** CSV 导入确认：离线解析结果 + 分组 / 2FA 两个开关。 */
@Composable
internal fun CsvImportConfirmDialog(vm: SettingsViewModel, onDismiss: () -> Unit) {
    val c = BkTheme.colors
    val ui by vm.csvImport.collectAsState()
    val parsed = ui.result ?: return
    val newCount = (parsed.rows.size - ui.duplicateCount).coerceAtLeast(0)
    // 分句在 @Composable 作用域取文案，再拼装成整段，避免在非 Composable 上下文里取资源
    val summaryBase = stringResource(
        R.string.settings_csv_summary,
        parsed.rows.size,
        newCount
    )
    val duplicatesSuffix = if (ui.duplicateCount > 0) {
        stringResource(R.string.settings_csv_summary_dupes, ui.duplicateCount)
    } else {
        ""
    }
    val skippedSuffix = if (parsed.skippedNonLogin > 0) {
        stringResource(R.string.settings_csv_summary_skipped, parsed.skippedNonLogin)
    } else {
        ""
    }
    val isMarathon = BkTheme.isMarathon
    val formatLabel = csvFormatLabel(parsed.format)
    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_csv_confirm_title),
        code = "IMPORT // CSV",
        confirmText = if (newCount > 0) stringResource(R.string.settings_csv_start_import)
            else stringResource(R.string.settings_csv_all_exist),
        onConfirm = { vm.confirmCsvImport() },
        confirmEnabled = !ui.busy && newCount > 0,
        dismissText = stringResource(R.string.common_cancel),
        dismissEnabled = !ui.busy
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BkPill(
                stringResource(R.string.settings_csv_format, formatLabel),
                PillStyle.BRAND,
                withDot = false
            )
            Text(
                summaryBase + duplicatesSuffix + skippedSuffix,
                fontSize = 13.sp,
                color = c.textSecondary,
                lineHeight = 18.sp
            )
            if (ui.folderCount > 0) {
                CsvToggleRow(
                    stringResource(R.string.settings_csv_groups_toggle, ui.folderCount),
                    ui.createGroups,
                    vm::setCsvCreateGroups
                )
            }
            if (ui.totpCount > 0) {
                CsvToggleRow(
                    stringResource(R.string.settings_csv_totp_toggle, ui.totpCount),
                    ui.importTotps,
                    vm::setCsvImportTotps
                )
            }
            ui.error?.let { err -> Text(err, fontSize = 12.5.sp, color = c.danger) }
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
                    Text(
                        stringResource(R.string.settings_csv_importing),
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                }
            }
        }
    }
}

/** 更改主密码：三个字段各自独立控制明文显隐。 */
@Composable
internal fun ChangeMasterPasswordDialog(vm: SettingsViewModel, onDismiss: () -> Unit) {
    val fieldColors = settingsFieldColors()
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showOld by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_change_password_title),
        code = "AUTH // ROTATE_KEY",
        confirmText = stringResource(R.string.common_ok),
        onConfirm = { vm.changeMasterPassword(old, new, confirm) { ok -> if (ok) onDismiss() } },
        confirmEnabled = old.isNotEmpty() && new.isNotEmpty() && confirm.isNotEmpty(),
        dismissText = stringResource(R.string.common_cancel)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SecretField(
                old,
                { old = it },
                stringResource(R.string.settings_current_password),
                fieldColors,
                showOld,
                onToggleReveal = { showOld = !showOld }
            )
            SecretField(
                new,
                { new = it },
                stringResource(R.string.settings_new_password_hint),
                fieldColors,
                showNew,
                onToggleReveal = { showNew = !showNew }
            )
            SecretField(
                confirm,
                { confirm = it },
                stringResource(R.string.settings_confirm_new_password),
                fieldColors,
                showConfirm,
                onToggleReveal = { showConfirm = !showConfirm }
            )
        }
    }
}

/** 导出确认：支持现场选择/更改备份导出目录；主密码验证通过后直接写入所选目录或拉起 SAF。 */
@Composable
internal fun ExportBackupDialog(
    vm: SettingsViewModel,
    onPickExportDir: () -> Unit,
    onClearExportDir: () -> Unit
) {
    val ui by vm.export.collectAsState()
    val backupDirUri by vm.backupExportDirUri.collectAsState()
    val foldersUi by vm.exportFolders.collectAsState()
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val fieldColors = settingsFieldColors()
    val internalLabel = stringResource(R.string.settings_folder_internal_storage)
    val dirLabel = remember(backupDirUri, foldersUi.backupDirValid, internalLabel) {
        if (foldersUi.backupDirValid) {
            ExportDirectoryManager.formatTreeUri(backupDirUri, internalLabel)
        } else null
    }
    var pw by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }

    BkAdaptiveDialog(
        onDismissRequest = vm::dismissExportDialog,
        title = stringResource(R.string.settings_export_title),
        code = "EXPORT // VAULT_BAK",
        confirmText = stringResource(R.string.settings_export_confirm),
        onConfirm = { vm.startExport(pw) },
        confirmEnabled = pw.isNotEmpty() && !ui.busy,
        dismissText = stringResource(R.string.common_cancel),
        dismissEnabled = !ui.busy
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.settings_export_message),
                fontSize = 13.sp,
                color = c.textSecondary
            )
            // 导出目录选择卡片：可在导出前随时指定或切换加密备份保存文件夹
            val dirShape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(dirShape)
                    .background(if (isMarathon) c.background else c.surfaceMuted)
                    .border(if (isMarathon) 1.dp else 0.5.dp, if (isMarathon) c.borderStrong else c.border, dirShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.settings_export_dir_label),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isMarathon) c.accent else c.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    if (dirLabel != null) {
                        if (isMarathon) {
                            MarathonKeycap(
                                label = stringResource(R.string.settings_folder_clear_dir),
                                highlighted = false,
                                onClick = onClearExportDir
                            )
                        } else {
                            Text(
                                stringResource(R.string.settings_folder_clear_dir),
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
                            label = stringResource(
                                if (dirLabel != null) R.string.settings_folder_change_dir
                                else R.string.settings_folder_choose_dir
                            ),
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
                                stringResource(
                                    if (dirLabel != null) R.string.settings_folder_change_dir
                                    else R.string.settings_folder_choose_dir
                                ),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent
                            )
                        }
                    }
                }
                Text(
                    text = dirLabel ?: stringResource(R.string.settings_export_dir_unset_hint),
                    fontSize = 12.sp,
                    fontFamily = if (isMarathon && dirLabel != null) c.monoFamily else null,
                    color = if (dirLabel != null) c.textPrimary else c.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SecretField(
                value = pw,
                onValueChange = { pw = it },
                label = stringResource(R.string.settings_master_password),
                colors = fieldColors,
                revealed = revealed,
                onToggleReveal = { revealed = !revealed },
                isError = ui.error != null,
                supportingText = ui.error?.let { err -> ({ Text(err) }) }
            )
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
                    Text(
                        stringResource(R.string.settings_export_busy),
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                }
            }
        }
    }
}

/**
 * 导出文件夹浏览与文件识别面板（分别用于 `.boxkey` 加密备份目录与 `.csv` 账号目录）：
 * - 顶部支持更换目录、打开系统文件管理器、刷新扫描与清除默认目录；
 * - 列表仅展示经 [ExportFileRecognition] 识别的对应 `.boxkey` / `.csv` 文件，支持一键导入 / 分享 / 删除。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ExportFolderBrowserSheet(
    kind: ExportDirKind,
    dirUri: String?,
    permissionValid: Boolean,
    loading: Boolean,
    files: List<ExportedFolderFile>,
    onChooseDir: () -> Unit,
    onClearDir: () -> Unit,
    onOpenSystemManager: () -> Unit,
    onRefresh: () -> Unit,
    onImportFile: (ExportedFolderFile) -> Unit,
    onShareFile: (ExportedFolderFile) -> Unit,
    onDeleteRequest: (ExportedFolderFile) -> Unit,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val internalLabel = stringResource(R.string.settings_folder_internal_storage)
    val folderPath = remember(dirUri, internalLabel) {
        ExportDirectoryManager.formatTreeUri(dirUri, internalLabel)
    }
    val title = stringResource(
        if (kind == ExportDirKind.BACKUP) R.string.settings_folder_backup_sheet_title
        else R.string.settings_folder_csv_sheet_title
    )
    val subtitle = when {
        folderPath == null -> stringResource(R.string.settings_folder_sheet_unset_desc)
        !permissionValid -> stringResource(R.string.settings_folder_perm_expired)
        else -> stringResource(R.string.settings_folder_sheet_path_desc, folderPath)
    }

    val isMarathon = BkTheme.isMarathon

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = title,
        code = if (kind == ExportDirKind.BACKUP) "EXPORT // BACKUP_DIR" else "EXPORT // CSV_DIR",
        subtitle = subtitle,
        sheetState = sheetState
    ) {
        SheetBody(title = title, subtitle = subtitle, scrollable = true) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FolderActionChip(
                    text = stringResource(
                        if (folderPath != null && permissionValid) R.string.settings_folder_change_dir
                        else R.string.settings_folder_choose_dir
                    ),
                    primary = true,
                    onClick = onChooseDir
                )
                FolderActionChip(
                    text = stringResource(R.string.settings_folder_open_system),
                    primary = false,
                    onClick = onOpenSystemManager
                )
                if (folderPath != null && permissionValid) {
                    FolderActionChip(
                        text = stringResource(R.string.settings_folder_refresh),
                        primary = false,
                        onClick = onRefresh
                    )
                    FolderActionChip(
                        text = stringResource(R.string.settings_folder_clear_dir),
                        primary = false,
                        onClick = onClearDir
                    )
                }
            }

            when {
                loading -> {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isMarathon) {
                            MarathonMicroMatrix(
                                variant = MicroMatrixVariant.MICRO_3X3,
                                size = 16.dp,
                                color = c.accent,
                                shape = MicroMatrixShape.SQUARE,
                                speed = 1.2f
                            )
                        } else {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.accent)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.common_loading),
                            fontSize = 13.sp,
                            color = c.textSecondary
                        )
                    }
                }

                folderPath == null || !permissionValid -> {
                    val noticeShape = RoundedCornerShape(if (isMarathon) 0.dp else 14.dp)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(noticeShape)
                            .background(if (isMarathon) c.background else c.surfaceMuted)
                            .border(if (isMarathon) 1.dp else 0.5.dp, if (isMarathon) c.borderStrong else c.border, noticeShape)
                            .padding(14.dp)
                    ) {
                        Text(
                            text = if (folderPath == null) {
                                stringResource(R.string.settings_folder_sheet_unset_desc)
                            } else {
                                stringResource(R.string.settings_folder_perm_expired)
                            },
                            fontSize = 12.5.sp,
                            color = if (folderPath == null) c.textSecondary else c.warn,
                            lineHeight = 18.sp
                        )
                    }
                }

                files.isEmpty() -> {
                    Text(
                        text = stringResource(
                            if (kind == ExportDirKind.BACKUP) R.string.settings_folder_empty_backup
                            else R.string.settings_folder_empty_csv
                        ),
                        fontSize = 13.sp,
                        color = c.textTertiary,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }

                else -> {
                    BkGroupCard {
                        files.forEachIndexed { index, file ->
                            if (index > 0) BkGroupDivider(startIndent = 14.dp)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    BkPill(
                                        text = if (file.kind == ExportDirKind.BACKUP) ".boxkey" else ".csv",
                                        style = if (file.kind == ExportDirKind.BACKUP) PillStyle.BRAND else PillStyle.OK,
                                        withDot = false
                                    )
                                    Text(
                                        text = file.displayName,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${fmtTime(context, file.lastModified)} · ${formatSize(file.sizeBytes)}",
                                        fontSize = 12.sp,
                                        color = c.textSecondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_folder_import_action),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .tactileClickable(pressedScale = 0.92f, haptic = true) {
                                                onImportFile(file)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_folder_share_action),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.textSecondary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .tactileClickable(pressedScale = 0.92f) {
                                                onShareFile(file)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.common_delete),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.danger,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .tactileClickable(pressedScale = 0.92f) {
                                                onDeleteRequest(file)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderActionChip(
    text: String,
    primary: Boolean,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    if (BkTheme.isMarathon) {
        MarathonKeycap(
            label = text,
            highlighted = primary,
            onClick = onClick
        )
        return
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (primary) c.accentSoft else c.surfaceMuted)
            .border(
                width = 0.5.dp,
                color = if (primary) c.accent.copy(alpha = 0.3f) else c.border,
                shape = RoundedCornerShape(10.dp)
            )
            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = text,
            fontSize = 12.5.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            color = if (primary) c.accent else c.textPrimary
        )
    }
}

/** 删除导出文件夹中某个 `.boxkey` / `.csv` 文件的二次确认弹窗。 */
@Composable
internal fun DeleteExportedFileDialog(
    file: ExportedFolderFile,
    onConfirm: (ExportedFolderFile) -> Unit,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_folder_delete_title),
        code = "EXPORT // PURGE_FILE",
        danger = true,
        confirmText = stringResource(R.string.common_delete),
        onConfirm = { onConfirm(file) },
        dismissText = stringResource(R.string.common_cancel)
    ) {
        Text(
            stringResource(R.string.settings_folder_delete_message, file.displayName),
            fontSize = 13.sp,
            color = c.textSecondary,
            lineHeight = 19.sp
        )
    }
}

/**
 * 导入流程的两个弹窗：未校验时先问备份主密码，校验通过后进入模式确认。
 * 两者互斥（`verified` 非空即不再显示密码框），因此可以安全地合并在一个入口。
 */
@Composable
internal fun ImportBackupDialogs(vm: SettingsViewModel) {
    val ui by vm.import.collectAsState()
    // 先落到局部非空值，避免在 when 分支里依赖跨模块属性的智能转换
    val verified = ui.verified
    val pickedJson = ui.pickedJson
    when {
        pickedJson != null && verified == null -> PasswordPromptDialog(
            title = stringResource(R.string.settings_import_dialog_title),
            message = stringResource(R.string.settings_import_password_message),
            label = stringResource(R.string.settings_backup_password_label),
            confirmText = stringResource(R.string.settings_import_verify_confirm),
            busy = ui.busy,
            onConfirm = vm::tryImport,
            onDismiss = vm::dismissImport,
            error = ui.error
        )

        verified != null -> {
            val summary = verified.first
            ImportModeDialog(
                summary.accounts,
                summary.aiConfigs,
                summary.prompts,
                summary.totps,
                ui.mode,
                ui.busy,
                vm::setImportMode,
                vm::confirmImport,
                vm::dismissImport
            )
        }
    }
}

/** 导入二次确认（合并 / 覆盖双模式）。 */
@Composable
private fun ImportModeDialog(
    accounts: Int,
    aiConfigs: Int,
    prompts: Int,
    totps: Int,
    mode: BackupManager.ImportMode,
    busy: Boolean,
    onSetMode: (BackupManager.ImportMode) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    val isMerge = mode == BackupManager.ImportMode.MERGE
    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_import_mode_title),
        code = "IMPORT // MODE",
        danger = !isMerge,
        confirmText = if (isMerge) stringResource(R.string.settings_import_merge_confirm)
            else stringResource(R.string.settings_import_overwrite_confirm),
        onConfirm = onConfirm,
        confirmEnabled = !busy,
        dismissText = stringResource(R.string.common_cancel),
        dismissEnabled = !busy
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(
                    R.string.settings_import_mode_summary,
                    accounts,
                    aiConfigs,
                    prompts,
                    totps
                ),
                fontSize = 13.sp,
                color = c.textSecondary
            )
            ImportModeOption(
                selected = isMerge,
                title = stringResource(R.string.settings_import_merge_title),
                subtitle = stringResource(R.string.settings_import_merge_subtitle),
                accent = c.accent,
                onClick = { onSetMode(BackupManager.ImportMode.MERGE) }
            )
            ImportModeOption(
                selected = mode == BackupManager.ImportMode.OVERWRITE,
                title = stringResource(R.string.settings_import_overwrite_title),
                subtitle = stringResource(R.string.settings_import_overwrite_subtitle),
                accent = c.danger,
                onClick = { onSetMode(BackupManager.ImportMode.OVERWRITE) }
            )
        }
    }
}

/** 备份服务器配置：令牌等同凭据，禁用输入法联想且不回显已存值。 */
@Composable
internal fun BackupServerConfigDialog(vm: SettingsViewModel, onDismiss: () -> Unit) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val fieldColors = settingsFieldColors()
    val auto by vm.auto.collectAsState()
    // 面板只在 serverDialogOpen 期间组合，remember 初值即「打开面板那一刻」的已存地址
    var url by remember { mutableStateOf(auto.serverUrl) }
    var token by remember { mutableStateOf("") }
    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_server_title),
        code = "BACKUP // SERVER",
        confirmText = stringResource(R.string.common_save),
        onConfirm = { vm.saveServer(url, token.ifBlank { null }) },
        dismissText = stringResource(R.string.common_cancel)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.settings_server_message),
                fontSize = 12.5.sp,
                color = c.textSecondary
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.settings_server_url_label)) },
                placeholder = { Text("https://example.com/boxkey/upload") },
                singleLine = true,
                shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text(stringResource(R.string.settings_server_token_label)) },
                placeholder = {
                    Text(
                        if (auto.hasToken) {
                            stringResource(R.string.settings_server_token_keep)
                        } else {
                            stringResource(R.string.settings_server_token_hint)
                        }
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                colors = fieldColors,
                visualTransformation = PasswordVisualTransformation(),
                // 令牌等同凭据：禁用输入法联想 / 自动纠错 / 学习
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** 立即备份并上传：未配置服务器时明确告知本次只做本地备份。 */
@Composable
internal fun ManualBackupPasswordDialog(vm: SettingsViewModel) {
    val auto by vm.auto.collectAsState()
    PasswordPromptDialog(
        title = stringResource(R.string.settings_backup_now_title),
        message = if (auto.serverUrl.isNotBlank() && auto.hasToken) {
            stringResource(R.string.settings_backup_now_message)
        } else {
            stringResource(R.string.settings_backup_now_message_local)
        },
        label = stringResource(R.string.settings_master_password),
        confirmText = stringResource(R.string.settings_backup_now_confirm),
        busy = auto.busy,
        onConfirm = { pw -> vm.backupNow(pw) {} },
        onDismiss = vm::dismissBackupPasswordDialog,
        busyText = stringResource(R.string.settings_backup_now_busy),
        code = "BACKUP // MANUAL"
    )
}

/** Android 10–12：系统没有一键添加磁贴 API，给出下拉「编辑」拖入的清晰引导。 */
@Composable
internal fun QuickFillTileGuideDialog(onDismiss: () -> Unit) {
    val c = BkTheme.colors
    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_tile_guide_title),
        code = "AUTOFILL // TILE_GUIDE",
        confirmText = stringResource(R.string.settings_got_it),
        onConfirm = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.settings_tile_guide_intro),
                fontSize = 13.sp,
                color = c.textSecondary,
                lineHeight = 19.sp
            )
            Text(
                stringResource(R.string.settings_tile_guide_steps),
                fontSize = 13.sp,
                color = c.textPrimary,
                lineHeight = 21.sp
            )
            Text(
                stringResource(R.string.settings_tile_guide_footer),
                fontSize = 12.sp,
                color = c.textTertiary,
                lineHeight = 18.sp
            )
        }
    }
}
