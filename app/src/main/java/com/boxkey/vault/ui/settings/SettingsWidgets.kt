package com.boxkey.vault.ui.settings

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.quickfill.QuickFillTileService
import com.boxkey.vault.data.MarathonTheme
import com.boxkey.vault.ui.components.BkSwitch
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.MarathonCheckbox
import com.boxkey.vault.ui.theme.MarathonListItemRow
import com.boxkey.vault.ui.theme.MarathonReticlePlus
import com.boxkey.vault.ui.theme.marathonClickBurst
import com.boxkey.vault.ui.theme.marathonPaletteOf
import com.boxkey.vault.ui.theme.rememberMarathonBurstState
import com.boxkey.vault.ui.theme.tactileClickable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * 设置页的可复用行 / 字段原语。
 *
 * 全部为 `internal`：只服务同包内的 SettingsScreen 与 SettingsDialogs，
 * 不对外暴露 API，避免其它页面误用这套强绑定设置语义的组件。
 *
 * 文案全部走 `R.string.settings_*`：需要 Context 的 helper 直接接收 [Context]，
 * 与之等价的 `@Composable` 重载供组合内使用，两套入口共用同一份取值逻辑。
 */

/** 重锁超时当前值的紧凑展示（Pill 用）；文本随界面语言本地化。 */
internal fun relockLabel(context: Context, sec: Int): String = when (sec) {
    0 -> context.getString(R.string.settings_relock_never_short)
    30 -> context.getString(R.string.settings_duration_30s)
    60 -> context.getString(R.string.settings_duration_1m)
    120 -> context.getString(R.string.settings_duration_2m)
    300 -> context.getString(R.string.settings_duration_5m)
    else -> context.getString(R.string.settings_duration_n_sec, sec)
}

/** 组合内等价入口，省去调用点重复取 [LocalContext]。 */
@Composable
internal fun relockLabel(sec: Int): String = relockLabel(LocalContext.current, sec)

/** 剪贴板自动清空当前值的紧凑展示（Pill 用）；文本随界面语言本地化。 */
internal fun clipboardLabel(context: Context, sec: Int): String = when (sec) {
    0 -> context.getString(R.string.settings_status_off)
    30 -> context.getString(R.string.settings_duration_30s)
    60 -> context.getString(R.string.settings_duration_1m)
    else -> context.getString(R.string.settings_duration_n_sec, sec)
}

/** 组合内等价入口。 */
@Composable
internal fun clipboardLabel(sec: Int): String = clipboardLabel(LocalContext.current, sec)

/** Android 13+ 的 POST_NOTIFICATIONS 是否已授予；更低版本无此运行时权限，视为已授予。 */
internal fun hasPostNotificationsPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

/** 时间戳 → 「yyyy-MM-dd HH:mm」；空值 / 非正值统一显示本地化的「从未」。 */
internal fun fmtTime(context: Context, at: Long?): String =
    at?.takeIf { it > 0 }?.let {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(it))
    } ?: context.getString(R.string.settings_never)

/** 自动备份状态的两行摘要（上次成功 + 本地份数，可附带最近一次错误）。 */
internal fun statusText(context: Context, auto: SettingsViewModel.AutoBackupUi): String {
    val base = context.getString(
        R.string.settings_status_text,
        fmtTime(context, auto.lastSuccessAt),
        auto.localCount
    )
    val err = auto.lastError
    return if (err.isNullOrBlank()) base else context.getString(
        R.string.settings_status_text_error,
        base,
        err
    )
}

/** 字节数 → 便于阅读的大小（KB 取整，与备份完成提示口径一致）。 */
internal fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

/** 设置页统一输入框配色（焦点强调 / 常规描边 / 错误描边）。 */
@Composable
internal fun settingsFieldColors(): TextFieldColors {
    val c = BkTheme.colors
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.borderStrong,
        errorBorderColor = c.danger
    )
}

/** 统一的机密输入框：默认掩码，右侧眼睛切换明文，降低长主密码输错概率。 */
@Composable
internal fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    colors: TextFieldColors,
    revealed: Boolean,
    onToggleReveal: () -> Unit,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
        colors = colors,
        isError = isError,
        supportingText = supportingText,
        visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
        // 机密输入不走输入法联想 / 自动纠错 / 云端学习：显隐仅由 visualTransformation 控制，
        // 键盘类型始终为 Password 以告知 IME 关闭候选词与词库学习。
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false
        ),
        trailingIcon = {
            IconButton(onClick = onToggleReveal) {
                Icon(
                    painter = painterResource(if (revealed) R.drawable.ic_eye_off else R.drawable.ic_eye),
                    contentDescription = stringResource(
                        if (revealed) R.string.common_hide_password else R.string.common_show_password
                    ),
                    tint = if (revealed) c.accent else c.textTertiary,
                    modifier = Modifier.size(19.dp)
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

/** 导入模式单选卡片：选中态用对应强调色描边 + 浅底；覆盖模式传 danger 做警示。 */
@Composable
internal fun ImportModeOption(
    selected: Boolean,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) accent.copy(alpha = if (isMarathon) 0.14f else 0.07f) else Color.Transparent)
            .border(1.dp, if (selected) accent else c.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            Text(subtitle, fontSize = 12.sp, color = c.textSecondary, lineHeight = 16.sp)
        }
    }
}

