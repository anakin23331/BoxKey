package com.boxkey.vault.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.data.AppLanguage
import com.boxkey.vault.data.MarathonTheme
import com.boxkey.vault.data.ThemeMode
import com.boxkey.vault.data.UiStyle
import com.boxkey.vault.findMainActivity
import com.boxkey.vault.quickfill.RelayCopyNotification
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.BkSwitch
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkAdaptiveSnackbarHost
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.DotMatrixTone
import com.boxkey.vault.ui.theme.DotMatrixVariant
import com.boxkey.vault.ui.theme.MarathonMarquee
import com.boxkey.vault.ui.theme.MarathonScrambleText
import com.boxkey.vault.ui.theme.MarathonTopCrtEmblem
import com.boxkey.vault.ui.theme.MarqueeVariant
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.AutoBackupPolicy
import com.boxkey.vault.vault.ExportDirKind
import com.boxkey.vault.vault.ExportDirectoryManager
import com.boxkey.vault.vault.ExportedFolderFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 设置：清爽分组卡片、原生 Switch 开关、主题与界面语言三段切换。
 *
 * 本文件只负责「状态接线 + 分节布局」；可复用行原语在 [SettingsWidgets]，
 * 全部模态面板在 [SettingsDialogs]，业务状态一律由 [SettingsViewModel] 单一持有。
 * 所有可见文案均来自 `R.string.settings_*`，随界面语言即时切换。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavController) {
    val vm: SettingsViewModel = viewModel()
    val timeout by vm.relockTimeoutSec.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val uiStyle by vm.uiStyle.collectAsState()
    val marathonTheme by vm.marathonTheme.collectAsState()
    val appLanguage by vm.appLanguage.collectAsState()
    val groupSamePlatform by vm.groupSamePlatformAccounts.collectAsState()
    val allowScreenshot by vm.allowScreenshot.collectAsState()
    val clipboardClearSec by vm.clipboardClearSec.collectAsState()
    val backupExcludeImages by vm.backupExcludeImages.collectAsState()
    val backupExportDirUri by vm.backupExportDirUri.collectAsState()
    val csvExportDirUri by vm.csvExportDirUri.collectAsState()
    val exportFolders by vm.exportFolders.collectAsState()
    val biometricBound by vm.biometricBound.collectAsState()
    val trashCount by vm.trashCount.collectAsState()
    val message by vm.message.collectAsState()
    val export by vm.export.collectAsState()
    val import by vm.import.collectAsState()
    val auto by vm.auto.collectAsState()
    val autofillSavePrompt by vm.autofillSavePrompt.collectAsState()
    val customBrowsers by vm.customBrowsers.collectAsState()
    val customBrowserCertPins by vm.customBrowserCertPins.collectAsState()
    val csvImport by vm.csvImport.collectAsState()

    var changePwDialog by remember { mutableStateOf(false) }
    var relockSheet by remember { mutableStateOf(false) }
    var clipboardSheet by remember { mutableStateOf(false) }
    var localBackupSheet by remember { mutableStateOf(false) }
    var browserSheet by remember { mutableStateOf(false) }
    var pendingDeleteLocal by remember { mutableStateOf<String?>(null) }
    var pendingDeleteExported by remember { mutableStateOf<ExportedFolderFile?>(null) }
    var showTileGuide by remember { mutableStateOf(false) }
    var openSourceSheet by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val activity = LocalContext.current.findMainActivity()
    val context = LocalContext.current
    val app = context.applicationContext as BoxKeyApp
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon

    val uiStyleLabels = UiStyle.entries.map { style ->
        when (style) {
            UiStyle.CLASSIC -> stringResource(R.string.settings_ui_style_classic)
            UiStyle.MARATHON -> stringResource(R.string.settings_ui_style_marathon)
        }
    }
    val marathonThemeNames = mapOf(
        MarathonTheme.VOLT to stringResource(R.string.settings_marathon_volt),
        MarathonTheme.ETHER to stringResource(R.string.settings_marathon_ether),
        MarathonTheme.STANDBY to stringResource(R.string.settings_marathon_standby),
        MarathonTheme.ALARM to stringResource(R.string.settings_marathon_alarm),
        MarathonTheme.SPEC to stringResource(R.string.settings_marathon_spec),
    )

    // 分段选择器文案在组合作用域一次性取好，lambda 里只做纯映射
    val themeLabels = ThemeMode.entries.map { mode ->
        when (mode) {
            ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
            ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
            ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
        }
    }
    // 语言名保持母语写法（简体中文 / English），任何语言环境下用户都能找到自己的语言
    val languageLabels = AppLanguage.entries.map { lang ->
        when (lang) {
            AppLanguage.SYSTEM -> stringResource(R.string.settings_lang_system)
            AppLanguage.ZH_CN -> stringResource(R.string.settings_lang_zh)
            AppLanguage.EN -> stringResource(R.string.settings_lang_en)
        }
    }

    // 状态栏磁贴与通知栏接力复制的可用性：ON_RESUME 时重新查询，授权/去系统设置后返回即刷新
    var notificationsReady by remember { mutableStateOf(RelayCopyNotification.hasPermission(app)) }
    var postNotificationsGranted by remember { mutableStateOf(hasPostNotificationsPermission(app)) }

    // 离开设置页（返回键 / 导航 / 页面销毁）无条件复位重锁豁免标记：
    // 否则 SAF 选择器、导入弹窗等流程被打断时可能永久留下 backupOperationActive = true，
    // 让后台重锁整体失效。
    DisposableEffect(Unit) {
        onDispose {
            app.container.backupOperationActive.value = false
        }
    }

    // ---- 系统自动填充状态：ON_RESUME 时重新查询，用户去系统设置开启后返回即刷新 ----
    val autofillManager = remember(context) { context.getSystemService(AutofillManager::class.java) }
    val autofillSupported = remember(autofillManager) { autofillManager?.isAutofillSupported == true }
    var autofillEnabled by remember {
        mutableStateOf(autofillManager?.hasEnabledAutofillServices() == true)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, autofillManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // 个别 ROM 上系统服务查询可能抛异常，一律按「未启用」降级，绝不崩溃
                autofillEnabled = runCatching {
                    autofillManager?.hasEnabledAutofillServices() == true
                }.getOrDefault(false)
                notificationsReady = RelayCopyNotification.hasPermission(app)
                postNotificationsGranted = hasPostNotificationsPermission(app)
                vm.refreshExportFolders()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 外部文件管理器打开 .boxkey / .csv 后跳到设置页时，自动承接并识别导入
    val pendingExternalImport by app.container.pendingExternalImport.collectAsState()
    LaunchedEffect(pendingExternalImport) {
        if (pendingExternalImport != null) {
            val consumed = app.container.consumePendingExternalImport()
            if (consumed != null) {
                vm.onExternalFileReceived(consumed.uri, consumed.kind)
            }
        }
    }

    LaunchedEffect(
        export.dialogOpen, export.pendingEnvelope, export.busy,
        import.pickedJson, import.verified, import.busy,
        csvImport.result, csvImport.busy
    ) {
        app.container.backupOperationActive.value =
            export.dialogOpen || export.pendingEnvelope != null ||
                import.pickedJson != null ||
                // CSV 解析预检 / 导入确认期间同样不能触发后台重锁，否则写库中途会话被关闭
                csvImport.result != null || csvImport.busy
    }

    fun launchCreateDoc() {
        if (activity == null) {
            Toast.makeText(app, app.getString(R.string.settings_msg_no_file_manager), Toast.LENGTH_SHORT).show()
            return
        }
        // 在真正发起 SAF 时现取时间戳，避免界面长时间停留后文件名与导出时刻不符。
        val exportName = "boxkey-backup-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date()) + ".boxkey"
        activity.launchSafCreate(
            displayName = exportName,
            mimeType = ExportDirectoryManager.MIME_BOXKEY,
            initialUri = ExportDirectoryManager.toInitialDocumentUri(backupExportDirUri)
        ) { uri ->
            vm.writeExportTo(uri)
        }
    }

    LaunchedEffect(export.pendingEnvelope) {
        if (export.pendingEnvelope != null) launchCreateDoc()
    }

    fun launchOpenDoc() {
        if (activity == null) {
            Toast.makeText(app, app.getString(R.string.settings_msg_no_file_picker), Toast.LENGTH_SHORT).show()
            return
        }
        activity.launchSafOpen(
            mimeTypes = arrayOf("*/*"),
            initialUri = ExportDirectoryManager.toInitialDocumentUri(backupExportDirUri)
        ) { uri ->
            if (uri != null) vm.onFilePicked(uri)
        }
    }

    /** CSV 走同一个 16-bit 安全的 SAF 启动器，默认定位到用户已选的 CSV 导出目录。 */
    fun launchOpenCsv() {
        if (activity == null) {
            Toast.makeText(app, app.getString(R.string.settings_msg_no_file_picker), Toast.LENGTH_SHORT).show()
            return
        }
        activity.launchSafOpen(
            mimeTypes = arrayOf("text/csv", "text/comma-separated-values", "application/csv", "*/*"),
            initialUri = ExportDirectoryManager.toInitialDocumentUri(csvExportDirUri)
        ) { uri ->
            if (uri != null) vm.onCsvFilePicked(uri)
        }
    }

    fun launchPickExportDir(kind: ExportDirKind) {
        if (activity == null) {
            Toast.makeText(app, app.getString(R.string.settings_msg_no_file_manager), Toast.LENGTH_SHORT).show()
            return
        }
        val currentUri = if (kind == ExportDirKind.BACKUP) backupExportDirUri else csvExportDirUri
        activity.launchSafOpenTree(ExportDirectoryManager.toInitialDocumentUri(currentUri)) { uri ->
            vm.onExportDirSelected(kind, uri)
        }
    }

    fun shareExportedFile(file: ExportedFolderFile) {
        val mime = if (file.kind == ExportDirKind.BACKUP) {
            ExportDirectoryManager.MIME_BOXKEY
        } else {
            ExportDirectoryManager.MIME_CSV
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, file.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, file.displayName))
        }.onFailure {
            Toast.makeText(app, app.getString(R.string.settings_msg_no_file_manager), Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.clearMessage()
        }
    }

    LaunchedEffect(auto.lastResult) {
        auto.lastResult?.let {
            snackbar.showSnackbar(it)
            vm.clearLastResult()
        }
    }

    Scaffold(
        containerColor = if (isMarathon) Color.Transparent else c.background,
        snackbarHost = { BkAdaptiveSnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isMarathon) Color.Transparent else c.background
                ),
                title = {
                    if (isMarathon) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MarathonTopCrtEmblem(
                                variant = DotMatrixVariant.NOTCHED,
                                tone = DotMatrixTone.PRIMARY,
                                size = 28.dp
                            )
                            MarathonScrambleText(
                                text = stringResource(R.string.settings_title),
                                replayKey = marathonTheme,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.6.sp,
                                color = c.textPrimary
                            )
                        }
                    } else {
                        Text(
                            stringResource(R.string.settings_title),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                            color = c.textPrimary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                            tint = c.textPrimary
                        )
                    }
                }
            )
        }
    ) { inner ->
        Column(
            Modifier
                .padding(inner)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (isMarathon) {
                MarathonMarquee(
                    items = listOf(
                        "BOXKEY // AES-256-GCM",
                        "OFFLINE_VAULT",
                        "MARATHON UESC-UI v2.0",
                        "SIGNAL // ${marathonTheme.code}",
                        "ZERO TELEMETRY"
                    ),
                    variant = MarqueeVariant.VOLT
                )
            }
            // 外观（界面风格双配置 + 对应主题/星船 5 套色板 + 界面语言，所见即所得）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(stringResource(R.string.settings_section_appearance))
                BkGroupCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.settings_ui_style),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.textPrimary
                        )
                        SegmentedPillRow(
                            labels = uiStyleLabels,
                            selectedIndex = UiStyle.entries.indexOf(uiStyle),
                            onSelect = { index -> vm.setUiStyle(UiStyle.entries[index]) }
                        )
                        Spacer(Modifier.height(2.dp))
                        AnimatedContent(
                            targetState = uiStyle,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                            label = "appearancePaletteMode"
                        ) { activeStyle ->
                            if (activeStyle == UiStyle.MARATHON) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        stringResource(R.string.settings_marathon_palette),
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.textPrimary
                                    )
                                    MarathonPaletteSelector(
                                        selected = marathonTheme,
                                        names = marathonThemeNames,
                                        onSelect = vm::setMarathonTheme
                                    )
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        stringResource(R.string.settings_theme_mode),
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.textPrimary
                                    )
                                    SegmentedPillRow(
                                        labels = themeLabels,
                                        selectedIndex = ThemeMode.entries.indexOf(themeMode),
                                        onSelect = { index -> vm.setThemeMode(ThemeMode.entries[index]) }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.settings_ui_language),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textPrimary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.settings_ui_language_suffix),
                                fontSize = 11.5.sp,
                                color = c.textTertiary
                            )
                        }
                        SegmentedPillRow(
                            labels = languageLabels,
                            selectedIndex = AppLanguage.entries.indexOf(appLanguage),
                            onSelect = { index ->
                                val lang = AppLanguage.entries[index]
                                // 相同语言不重建 Activity，避免无意义的界面闪烁
                                if (lang != appLanguage) {
                                    vm.setAppLanguage(lang)
                                    activity?.recreate()
                                }
                            }
                        )
                    }
                    BkGroupDivider(startIndent = 0.dp)
                    SettingRow(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = stringResource(R.string.settings_group_same_platform_title),
                        subtitle = stringResource(R.string.settings_group_same_platform_subtitle),
                        onClick = { vm.setGroupSamePlatformAccounts(!groupSamePlatform) }
                    ) {
                        BkSwitch(
                            checked = groupSamePlatform,
                            onCheckedChange = vm::setGroupSamePlatformAccounts
                        )
                    }
                }
            }

            // 回收站（置顶显要位置，首屏直达，彻底告别翻到底部找入口）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(stringResource(R.string.settings_section_data_recovery))
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Delete,
                        title = stringResource(R.string.settings_trash_title),
                        subtitle = if (trashCount > 0) {
                            stringResource(R.string.settings_trash_subtitle_count, trashCount)
                        } else {
                            stringResource(R.string.settings_trash_subtitle_empty)
                        },
                        iconTint = c.warn,
                        iconBg = c.warnSoft,
                        onClick = { nav.navigate("trash") }
                    ) {
                        if (trashCount > 0) {
                            BkPill(
                                stringResource(R.string.settings_trash_pill_count, trashCount),
                                PillStyle.WARN,
                                withDot = true
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        ChevronRight()
                    }
                }
            }

            // 安全
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(stringResource(R.string.settings_section_security))
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.settings_audit_title),
                        subtitle = stringResource(R.string.settings_audit_subtitle),
                        iconTint = c.ok,
                        iconBg = c.okSoft,
                        onClick = { nav.navigate("security/audit") }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.DateRange,
                        title = stringResource(R.string.settings_relock_title),
                        subtitle = stringResource(R.string.settings_relock_subtitle),
                        onClick = { relockSheet = true }
                    ) {
                        BkPill(relockLabel(timeout), PillStyle.BRAND, withDot = false)
                        Spacer(Modifier.width(4.dp))
                        ChevronRight()
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    if (vm.biometricHardwareAvailable) {
                        SettingRow(
                            icon = Icons.Filled.Lock,
                            title = stringResource(R.string.settings_biometric_title),
                            subtitle = if (biometricBound) {
                                stringResource(R.string.settings_biometric_bound_on)
                            } else {
                                stringResource(R.string.settings_biometric_bound_off)
                            },
                            onClick = null
                        ) {
                            BkSwitch(
                                checked = biometricBound,
                                onCheckedChange = { wantEnable ->
                                    if (wantEnable) activity?.let(vm::enableBiometric)
                                    else vm.disableBiometric()
                                }
                            )
                        }
                        BkGroupDivider(startIndent = 62.dp)
                    }
                    SettingRow(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.settings_screenshot_guard_title),
                        subtitle = stringResource(R.string.settings_screenshot_guard_subtitle),
                        onClick = { vm.setAllowScreenshot(!allowScreenshot) }
                    ) {
                        BkSwitch(
                            checked = !allowScreenshot,
                            onCheckedChange = { vm.setAllowScreenshot(!it) }
                        )
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.DateRange,
                        title = stringResource(R.string.settings_clipboard_title),
                        subtitle = stringResource(R.string.settings_clipboard_subtitle),
                        onClick = { clipboardSheet = true }
                    ) {
                        BkPill(
                            clipboardLabel(clipboardClearSec),
                            if (clipboardClearSec > 0) PillStyle.BRAND else PillStyle.MUT,
                            withDot = false
                        )
                        Spacer(Modifier.width(4.dp))
                        ChevronRight()
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.settings_change_password_title),
                        subtitle = stringResource(R.string.settings_change_password_subtitle),
                        onClick = { changePwDialog = true }
                    )
                }
            }

            // 系统自动填充（设备支持时才展示，避免在无 AutofillService 的设备上给出死路）
            if (autofillSupported) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BkSectionLabel(stringResource(R.string.settings_section_autofill))
                    BkGroupCard {
                        SettingRow(
                            icon = Icons.Filled.Settings,
                            title = stringResource(R.string.settings_autofill_service_title),
                            subtitle = if (autofillEnabled) {
                                stringResource(R.string.settings_autofill_on_subtitle)
                            } else {
                                stringResource(R.string.settings_autofill_off_subtitle)
                            },
                            iconTint = if (autofillEnabled) c.ok else c.accent,
                            iconBg = if (autofillEnabled) c.okSoft else c.accentSoft,
                            onClick = { openAutofillSystemSettings(app) }
                        ) {
                            BkPill(
                                text = if (autofillEnabled) {
                                    stringResource(R.string.settings_status_enabled)
                                } else {
                                    stringResource(R.string.settings_status_disabled)
                                },
                                style = if (autofillEnabled) PillStyle.OK else PillStyle.MUT,
                                withDot = autofillEnabled
                            )
                            Spacer(Modifier.width(4.dp))
                            ChevronRight()
                        }
                        BkGroupDivider(startIndent = 62.dp)
                        SettingRow(
                            icon = Icons.Filled.Add,
                            title = stringResource(R.string.settings_autofill_save_prompt_title),
                            subtitle = stringResource(R.string.settings_autofill_save_prompt_subtitle),
                            iconTint = if (autofillEnabled) c.ok else c.accent,
                            iconBg = if (autofillEnabled) c.okSoft else c.accentSoft,
                            onClick = { vm.setAutofillSavePrompt(!autofillSavePrompt) }
                        ) {
                            BkSwitch(
                                checked = autofillSavePrompt,
                                onCheckedChange = { vm.setAutofillSavePrompt(it) }
                            )
                        }
                        BkGroupDivider(startIndent = 62.dp)
                        SettingRow(
                            icon = Icons.Filled.Lock,
                            title = stringResource(R.string.settings_browsers_title),
                            subtitle = if (customBrowsers.isEmpty()) {
                                stringResource(
                                    R.string.settings_browsers_subtitle,
                                    vm.builtInBrowserCount
                                )
                            } else {
                                stringResource(
                                    R.string.settings_browsers_subtitle_custom,
                                    vm.builtInBrowserCount,
                                    customBrowsers.size
                                )
                            },
                            onClick = { browserSheet = true }
                        ) {
                            if (customBrowsers.isNotEmpty()) {
                                BkPill("+${customBrowsers.size}", PillStyle.BRAND, withDot = false)
                                Spacer(Modifier.width(4.dp))
                            }
                            ChevronRight()
                        }
                    }
                }
            }

            // 快捷取密：只保留状态栏磁贴。局域网工作台入口已上移到首页顶栏，不再埋没在设置里
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(stringResource(R.string.settings_section_quick_access))
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Notifications,
                        title = stringResource(R.string.settings_tile_title),
                        subtitle = if (notificationsReady) {
                            stringResource(R.string.settings_tile_ready_subtitle)
                        } else {
                            stringResource(R.string.settings_tile_add_subtitle)
                        },
                        iconTint = if (notificationsReady) c.ok else c.warn,
                        iconBg = if (notificationsReady) c.okSoft else c.warnSoft,
                        onClick = {
                            requestAddQuickFillTile(app, scope, snackbar) { showTileGuide = true }
                        }
                    ) {
                        when {
                            notificationsReady -> BkPill(
                                stringResource(R.string.settings_status_ready),
                                PillStyle.OK
                            )
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !postNotificationsGranted -> Text(
                                text = stringResource(R.string.settings_enable_notifications),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tactileClickable(pressedScale = 0.92f, haptic = true) {
                                        activity?.launchRequestPermission(
                                            Manifest.permission.POST_NOTIFICATIONS
                                        ) { granted ->
                                            postNotificationsGranted = granted
                                            val ready =
                                                RelayCopyNotification.hasPermission(app)
                                            notificationsReady = ready
                                            scope.launch {
                                                snackbar.showSnackbar(
                                                    when {
                                                        !granted -> app.getString(
                                                            R.string.settings_notif_denied
                                                        )
                                                        ready -> app.getString(
                                                            R.string.settings_notif_granted
                                                        )
                                                        else -> app.getString(
                                                            R.string.settings_notif_granted_needs_app
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            )
                            else -> BkPill(
                                stringResource(R.string.settings_status_pending),
                                PillStyle.MUT
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        ChevronRight()
                    }
                }
            }

            // 本地备份与恢复
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(stringResource(R.string.settings_section_backup))
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Share,
                        title = stringResource(R.string.settings_export_title),
                        subtitle = stringResource(R.string.settings_export_subtitle),
                        onClick = { vm.openExportDialog() }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Add,
                        title = stringResource(R.string.settings_import_title),
                        subtitle = stringResource(R.string.settings_import_subtitle),
                        onClick = { launchOpenDoc() }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Add,
                        title = stringResource(R.string.settings_csv_import_title),
                        subtitle = stringResource(R.string.settings_csv_import_subtitle),
                        onClick = { launchOpenCsv() }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    val internalStorageLabel = stringResource(R.string.settings_folder_internal_storage)
                    val backupFolderLabel = remember(backupExportDirUri, exportFolders.backupDirValid, internalStorageLabel) {
                        if (exportFolders.backupDirValid) {
                            ExportDirectoryManager.formatTreeUri(backupExportDirUri, internalStorageLabel)
                        } else null
                    }
                    SettingRow(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = stringResource(R.string.settings_open_backup_folder_title),
                        subtitle = if (backupFolderLabel != null) {
                            stringResource(
                                R.string.settings_open_backup_folder_subtitle,
                                backupFolderLabel,
                                exportFolders.backupFileCount
                            )
                        } else {
                            stringResource(R.string.settings_open_backup_folder_unset)
                        },
                        onClick = { vm.openExportFolderBrowser(ExportDirKind.BACKUP) }
                    ) {
                        BkPill(
                            text = if (backupFolderLabel != null) {
                                stringResource(R.string.settings_folder_count_pill, exportFolders.backupFileCount)
                            } else {
                                stringResource(R.string.settings_folder_not_set_pill)
                            },
                            style = if (backupFolderLabel != null) PillStyle.BRAND else PillStyle.MUT,
                            withDot = false
                        )
                        Spacer(Modifier.width(4.dp))
                        ChevronRight()
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    val csvFolderLabel = remember(csvExportDirUri, exportFolders.csvDirValid, internalStorageLabel) {
                        if (exportFolders.csvDirValid) {
                            ExportDirectoryManager.formatTreeUri(csvExportDirUri, internalStorageLabel)
                        } else null
                    }
                    SettingRow(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = stringResource(R.string.settings_open_csv_folder_title),
                        subtitle = if (csvFolderLabel != null) {
                            stringResource(
                                R.string.settings_open_csv_folder_subtitle,
                                csvFolderLabel,
                                exportFolders.csvFileCount
                            )
                        } else {
                            stringResource(R.string.settings_open_csv_folder_unset)
                        },
                        iconTint = if (csvFolderLabel != null) c.ok else c.accent,
                        iconBg = if (csvFolderLabel != null) c.okSoft else c.accentSoft,
                        onClick = { vm.openExportFolderBrowser(ExportDirKind.CSV) }
                    ) {
                        BkPill(
                            text = if (csvFolderLabel != null) {
                                stringResource(R.string.settings_folder_count_pill, exportFolders.csvFileCount)
                            } else {
                                stringResource(R.string.settings_folder_not_set_pill)
                            },
                            style = if (csvFolderLabel != null) PillStyle.OK else PillStyle.MUT,
                            withDot = false
                        )
                        Spacer(Modifier.width(4.dp))
                        ChevronRight()
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    // 精简备份：手动导出与自动备份共用同一份偏好，避免两份大图撑爆上传上限
                    SettingRow(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.settings_slim_backup_title),
                        subtitle = if (auto.promptImageBytes > 0L) {
                            stringResource(
                                R.string.settings_slim_backup_subtitle_images,
                                formatSize(auto.promptImageBytes)
                            )
                        } else {
                            stringResource(R.string.settings_slim_backup_subtitle)
                        },
                        iconTint = if (backupExcludeImages) c.ok else c.accent,
                        iconBg = if (backupExcludeImages) c.okSoft else c.accentSoft,
                        onClick = { vm.setBackupExcludeImages(!backupExcludeImages) }
                    ) {
                        BkSwitch(
                            checked = backupExcludeImages,
                            onCheckedChange = { vm.setBackupExcludeImages(it) }
                        )
                    }
                }
            }

            // 自动备份与服务器上传
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(stringResource(R.string.settings_section_auto_backup))
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.DateRange,
                        title = stringResource(
                            R.string.settings_auto_backup_interval_title,
                            AutoBackupPolicy.PERIOD_DAYS
                        ),
                        subtitle = when {
                            auto.autoEnabled && auto.due -> stringResource(
                                R.string.settings_auto_due_subtitle,
                                auto.nextText
                            )
                            auto.autoEnabled -> auto.nextText
                            else -> stringResource(R.string.settings_auto_wait_subtitle)
                        },
                        onClick = { vm.setAutoEnabled(!auto.autoEnabled) }
                    ) {
                        BkSwitch(checked = auto.autoEnabled, onCheckedChange = { vm.setAutoEnabled(it) })
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Share,
                        title = stringResource(R.string.settings_server_title),
                        subtitle = if (auto.serverUrl.isBlank()) {
                            stringResource(R.string.settings_server_unconfigured)
                        } else if (auto.hasToken) {
                            stringResource(R.string.settings_server_with_token, auto.serverUrl)
                        } else {
                            stringResource(R.string.settings_server_without_token, auto.serverUrl)
                        },
                        onClick = { vm.openServerDialog() }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.settings_backup_now_title),
                        subtitle = stringResource(R.string.settings_backup_now_subtitle),
                        onClick = { vm.openBackupPasswordDialog() }
                    ) {
                        if (auto.autoEnabled && auto.due) {
                            BkPill(
                                stringResource(R.string.settings_status_due),
                                PillStyle.WARN,
                                withDot = true
                            )
                        } else {
                            ChevronRight()
                        }
                    }
                    if (auto.lastFile != null) {
                        BkGroupDivider(startIndent = 62.dp)
                        SettingRow(
                            icon = Icons.Filled.Refresh,
                            title = stringResource(R.string.settings_retry_upload_title),
                            subtitle = stringResource(R.string.settings_retry_upload_subtitle),
                            onClick = { vm.retryUpload() }
                        )
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = stringResource(R.string.settings_backup_status_title),
                        subtitle = if (auto.localFiles.isNotEmpty()) {
                            stringResource(
                                R.string.settings_backup_status_manage,
                                statusText(context, auto)
                            )
                        } else {
                            statusText(context, auto)
                        },
                        onClick = if (auto.localFiles.isNotEmpty()) {
                            { localBackupSheet = true }
                        } else {
                            null
                        },
                        trailing = {
                            if (auto.localFiles.isNotEmpty()) ChevronRight()
                        }
                    )
                }
            }

            // 关于
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(stringResource(R.string.settings_section_about))
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Settings,
                        title = stringResource(R.string.settings_about_version, vm.versionName),
                        subtitle = stringResource(R.string.settings_about_subtitle),
                        iconTint = c.textSecondary,
                        iconBg = c.surfaceMuted,
                        onClick = null,
                        trailing = {
                            BkPill("MIT", PillStyle.MUT, withDot = false)
                        }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Info,
                        title = stringResource(R.string.settings_open_source_title),
                        subtitle = stringResource(R.string.settings_open_source_subtitle),
                        iconTint = c.accent,
                        iconBg = c.accentSoft,
                        onClick = { openSourceSheet = true }
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    // ---- 模态面板 / 确认弹窗（实现见 SettingsDialogs.kt） ----

    if (openSourceSheet) {
        OpenSourceInfoSheet(onDismiss = { openSourceSheet = false })
    }

    if (relockSheet) {
        RelockTimeoutSheet(
            current = timeout,
            onSelect = { sec ->
                vm.setRelockTimeout(sec)
                relockSheet = false
            },
            onDismiss = { relockSheet = false }
        )
    }

    if (clipboardSheet) {
        ClipboardClearSheet(
            current = clipboardClearSec,
            onSelect = { sec ->
                vm.setClipboardClearSec(sec)
                clipboardSheet = false
            },
            onDismiss = { clipboardSheet = false }
        )
    }

    if (localBackupSheet) {
        LocalBackupHistorySheet(
            localFiles = auto.localFiles,
            onRestore = { name ->
                localBackupSheet = false
                vm.importLocalAutoBackup(name)
            },
            onDeleteRequest = { name -> pendingDeleteLocal = name },
            onDismiss = { localBackupSheet = false }
        )
    }

    pendingDeleteLocal?.let { name ->
        DeleteLocalBackupDialog(
            name = name,
            onConfirm = { target ->
                pendingDeleteLocal = null
                vm.deleteLocalAutoBackup(target)
            },
            onDismiss = { pendingDeleteLocal = null }
        )
    }

    if (browserSheet) {
        TrustedBrowsersSheet(
            autofillEnabled = autofillEnabled,
            builtInBrowserCount = vm.builtInBrowserCount,
            customBrowsers = customBrowsers,
            customBrowserCertPins = customBrowserCertPins,
            pinnedBrowserCount = vm.pinnedBrowserCount,
            onAdd = { pkg -> vm.addCustomBrowser(pkg) },
            onRemove = { pkg -> vm.removeCustomBrowser(pkg) },
            onDismiss = { browserSheet = false }
        )
    }

    if (csvImport.result != null) {
        CsvImportConfirmDialog(vm = vm, onDismiss = vm::dismissCsvImport)
    }

    if (changePwDialog) {
        ChangeMasterPasswordDialog(vm = vm, onDismiss = { changePwDialog = false })
    }

    if (export.dialogOpen) {
        ExportBackupDialog(
            vm = vm,
            onPickExportDir = { launchPickExportDir(ExportDirKind.BACKUP) },
            onClearExportDir = { vm.clearExportDir(ExportDirKind.BACKUP) }
        )
    }

    exportFolders.openKind?.let { kind ->
        val dirUri = if (kind == ExportDirKind.BACKUP) backupExportDirUri else csvExportDirUri
        val valid = if (kind == ExportDirKind.BACKUP) exportFolders.backupDirValid else exportFolders.csvDirValid
        ExportFolderBrowserSheet(
            kind = kind,
            dirUri = dirUri,
            permissionValid = valid,
            loading = exportFolders.loading,
            files = exportFolders.files,
            onChooseDir = { launchPickExportDir(kind) },
            onClearDir = { vm.clearExportDir(kind) },
            onOpenSystemManager = {
                val opened = ExportDirectoryManager.openFolderInSystemManager(app, dirUri)
                if (!opened) {
                    Toast.makeText(
                        app,
                        app.getString(R.string.settings_no_download_manager),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onRefresh = vm::refreshExportFolders,
            onImportFile = vm::importFromFolderFile,
            onShareFile = ::shareExportedFile,
            onDeleteRequest = { file -> pendingDeleteExported = file },
            onDismiss = vm::closeExportFolderBrowser
        )
    }

    pendingDeleteExported?.let { file ->
        DeleteExportedFileDialog(
            file = file,
            onConfirm = { target ->
                pendingDeleteExported = null
                vm.deleteExportedFile(target)
            },
            onDismiss = { pendingDeleteExported = null }
        )
    }

    ImportBackupDialogs(vm = vm)

    if (auto.serverDialogOpen) {
        BackupServerConfigDialog(vm = vm, onDismiss = vm::dismissServerDialog)
    }

    if (auto.passwordDialogOpen) {
        ManualBackupPasswordDialog(vm = vm)
    }

    // Android 10–12：系统没有一键添加 API，给出下拉「编辑」拖入磁贴的清晰引导
    if (showTileGuide) {
        QuickFillTileGuideDialog(onDismiss = { showTileGuide = false })
    }
}
