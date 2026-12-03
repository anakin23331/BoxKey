package com.boxkey.vault.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.vault.BackupManager
import com.boxkey.vault.vault.CsvFormat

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
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
            Text(subtitle, fontSize = 12.5.sp, color = c.textSecondary, lineHeight = 18.sp)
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
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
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
    busyText: String? = null
) {
    val c = BkTheme.colors
    val fieldColors = settingsFieldColors()
    var pw by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text(title, fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
        text = {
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
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                        Spacer(Modifier.width(8.dp))
                        Text(busyText, fontSize = 12.5.sp, color = c.textSecondary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pw) }, enabled = pw.isNotEmpty() && !busy) {
                Text(confirmText, color = c.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.common_cancel), color = c.textSecondary)
            }
        }
    )
}

/** 开源协议与三方组件致谢面板。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OpenSourceInfoSheet(onDismiss: () -> Unit) {
    val c = BkTheme.colors
    val context = LocalContext.current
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
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        SheetBody(
            title = stringResource(R.string.settings_open_source_title),
            subtitle = stringResource(R.string.settings_oss_sheet_subtitle),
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
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        SheetBody(
            title = stringResource(R.string.settings_local_backups_title),
            subtitle = stringResource(R.string.settings_local_backups_subtitle, localFiles.size)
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
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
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

/** 删除本地备份二次确认。 */
@Composable
internal fun DeleteLocalBackupDialog(name: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val c = BkTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                stringResource(R.string.settings_delete_backup_title),
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
            Text(
                stringResource(R.string.settings_delete_backup_message, name),
                fontSize = 13.sp,
                color = c.textSecondary
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }) {
                Text(
                    stringResource(R.string.common_delete),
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
    val c = BkTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        SheetBody(
            title = stringResource(R.string.settings_browsers_title),
            subtitle = stringResource(R.string.settings_browsers_sheet_subtitle),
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
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
                isError = error != null,
                supportingText = error?.let { err -> ({ Text(err) }) },
                modifier = Modifier.weight(1f)
            )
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
    val formatLabel = csvFormatLabel(parsed.format)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                stringResource(R.string.settings_csv_confirm_title),
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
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
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.settings_csv_importing),
                            fontSize = 12.5.sp,
                            color = c.textSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.confirmCsvImport() }, enabled = !ui.busy && newCount > 0) {
                Text(
                    if (newCount > 0) stringResource(R.string.settings_csv_start_import)
                    else stringResource(R.string.settings_csv_all_exist),
                    color = if (newCount > 0) c.accent else c.textTertiary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !ui.busy) {
                Text(stringResource(R.string.common_cancel), color = c.textSecondary)
            }
        }
    )
}

/** 更改主密码：三个字段各自独立控制明文显隐。 */
@Composable
internal fun ChangeMasterPasswordDialog(vm: SettingsViewModel, onDismiss: () -> Unit) {
    val c = BkTheme.colors
    val fieldColors = settingsFieldColors()
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showOld by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                stringResource(R.string.settings_change_password_title),
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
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
        },
        confirmButton = {
            TextButton(
                onClick = { vm.changeMasterPassword(old, new, confirm) { ok -> if (ok) onDismiss() } },
                enabled = old.isNotEmpty() && new.isNotEmpty() && confirm.isNotEmpty()
            ) {
                Text(
                    stringResource(R.string.common_ok),
                    color = c.accent,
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

/** 导出确认：主密码验证通过后才生成信封并拉起 SAF。 */
@Composable
internal fun ExportBackupDialog(vm: SettingsViewModel) {
    val ui by vm.export.collectAsState()
    PasswordPromptDialog(
        title = stringResource(R.string.settings_export_title),
        message = stringResource(R.string.settings_export_message),
        label = stringResource(R.string.settings_master_password),
        confirmText = stringResource(R.string.settings_export_confirm),
        busy = ui.busy,
        onConfirm = vm::startExport,
        onDismiss = vm::dismissExportDialog,
        error = ui.error,
        busyText = stringResource(R.string.settings_export_busy)
    )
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
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                stringResource(R.string.settings_import_mode_title),
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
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
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy) {
                Text(
                    if (isMerge) stringResource(R.string.settings_import_merge_confirm)
                    else stringResource(R.string.settings_import_overwrite_confirm),
                    color = if (isMerge) c.accent else c.danger,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.common_cancel), color = c.textSecondary)
            }
        }
    )
}

/** 备份服务器配置：令牌等同凭据，禁用输入法联想且不回显已存值。 */
@Composable
internal fun BackupServerConfigDialog(vm: SettingsViewModel, onDismiss: () -> Unit) {
    val c = BkTheme.colors
    val fieldColors = settingsFieldColors()
    val auto by vm.auto.collectAsState()
    // 面板只在 serverDialogOpen 期间组合，remember 初值即「打开面板那一刻」的已存地址
    var url by remember { mutableStateOf(auto.serverUrl) }
    var token by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                stringResource(R.string.settings_server_title),
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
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
                    shape = RoundedCornerShape(12.dp),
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
                    shape = RoundedCornerShape(12.dp),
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
        },
        confirmButton = {
            TextButton(onClick = { vm.saveServer(url, token.ifBlank { null }) }) {
                Text(
                    stringResource(R.string.common_save),
                    color = c.accent,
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
        busyText = stringResource(R.string.settings_backup_now_busy)
    )
}

/** Android 10–12：系统没有一键添加磁贴 API，给出下拉「编辑」拖入的清晰引导。 */
@Composable
internal fun QuickFillTileGuideDialog(onDismiss: () -> Unit) {
    val c = BkTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(
                stringResource(R.string.settings_tile_guide_title),
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
        },
        text = {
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
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    stringResource(R.string.settings_got_it),
                    color = c.accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}