/** 底部面板里的单选行：右侧圆勾标记当前选中项。 */
@Composable
internal fun SheetOptionRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.985f, haptic = true, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 14.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) c.accent else c.textPrimary,
            modifier = Modifier.weight(1f)
        )
        if (BkTheme.isMarathon) {
            MarathonCheckbox(checked = selected, size = 20.dp)
        } else if (selected) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(c.accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = stringResource(R.string.settings_selected),
                    tint = c.onAccent,
                    modifier = Modifier.size(12.5.dp)
                )
            }
        } else {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(1.dp, c.borderStrong, CircleShape)
            )
        }
    }
}

/** 诊断行：左侧标题（可带一句说明），右侧状态胶囊。 */
@Composable
internal fun DiagnosticRow(
    title: String,
    note: String? = null,
    trailing: @Composable () -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = c.textPrimary)
            if (note != null) {
                Spacer(Modifier.height(3.dp))
                Text(note, fontSize = 11.5.sp, color = c.textSecondary, lineHeight = 16.sp)
            }
        }
        Spacer(Modifier.width(10.dp))
        trailing()
    }
}

/** CSV 确认弹窗里的紧凑开关行（分组 / 2FA 两个可选项）。 */
@Composable
internal fun CsvToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = BkTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            fontSize = 13.sp,
            color = c.textPrimary,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        BkSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * 跳转系统自动填充设置：优先直达「选择自动填充服务」页（带本应用包名做预选），
 * 部分精简 ROM 未实现该 action（或已启用时直接抛 ActivityNotFound），
 * 逐级降级到系统设置首页，全部失败只做温和提示，绝不崩溃。
 */
internal fun openAutofillSystemSettings(app: BoxKeyApp) {
    val candidates = listOf(
        Intent(
            Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
            Uri.parse("package:${app.packageName}")
        ),
        Intent(Settings.ACTION_SETTINGS)
    )
    for (intent in candidates) {
        val ok = runCatching {
            // application context 启动 Activity 必须带 NEW_TASK
            app.startActivity(intent.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }.isSuccess
        if (ok) return
    }
    Toast.makeText(
        app,
        app.getString(R.string.settings_autofill_settings_toast),
        Toast.LENGTH_LONG
    ).show()
}

/**
 * 把「密盒速填」加入快捷设置：Android 13+ 走 SystemUI 的一键确认弹窗，
 * Android 10–12 没有对应 API，回调 [onNeedsGuide] 退回下拉「编辑」的手动引导。
 * 系统弹窗结果回调在主线程执行，任何异常都降级为温和提示。
 */
internal fun requestAddQuickFillTile(
    app: BoxKeyApp,
    scope: CoroutineScope,
    snackbar: SnackbarHostState,
    onNeedsGuide: () -> Unit
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        // Android 10–12 没有一键添加 API：退回下拉「编辑」的手动引导
        onNeedsGuide()
        return
    }
    val statusBarManager = app.getSystemService(StatusBarManager::class.java)
    if (statusBarManager == null) {
        scope.launch {
            snackbar.showSnackbar(app.getString(R.string.settings_tile_unsupported))
        }
        return
    }
    runCatching {
        statusBarManager.requestAddTileService(
            ComponentName(app, QuickFillTileService::class.java),
            app.getString(R.string.quick_fill_tile_label),
            android.graphics.drawable.Icon.createWithResource(app, R.drawable.ic_tile_quick_fill),
            ContextCompat.getMainExecutor(app)
        ) { resultCode ->
            val result = when (resultCode) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                    app.getString(R.string.settings_tile_added)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                    app.getString(R.string.settings_tile_already_added)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                    app.getString(R.string.settings_tile_add_denied)
                else -> app.getString(R.string.settings_tile_add_unknown)
            }
            scope.launch { snackbar.showSnackbar(result) }
        }
    }.onFailure {
        scope.launch {
            snackbar.showSnackbar(app.getString(R.string.settings_tile_add_failed))
        }
    }
}

/** 行尾「可进入」箭头：语义色统一；Marathon 模式下升级为四角瞄准准星 `[ > ]`。 */
@Composable
internal fun ChevronRight() {
    if (BkTheme.isMarathon) {
        MarathonReticlePlus(symbol = ">", size = 22.dp)
        return
    }
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = BkTheme.colors.textTertiary
    )
}

/**
 * 分段选择器：经典为柔和胶囊；Marathon 1:1 复刻 `.mui-segmented`（0dp 黑底轨 + 实心主色滑块）。
 */
@Composable
internal fun SegmentedPillRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (isMarathon) {
                    Modifier
                        .background(c.background)
                        .border(1.dp, c.border)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surfaceMuted)
                }
            )
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        labels.forEachIndexed { index, text ->
            val selected = index == selectedIndex
            val burstState = rememberMarathonBurstState()
            Box(
                Modifier
                    .weight(1f)
                    .height(if (isMarathon) 36.dp else 38.dp)
                    .then(
                        if (!isMarathon && selected && !c.isDark) Modifier.shadow(
                            elevation = 2.dp,
                            shape = RoundedCornerShape(9.dp),
                            ambientColor = Color(0x12000000),
                            spotColor = Color(0x16000000)
                        ) else Modifier
                    )
                    .clip(RoundedCornerShape(if (isMarathon) 0.dp else 9.dp))
                    .background(
                        when {
                            isMarathon && selected -> c.accent
                            isMarathon -> Color.Transparent
                            selected -> if (c.isDark) c.surfaceElevated else c.surface
                            else -> Color.Transparent
                        }
                    )
                    .then(
                        if (isMarathon) {
                            Modifier.marathonClickBurst(
                                state = burstState,
                                variant = BurstVariant.RETICLE,
                                color = if (selected) c.onAccent else c.accent
                            )
                        } else Modifier
                    )
                    .tactileClickable(pressedScale = 0.96f, haptic = true) {
                        if (isMarathon) burstState.fire()
                        onSelect(index)
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text,
                    fontSize = if (isMarathon) 12.5.sp else 13.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    letterSpacing = if (isMarathon) 0.4.sp else 0.sp,
                    color = when {
                        isMarathon && selected -> c.onAccent
                        selected -> c.textPrimary
                        else -> c.textSecondary
                    }
                )
            }
        }
    }
}

/**
 * 失落星船 Marathon 五套原版色板选择器（VOLT / ETHER / STANDBY / NUCAL / PAPER）：
 * 紧凑两行色卡，仅呈现每套主题的真实暗底/纸白、主色与次色，无独立预览盒，点选即触发全局 290ms CRT 快门切换。
 */
@Composable
internal fun MarathonPaletteSelector(
    selected: MarathonTheme,
    names: Map<MarathonTheme, String>,
    onSelect: (MarathonTheme) -> Unit
) {
    val c = BkTheme.colors
    val rows = listOf(
        listOf(MarathonTheme.VOLT, MarathonTheme.ETHER, MarathonTheme.STANDBY),
        listOf(MarathonTheme.ALARM, MarathonTheme.SPEC)
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowThemes ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowThemes.forEach { theme ->
                    val pal = marathonPaletteOf(theme)
                    val isSel = theme == selected
                    val burstState = rememberMarathonBurstState()
                    Box(
                        Modifier
                            .weight(1f)
                            .background(pal.background)
                            .border(
                                width = if (isSel) 1.5.dp else 1.dp,
                                color = if (isSel) c.accent else c.border
                            )
                            .marathonClickBurst(burstState, BurstVariant.SHARDS, pal.accent)
                            .tactileClickable(pressedScale = 0.96f, haptic = true) {
                                burstState.fire()
                                onSelect(theme)
                            }
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            // 3dp Vault 顶部主色条
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .background(pal.accent)
                            )
                            Column(
                                Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = theme.code,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = c.monoFamily,
                                        letterSpacing = 0.7.sp,
                                        color = pal.accent
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Box(Modifier.size(8.dp).background(pal.accent))
                                        Box(Modifier.size(8.dp).background(pal.accentSecondary))
                                    }
                                }
                                Text(
                                    text = names[theme] ?: theme.code,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    color = pal.textPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 设置项主行：图标 + 标题 + 副标题 + 尾随控件；`onClick` 为空时整行不可点。 */
@Composable
internal fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)?,
    iconTint: Color? = null,
    iconBg: Color? = null,
    trailing: @Composable () -> Unit = { ChevronRight() }
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    if (isMarathon) {
        MarathonListItemRow(
            onClick = onClick,
            accentColor = iconTint ?: c.accent,
            burstVariant = BurstVariant.RETICLE
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .background(iconBg ?: c.accentSoft)
                        .border(1.dp, (iconTint ?: c.accent).copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint ?: c.accent,
                        modifier = Modifier.size(18.5.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
                    Spacer(Modifier.height(2.5.dp))
                    Text(
                        subtitle,
                        fontSize = 11.5.sp,
                        fontFamily = c.monoFamily,
                        color = c.textSecondary,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.tactileClickable(pressedScale = 0.99f, haptic = true, onClick = onClick)
                else Modifier
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(iconBg ?: c.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint ?: c.accent,
                modifier = Modifier.size(18.5.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = c.textPrimary)
            Spacer(Modifier.height(2.5.dp))
            Text(
                subtitle,
                fontSize = 12.sp,
                color = c.textSecondary,
                lineHeight = 16.5.sp
            )
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}
