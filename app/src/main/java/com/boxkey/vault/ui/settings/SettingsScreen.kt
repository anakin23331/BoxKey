package com.boxkey.vault.ui.settings

import android.Manifest
import android.app.DownloadManager
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.findMainActivity
import com.boxkey.vault.data.SettingsStore
import com.boxkey.vault.data.ThemeMode
import com.boxkey.vault.quickfill.QuickFillTileService
import com.boxkey.vault.quickfill.RelayCopyNotification
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.AutoBackupPolicy
import com.boxkey.vault.vault.BackupManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/** 设置：清爽分组卡片、原生 Switch 开关、跟随系统/浅色/深色外观切换。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavController) {
    val vm: SettingsViewModel = viewModel()
    val timeout by vm.relockTimeoutSec.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val allowScreenshot by vm.allowScreenshot.collectAsState()
    val clipboardClearSec by vm.clipboardClearSec.collectAsState()
    val biometricBound by vm.biometricBound.collectAsState()
    val trashCount by vm.trashCount.collectAsState()
    val message by vm.message.collectAsState()
    val export by vm.export.collectAsState()
    val import by vm.import.collectAsState()
    val auto by vm.auto.collectAsState()
    val autofillSavePrompt by vm.autofillSavePrompt.collectAsState()
    val customBrowsers by vm.customBrowsers.collectAsState()
    val csvImport by vm.csvImport.collectAsState()

    var changePwDialog by remember { mutableStateOf(false) }
    var relockSheet by remember { mutableStateOf(false) }
    var clipboardSheet by remember { mutableStateOf(false) }
    var localBackupSheet by remember { mutableStateOf(false) }
    var browserSheet by remember { mutableStateOf(false) }
    var pendingDeleteLocal by remember { mutableStateOf<String?>(null) }
    var backupPw by remember { mutableStateOf("") }
    var backupPwVisible by remember { mutableStateOf(false) }
    var serverUrlInput by remember { mutableStateOf("") }
    var serverTokenInput by remember { mutableStateOf("") }
    var browserInput by remember { mutableStateOf("") }
    var browserInputError by remember { mutableStateOf<String?>(null) }
    var showTileGuide by remember { mutableStateOf(false) }
    var openSourceSheet by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val activity = LocalContext.current.findMainActivity()
    val app = LocalContext.current.applicationContext as BoxKeyApp
    val c = BkTheme.colors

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
    val context = LocalContext.current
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
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
            Toast.makeText(app, "无法获取文件管理器", Toast.LENGTH_SHORT).show()
            return
        }
        // 在真正发起 SAF 时现取时间戳，避免界面长时间停留后文件名与导出时刻不符。
        val exportName = "boxkey-backup-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date()) + ".boxkey"
        activity.launchSafCreate(exportName) { uri ->
            vm.writeExportTo(uri)
        }
    }

    LaunchedEffect(export.pendingEnvelope) {
        if (export.pendingEnvelope != null) launchCreateDoc()
    }

    fun launchOpenDoc() {
        if (activity == null) {
            Toast.makeText(app, "无法获取文件选择器", Toast.LENGTH_SHORT).show()
            return
        }
        activity.launchSafOpen { uri ->
            if (uri != null) vm.onFilePicked(uri)
        }
    }

    /** CSV 走同一个 16-bit 安全的 SAF 启动器，不引入任何 ActivityResult 契约。 */
    fun launchOpenCsv() {
        if (activity == null) {
            Toast.makeText(app, "无法获取文件选择器", Toast.LENGTH_SHORT).show()
            return
        }
        activity.launchSafOpen { uri ->
            if (uri != null) vm.onCsvFilePicked(uri)
        }
    }

    /**
     * 跳转系统自动填充设置：优先直达「选择自动填充服务」页（带上本应用包名做预选），
     * 部分精简 ROM 未实现该 action（或已启用时直接抛 ActivityNotFound），
     * 逐级降级到系统设置首页，全部失败只做温和提示，绝不崩溃。
     */
    fun openAutofillSystemSettings() {
        val candidates = listOf(
            Intent(
                Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                Uri.parse("package:${app.packageName}")
            ),
            Intent(Settings.ACTION_SETTINGS)
        )
        var launched = false
        for (intent in candidates) {
            val ok = runCatching {
                // application context 启动 Activity 必须带 NEW_TASK
                app.startActivity(intent.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            }.isSuccess
            if (ok) {
                launched = true
                break
            }
        }
        if (!launched) {
            Toast.makeText(app, "请在系统设置 → 密码与自动填充中选择「密盒」", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 把「密盒速填」加入快捷设置：Android 13+ 走 SystemUI 的一键确认弹窗，
     * Android 10–12 没有对应 API，退回下拉「编辑」的手动引导。
     * 系统弹窗结果回调在主线程执行，任何异常都降级为温和提示。
     */
    fun requestAddQuickFillTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            // Android 10–12 没有一键添加 API：退回下拉「编辑」的手动引导
            showTileGuide = true
            return
        }
        val statusBarManager = app.getSystemService(StatusBarManager::class.java)
        if (statusBarManager == null) {
            scope.launch { snackbar.showSnackbar("当前系统不支持自动添加磁贴，请手动添加") }
            return
        }
        runCatching {
            statusBarManager.requestAddTileService(
                ComponentName(app, QuickFillTileService::class.java),
                app.getString(R.string.quick_fill_tile_label),
                android.graphics.drawable.Icon.createWithResource(
                    app,
                    R.drawable.ic_tile_quick_fill
                ),
                ContextCompat.getMainExecutor(app)
            ) { resultCode ->
                val result = when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        "「密盒速填」已加入快捷设置"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "「密盒速填」已在快捷设置中"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                        "添加被系统拒绝，请下拉状态栏点「编辑」手动添加"
                    else -> "磁贴添加结果未知，请检查快捷设置"
                }
                scope.launch { snackbar.showSnackbar(result) }
            }
        }.onFailure {
            scope.launch { snackbar.showSnackbar("无法自动添加磁贴，请下拉状态栏点「编辑」手动添加") }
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

    LaunchedEffect(auto.serverDialogOpen) {
        if (auto.serverDialogOpen) {
            serverUrlInput = auto.serverUrl
            serverTokenInput = ""
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.borderStrong,
        errorBorderColor = c.danger
    )

    Scaffold(
        containerColor = c.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.background),
                title = {
                    Text(
                        "设置",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp,
                        color = c.textPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = c.textPrimary)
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
            // 外观（行内三段切换，所见即所得，无需二级弹窗）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("外观")
                BkGroupCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("主题模式", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = c.textPrimary)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.surfaceMuted)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                val selected = themeMode == mode
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .then(
                                            if (selected && !c.isDark) Modifier.shadow(
                                                elevation = 2.dp,
                                                shape = RoundedCornerShape(9.dp),
                                                ambientColor = Color(0x12000000),
                                                spotColor = Color(0x16000000)
                                            ) else Modifier
                                        )
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (selected) (if (c.isDark) c.surfaceElevated else c.surface) else Color.Transparent)
                                        .tactileClickable(pressedScale = 0.96f, haptic = true) {
                                            vm.setThemeMode(mode)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = when (mode) {
                                            ThemeMode.SYSTEM -> "跟随系统"
                                            ThemeMode.LIGHT -> "浅色"
                                            ThemeMode.DARK -> "深色"
                                        },
                                        fontSize = 13.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) c.textPrimary else c.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 回收站（置顶显要位置，首屏直达，彻底告别翻到底部找入口）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("数据恢复")
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Delete,
                        title = "回收站",
                        subtitle = if (trashCount > 0) {
                            "共 $trashCount 项已删除条目保留 30 天，点击一键恢复或清理"
                        } else {
                            "删除的条目会在此安全保留 30 天，期间可随时恢复"
                        },
                        iconTint = c.warn,
                        iconBg = c.warnSoft,
                        onClick = { nav.navigate("trash") }
                    ) {
                        if (trashCount > 0) {
                            BkPill("$trashCount 项", PillStyle.WARN, withDot = true)
                            Spacer(Modifier.width(4.dp))
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = c.textTertiary
                        )
                    }
                }
            }

            // 安全
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("安全")
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Lock,
                        title = "密码安全体检",
                        subtitle = "本地离线扫描空密码、弱密码与跨站点复用",
                        iconTint = c.ok,
                        iconBg = c.okSoft,
                        onClick = { nav.navigate("security/audit") }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.DateRange,
                        title = "离开后自动重锁",
                        subtitle = "后台超时将清除内存密钥并返回锁屏",
                        onClick = { relockSheet = true }
                    ) {
                        BkPill(label(timeout), PillStyle.BRAND, withDot = false)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.textTertiary)
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    if (vm.biometricHardwareAvailable) {
                        SettingRow(
                            icon = Icons.Filled.Lock,
                            title = "生物识别解锁",
                            subtitle = if (biometricBound) {
                                "已绑定本机生物识别，锁屏可直接验证进入"
                            } else {
                                "关闭后每次解锁均需输入主密码"
                            },
                            onClick = null
                        ) {
                            Switch(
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
                        title = "防截屏与多任务预览",
                        subtitle = "开启后禁止截屏录屏，切后台隐藏敏感内容",
                        onClick = { vm.setAllowScreenshot(!allowScreenshot) }
                    ) {
                        Switch(
                            checked = !allowScreenshot,
                            onCheckedChange = { vm.setAllowScreenshot(!it) }
                        )
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.DateRange,
                        title = "剪贴板自动清空",
                        subtitle = "复制敏感信息后定时清除剪贴板，仅清空未变更的敏感内容",
                        onClick = { clipboardSheet = true }
                    ) {
                        BkPill(
                            clipboardLabel(clipboardClearSec),
                            if (clipboardClearSec > 0) PillStyle.BRAND else PillStyle.MUT,
                            withDot = false
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = c.textTertiary
                        )
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Lock,
                        title = "更改主密码",
                        subtitle = "仅重新包裹金库密钥，不改动现有数据",
                        onClick = { changePwDialog = true }
                    )
                }
            }

            // 系统自动填充（设备支持时才展示，避免在无 AutofillService 的设备上给出死路）
            if (autofillSupported) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BkSectionLabel("系统自动填充")
                    BkGroupCard {
                        SettingRow(
                            icon = Icons.Filled.Settings,
                            title = "系统自动填充服务",
                            subtitle = if (autofillEnabled) {
                                "已在系统启用，支持浏览器与 App 自动填充账号与 2FA"
                            } else {
                                "点击前往系统设置将「密盒」设为自动填充服务"
                            },
                            iconTint = if (autofillEnabled) c.ok else c.accent,
                            iconBg = if (autofillEnabled) c.okSoft else c.accentSoft,
                            onClick = { openAutofillSystemSettings() }
                        ) {
                            BkPill(
                                text = if (autofillEnabled) "已启用" else "未启用",
                                style = if (autofillEnabled) PillStyle.OK else PillStyle.MUT,
                                withDot = autofillEnabled
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = c.textTertiary
                            )
                        }
                        BkGroupDivider(startIndent = 62.dp)
                        SettingRow(
                            icon = Icons.Filled.Add,
                            title = "登录新站点时提示保存",
                            subtitle = "自动填充捕获新账号或改密登录时弹出确认保存页",
                            iconTint = if (autofillEnabled) c.ok else c.accent,
                            iconBg = if (autofillEnabled) c.okSoft else c.accentSoft,
                            onClick = { vm.setAutofillSavePrompt(!autofillSavePrompt) }
                        ) {
                            Switch(
                                checked = autofillSavePrompt,
                                onCheckedChange = { vm.setAutofillSavePrompt(it) }
                            )
                        }
                        BkGroupDivider(startIndent = 62.dp)
                        SettingRow(
                            icon = Icons.Filled.Lock,
                            title = "受信任浏览器与诊断",
                            subtitle = "内置 ${vm.builtInBrowserCount} 款" +
                                (if (customBrowsers.isNotEmpty()) " + 自定义 ${customBrowsers.size} 款" else "") +
                                " · 查看内联建议与状态",
                            onClick = { browserSheet = true }
                        ) {
                            if (customBrowsers.isNotEmpty()) {
                                BkPill("+${customBrowsers.size}", PillStyle.BRAND, withDot = false)
                                Spacer(Modifier.width(4.dp))
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = c.textTertiary
                            )
                        }
                    }
                }
            }

            // 快捷取密：只保留状态栏磁贴。局域网工作台入口已上移到首页顶栏，不再埋没在设置里
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("快捷取密")
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Notifications,
                        title = "状态栏速填磁贴",
                        subtitle = if (notificationsReady) {
                            "下拉状态栏点击「密盒速填」，专治国产 App 屏蔽自动填充"
                        } else {
                            "点击添加磁贴并开启通知栏接力复制权限"
                        },
                        iconTint = if (notificationsReady) c.ok else c.warn,
                        iconBg = if (notificationsReady) c.okSoft else c.warnSoft,
                        onClick = { requestAddQuickFillTile() }
                    ) {
                        when {
                            notificationsReady -> BkPill("已就绪", PillStyle.OK)
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !postNotificationsGranted -> Text(
                                text = "开启通知",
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
                                                        !granted ->
                                                            "未授予通知权限，磁贴可用但接力复制不会提醒"
                                                        ready ->
                                                            "通知权限已开启，接力复制即开即用"
                                                        else ->
                                                            "通知权限已开启，请在系统设置中允许「密盒」通知"
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            )
                            else -> BkPill("待开启", PillStyle.MUT)
                        }
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = c.textTertiary
                        )
                    }
                }
            }

            // 本地备份与恢复
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("本地备份与恢复")
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Share,
                        title = "导出加密备份",
                        subtitle = "生成 .boxkey 单文件，可用于换机或离线归档",
                        onClick = { vm.openExportDialog() }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Add,
                        title = "导入备份文件",
                        subtitle = "从 .boxkey 恢复（支持合并或覆盖导入）",
                        onClick = { launchOpenDoc() }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Add,
                        title = "从 CSV 导入账号",
                        subtitle = "支持 Chrome / Edge / Bitwarden 及通用中文表格，离线解析自动去重",
                        onClick = { launchOpenCsv() }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = "打开下载目录",
                        subtitle = "查看系统文件管理器中的默认导出位置",
                        onClick = {
                            // 部分精简 ROM 没有下载管理应用，直接 startActivity 会抛 ActivityNotFound。
                            runCatching {
                                activity?.startActivity(
                                    Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    }
                                )
                            }.onFailure {
                                Toast.makeText(app, "当前系统未安装下载管理应用", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }

            // 自动备份与服务器上传
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("自动备份（服务器）")
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.DateRange,
                        title = "每 ${AutoBackupPolicy.PERIOD_DAYS} 天自动备份",
                        subtitle = if (auto.autoEnabled) auto.nextText else "到期后在下一次主密码解锁时自动执行",
                        onClick = { vm.setAutoEnabled(!auto.autoEnabled) }
                    ) {
                        Switch(checked = auto.autoEnabled, onCheckedChange = { vm.setAutoEnabled(it) })
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Share,
                        title = "备份服务器",
                        subtitle = if (auto.serverUrl.isBlank()) {
                            "未配置 · 填写接收地址与访问令牌"
                        } else {
                            auto.serverUrl + if (auto.hasToken) "（已保存令牌）" else "（缺少令牌）"
                        },
                        onClick = { vm.openServerDialog() }
                    )
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.Filled.Lock,
                        title = "立即备份并上传",
                        subtitle = "使用主密码现场加密新备份并上传至服务器",
                        onClick = {
                            backupPw = ""
                            backupPwVisible = false
                            vm.openBackupPasswordDialog()
                        }
                    ) {
                        if (auto.autoEnabled && auto.due) {
                            BkPill("已到期", PillStyle.WARN, withDot = true)
                        } else {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = c.textTertiary
                            )
                        }
                    }
                    if (auto.lastFile != null) {
                        BkGroupDivider(startIndent = 62.dp)
                        SettingRow(
                            icon = Icons.Filled.Refresh,
                            title = "重试上传最近备份",
                            subtitle = "文件已本地加密，直接重传无需主密码",
                            onClick = { vm.retryUpload() }
                        )
                    }
                    BkGroupDivider(startIndent = 62.dp)
                    SettingRow(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = "备份状态",
                        subtitle = if (auto.localFiles.isNotEmpty()) {
                            statusText(auto) + "\n点击管理本地备份"
                        } else {
                            statusText(auto)
                        },
                        onClick = if (auto.localFiles.isNotEmpty()) {
                            { localBackupSheet = true }
                        } else {
                            null
                        },
                        trailing = {
                            if (auto.localFiles.isNotEmpty()) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = c.textTertiary
                                )
                            }
                        }
                    )
                }
            }

            // 关于
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("关于")
                BkGroupCard {
                    SettingRow(
                        icon = Icons.Filled.Settings,
                        title = "密盒 BoxKey v${vm.versionName}",
                        subtitle = "端侧 AES-256-GCM 加密 · SQLCipher 离线金库 · 零追踪",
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
                        title = "开源协议与组件致谢",
                        subtitle = "MIT License · SQLCipher、Jetpack、ZXing、OkHttp 等",
                        iconTint = c.accent,
                        iconBg = c.accentSoft,
                        onClick = { openSourceSheet = true }
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    // 开源协议与三方组件致谢面板
    if (openSourceSheet) {
        val ossCredits = remember {
            listOf(
                "SQLCipher for Android" to "BSD-3-Clause · SQLite 全库 AES-256 静态加密",
                "AndroidX Jetpack" to "Apache-2.0 · Compose / Room / Biometric / CameraX / Autofill",
                "ZXing Core" to "Apache-2.0 · 纯离线二维码编码与解码",
                "OkHttp" to "Apache-2.0 · 连通性测试与自建备份 HTTPS 上传",
                "Inter & JetBrains Mono" to "SIL OFL 1.1 · UI 字体与等宽凭据字体"
            )
        }
        ModalBottomSheet(
            onDismissRequest = { openSourceSheet = false },
            containerColor = c.surface
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "开源协议与组件致谢",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        "密盒 BoxKey 以 MIT License 开源发布。本应用不内置任何统计 SDK、广告或云端托管服务，所有密码与 2FA 密钥均仅保存在本机硬件安全模块包裹的加密数据库中。",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = c.textSecondary
                    )
                }
                BkGroupCard {
                    ossCredits.forEachIndexed { index, (name, desc) ->
                        if (index > 0) BkGroupDivider(startIndent = 16.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary
                            )
                            Text(
                                text = desc,
                                fontSize = 12.sp,
                                color = c.textSecondary
                            )
                        }
                    }
                }
                Text(
                    "完整许可证全文见代码仓库根目录 LICENSE 与 THIRD_PARTY_LICENSES.md。",
                    fontSize = 11.5.sp,
                    color = c.textTertiary
                )
            }
        }
    }

    // 重锁超时底部面板（统一圆勾卡片样式）
    if (relockSheet) {
        ModalBottomSheet(
            onDismissRequest = { relockSheet = false },
            containerColor = c.surface
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("离开后自动重锁", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
                    Text(
                        "应用切至后台超过设定时间后，自动清空内存密钥并返回锁屏。",
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                }
                BkGroupCard {
                    SettingsStore.OPTIONS.forEachIndexed { index, sec ->
                        if (index > 0) BkGroupDivider(startIndent = 16.dp)
                        val selected = timeout == sec
                        SheetOptionRow(
                            title = when (sec) {
                                0 -> "永不（不推荐）"
                                30 -> "30 秒"
                                60 -> "1 分钟"
                                120 -> "2 分钟"
                                300 -> "5 分钟"
                                else -> "${sec}秒"
                            },
                            selected = selected,
                            onClick = {
                                vm.setRelockTimeout(sec)
                                relockSheet = false
                            }
                        )
                    }
                }
            }
        }
    }

    // 剪贴板自动清空底部面板（统一圆勾卡片样式）
    if (clipboardSheet) {
        ModalBottomSheet(
            onDismissRequest = { clipboardSheet = false },
            containerColor = c.surface
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("剪贴板自动清空", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
                    Text(
                        "复制敏感信息后开始倒计时，仅当剪贴板内容仍未被修改时才自动清空。",
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                }
                BkGroupCard {
                    SettingsStore.CLIPBOARD_CLEAR_OPTIONS.forEachIndexed { index, sec ->
                        if (index > 0) BkGroupDivider(startIndent = 16.dp)
                        val selected = clipboardClearSec == sec
                        SheetOptionRow(
                            title = when (sec) {
                                0 -> "关闭（不自动清空）"
                                30 -> "30 秒后清空"
                                60 -> "1 分钟后清空"
                                else -> "${sec} 秒后清空"
                            },
                            selected = selected,
                            onClick = {
                                vm.setClipboardClearSec(sec)
                                clipboardSheet = false
                            }
                        )
                    }
                }
            }
        }
    }

    // 本地自动备份管理（查看 / 直接恢复 / 删除）
    if (localBackupSheet) {
        ModalBottomSheet(
            onDismissRequest = { localBackupSheet = false },
            containerColor = c.surface
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "本地自动备份",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
                Text(
                    "共 ${auto.localFiles.size} 份 · 恢复仍需输入备份主密码并选择合并或覆盖",
                    fontSize = 12.5.sp,
                    color = c.textSecondary
                )
                if (auto.localFiles.isEmpty()) {
                    Text(
                        "暂无本地备份",
                        fontSize = 13.sp,
                        color = c.textTertiary,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    BkGroupCard {
                        auto.localFiles.forEachIndexed { index, item ->
                            if (index > 0) BkGroupDivider(startIndent = 14.dp)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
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
                                        "${fmtTime(item.modifiedAt)} · ${formatSize(item.sizeBytes)}",
                                        fontSize = 12.sp,
                                        color = c.textSecondary
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        localBackupSheet = false
                                        vm.importLocalAutoBackup(item.name)
                                    }
                                ) { Text("恢复", color = c.accent, fontWeight = FontWeight.SemiBold) }
                                TextButton(
                                    onClick = { pendingDeleteLocal = item.name }
                                ) { Text("删除", color = c.danger, fontWeight = FontWeight.Medium) }
                            }
                        }
                    }
                }
            }
        }
    }

    // 受信任浏览器与自动填充诊断（内联建议只对受信任浏览器的 HTTPS 站点直出）
    if (browserSheet) {
        val inlineSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ModalBottomSheet(
            onDismissRequest = { browserSheet = false },
            containerColor = c.surface
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "受信任浏览器与诊断",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        "仅受信任浏览器的 HTTPS 站点才免确认直出，防止恶意 App 内嵌 WebView 钓鱼。",
                        fontSize = 12.5.sp,
                        color = c.textSecondary,
                        lineHeight = 18.sp
                    )
                }

                // 区块 A：三行诊断状态
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BkSectionLabel("自动填充诊断")
                    BkGroupCard {
                        DiagnosticRow(title = "系统服务状态") {
                            BkPill(
                                if (autofillEnabled) "已启用" else "未启用",
                                if (autofillEnabled) PillStyle.OK else PillStyle.WARN
                            )
                        }
                        BkGroupDivider(startIndent = 16.dp)
                        DiagnosticRow(title = "键盘内联建议（Android 11+）") {
                            BkPill(
                                if (inlineSupported) "已支持" else "需 Android 11+",
                                if (inlineSupported) PillStyle.OK else PillStyle.MUT
                            )
                        }
                        BkGroupDivider(startIndent = 16.dp)
                        DiagnosticRow(
                            title = "内置受信任浏览器",
                            note = "仅这些浏览器的 HTTPS 站点才免确认直出；普通 App 内嵌 WebView 上报的域名一律需手动确认。"
                        ) {
                            BkPill("${vm.builtInBrowserCount} 款", PillStyle.BRAND, withDot = false)
                        }
                    }
                }

                // 区块 B：自定义受信任浏览器（加包名 / 移除）
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BkSectionLabel("自定义受信任浏览器")
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        OutlinedTextField(
                            value = browserInput,
                            onValueChange = {
                                browserInput = it
                                if (browserInputError != null) browserInputError = null
                            },
                            placeholder = { Text("输入包名，如 com.my.browser") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            isError = browserInputError != null,
                            supportingText = browserInputError?.let { err -> ({ Text(err) }) },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                val err = vm.addCustomBrowser(browserInput)
                                browserInputError = err
                                if (err == null) browserInput = ""
                            },
                            enabled = browserInput.isNotBlank(),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            Text(
                                "添加",
                                color = if (browserInput.isNotBlank()) c.accent else c.textTertiary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    // 自定义包名等于把该进程当作浏览器进程，滥用会让钓鱼 App 内嵌 WebView 骗取直出填充
                    Text(
                        "安全提示：仅添加您完全信任的浏览器包名，切勿添加普通应用，以防伪造站点触发自动填充。",
                        fontSize = 11.5.sp,
                        color = c.warn,
                        lineHeight = 16.5.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    if (customBrowsers.isEmpty()) {
                        Text(
                            "暂无自定义浏览器；如使用小众浏览器未自动识别，可在此添加包名",
                            fontSize = 12.sp,
                            color = c.textTertiary,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    } else {
                        BkGroupCard {
                            customBrowsers.sorted().forEachIndexed { index, pkg ->
                                if (index > 0) BkGroupDivider(startIndent = 14.dp)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        pkg,
                                        fontSize = 12.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { vm.removeCustomBrowser(pkg) }) {
                                        Text("移除", color = c.danger, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 确认导入 CSV（离线解析结果 + 分组 / 2FA 开关）
    csvImport.result?.let { parsed ->
        val newCount = (parsed.rows.size - csvImport.duplicateCount).coerceAtLeast(0)
        AlertDialog(
            onDismissRequest = { vm.dismissCsvImport() },
            containerColor = c.surface,
            title = { Text("确认导入 CSV", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BkPill("识别格式：${parsed.format.label}", PillStyle.BRAND, withDot = false)
                    Text(
                        buildString {
                            append("共解析 ${parsed.rows.size} 条账号，预计新增 $newCount 条")
                            if (csvImport.duplicateCount > 0) {
                                append("（将自动跳过 ${csvImport.duplicateCount} 条重复）")
                            }
                            if (parsed.skippedNonLogin > 0) {
                                append("；已忽略 ${parsed.skippedNonLogin} 条非登录条目")
                            }
                        },
                        fontSize = 13.sp,
                        color = c.textSecondary,
                        lineHeight = 18.sp
                    )
                    if (csvImport.folderCount > 0) {
                        CsvToggleRow(
                            title = "按文件夹自动创建分组（${csvImport.folderCount} 个）",
                            checked = csvImport.createGroups,
                            onCheckedChange = { vm.setCsvCreateGroups(it) }
                        )
                    }
                    if (csvImport.totpCount > 0) {
                        CsvToggleRow(
                            title = "同时导入附带的 2FA 密钥（${csvImport.totpCount} 条）",
                            checked = csvImport.importTotps,
                            onCheckedChange = { vm.setCsvImportTotps(it) }
                        )
                    }
                    csvImport.error?.let { err ->
                        Text(err, fontSize = 12.5.sp, color = c.danger)
                    }
                    if (csvImport.busy) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                            Spacer(Modifier.width(8.dp))
                            Text("正在导入…", fontSize = 12.5.sp, color = c.textSecondary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.confirmCsvImport() },
                    enabled = !csvImport.busy && newCount > 0
                ) {
                    Text(
                        if (newCount > 0) "开始导入" else "全部已存在",
                        color = if (newCount > 0) c.accent else c.textTertiary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton({ vm.dismissCsvImport() }, enabled = !csvImport.busy) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    // 删除本地备份二次确认
    pendingDeleteLocal?.let { name ->
        AlertDialog(
            onDismissRequest = { pendingDeleteLocal = null },
            containerColor = c.surface,
            title = { Text("删除本地备份？", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Text(
                    "将永久删除 $name，该操作无法撤销。",
                    fontSize = 13.sp,
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteLocal = null
                        vm.deleteLocalAutoBackup(name)
                    }
                ) { Text("删除", color = c.danger, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton({ pendingDeleteLocal = null }) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    // 更改主密码
    if (changePwDialog) {
        var old by remember { mutableStateOf("") }
        var new by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var showOld by remember { mutableStateOf(false) }
        var showNew by remember { mutableStateOf(false) }
        var showConfirm by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { changePwDialog = false },
            containerColor = c.surface,
            title = { Text("更改主密码", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecretField(
                        value = old,
                        onValueChange = { old = it },
                        label = "当前主密码",
                        colors = fieldColors,
                        revealed = showOld,
                        onToggleReveal = { showOld = !showOld }
                    )
                    SecretField(
                        value = new,
                        onValueChange = { new = it },
                        label = "新主密码（至少 8 位）",
                        colors = fieldColors,
                        revealed = showNew,
                        onToggleReveal = { showNew = !showNew }
                    )
                    SecretField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        label = "确认新主密码",
                        colors = fieldColors,
                        revealed = showConfirm,
                        onToggleReveal = { showConfirm = !showConfirm }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.changeMasterPassword(old, new, confirm) { ok ->
                            if (ok) changePwDialog = false
                        }
                    },
                    enabled = old.isNotEmpty() && new.isNotEmpty() && confirm.isNotEmpty()
                ) { Text("确定", color = c.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton({ changePwDialog = false }) { Text("取消", color = c.textSecondary) }
            }
        )
    }

    // 导出确认
    if (export.dialogOpen) {
        var pw by remember { mutableStateOf("") }
        var showPw by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { vm.dismissExportDialog() },
            containerColor = c.surface,
            title = { Text("导出加密备份", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "备份文件将使用当前主密码加密，默认保存到系统下载目录。",
                        fontSize = 13.sp,
                        color = c.textSecondary
                    )
                    SecretField(
                        value = pw,
                        onValueChange = { pw = it },
                        label = "主密码",
                        colors = fieldColors,
                        revealed = showPw,
                        onToggleReveal = { showPw = !showPw },
                        isError = export.error != null,
                        supportingText = export.error?.let { err -> ({ Text(err) }) }
                    )
                    if (export.busy) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                            Spacer(Modifier.width(8.dp))
                            Text("正在生成加密备份…", fontSize = 12.5.sp, color = c.textSecondary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.startExport(pw) },
                    enabled = pw.isNotEmpty() && !export.busy
                ) { Text("生成备份", color = c.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton({ vm.dismissExportDialog() }, enabled = !export.busy) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    // 导入输入密码
    if (import.pickedJson != null && import.verified == null) {
        var pw by remember { mutableStateOf("") }
        var showPw by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { vm.dismissImport() },
            containerColor = c.surface,
            title = { Text("导入备份", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "请输入导出该备份文件时使用的主密码：",
                        fontSize = 13.sp,
                        color = c.textSecondary
                    )
                    SecretField(
                        value = pw,
                        onValueChange = { pw = it },
                        label = "备份主密码",
                        colors = fieldColors,
                        revealed = showPw,
                        onToggleReveal = { showPw = !showPw },
                        isError = import.error != null,
                        supportingText = import.error?.let { err -> ({ Text(err) }) }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.tryImport(pw) },
                    enabled = pw.isNotEmpty() && !import.busy
                ) { Text("解密校验", color = c.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton({ vm.dismissImport() }, enabled = !import.busy) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    // 导入二次确认（合并 / 覆盖双模式）
    import.verified?.let { (summary, _) ->
        val mode = import.mode
        AlertDialog(
            onDismissRequest = { vm.dismissImport() },
            containerColor = c.surface,
            title = { Text("确认导入备份", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "备份包含 ${summary.accounts} 个账号、${summary.aiConfigs} 个 AI 配置、" +
                            "${summary.prompts} 条提示词、${summary.totps} 个 2FA。",
                        fontSize = 13.sp,
                        color = c.textSecondary
                    )
                    ImportModeOption(
                        selected = mode == BackupManager.ImportMode.MERGE,
                        title = "合并导入（推荐）",
                        subtitle = "保留当前金库数据，自动跳过重复条目",
                        accent = c.accent,
                        onClick = { vm.setImportMode(BackupManager.ImportMode.MERGE) }
                    )
                    ImportModeOption(
                        selected = mode == BackupManager.ImportMode.OVERWRITE,
                        title = "整库覆盖",
                        subtitle = "清空当前全部数据并替换，无法撤销",
                        accent = c.danger,
                        onClick = { vm.setImportMode(BackupManager.ImportMode.OVERWRITE) }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.confirmImport() },
                    enabled = !import.busy
                ) {
                    Text(
                        if (mode == BackupManager.ImportMode.MERGE) "开始合并" else "覆盖全部数据",
                        color = if (mode == BackupManager.ImportMode.MERGE) c.accent else c.danger,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton({ vm.dismissImport() }, enabled = !import.busy) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    // 服务器配置
    if (auto.serverDialogOpen) {
        AlertDialog(
            onDismissRequest = { vm.dismissServerDialog() },
            containerColor = c.surface,
            title = { Text("备份服务器", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "填写 HTTPS 接收地址与访问令牌。上传内容均为端侧主密码密文。",
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                    OutlinedTextField(
                        value = serverUrlInput,
                        onValueChange = { serverUrlInput = it },
                        label = { Text("接收地址") },
                        placeholder = { Text("https://example.com/boxkey/upload") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serverTokenInput,
                        onValueChange = { serverTokenInput = it },
                        label = { Text("访问令牌") },
                        placeholder = {
                            Text(if (auto.hasToken) "留空则保留已保存的令牌" else "粘贴服务器访问令牌")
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
                TextButton(onClick = { vm.saveServer(serverUrlInput, serverTokenInput.ifBlank { null }) }) {
                    Text("保存", color = c.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton({ vm.dismissServerDialog() }) { Text("取消", color = c.textSecondary) }
            }
        )
    }

    // 立即备份并上传
    if (auto.passwordDialogOpen) {
        AlertDialog(
            onDismissRequest = { vm.dismissBackupPasswordDialog() },
            containerColor = c.surface,
            title = { Text("立即备份并上传", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (auto.serverUrl.isNotBlank() && auto.hasToken) {
                            "将生成一份新的加密备份并上传到已配置的服务器。"
                        } else {
                            "尚未配置服务器（地址或令牌缺失），本次只会生成本地自动备份。"
                        },
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                    SecretField(
                        value = backupPw,
                        onValueChange = { backupPw = it },
                        label = "主密码",
                        colors = fieldColors,
                        revealed = backupPwVisible,
                        onToggleReveal = { backupPwVisible = !backupPwVisible }
                    )
                    if (auto.busy) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                            Spacer(Modifier.width(8.dp))
                            Text("正在生成并上传…", fontSize = 12.5.sp, color = c.textSecondary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.backupNow(backupPw) {} },
                    enabled = !auto.busy && backupPw.isNotEmpty()
                ) { Text("备份并上传", color = c.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton({ vm.dismissBackupPasswordDialog() }, enabled = !auto.busy) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    // Android 10–12：系统没有一键添加 API，给出下拉「编辑」拖入磁贴的清晰引导
    if (showTileGuide) {
        AlertDialog(
            onDismissRequest = { showTileGuide = false },
            containerColor = c.surface,
            title = {
                Text("手动添加速填磁贴", fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "当前系统需要手动把「密盒速填」放进快捷开关区：",
                        fontSize = 13.sp,
                        color = c.textSecondary,
                        lineHeight = 19.sp
                    )
                    Text(
                        "1. 下拉通知栏，再下拉一次展开全部快捷开关；\n" +
                            "2. 点击「编辑」（铅笔图标）；\n" +
                            "3. 在可用磁贴中找到「密盒速填」，按住拖入快捷开关区；\n" +
                            "4. 点击「完成」保存。",
                        fontSize = 13.sp,
                        color = c.textPrimary,
                        lineHeight = 21.sp
                    )
                    Text(
                        "添加后，下拉状态栏点一下磁贴即可搜索并接力复制密码，无需切回密盒。",
                        fontSize = 12.sp,
                        color = c.textTertiary,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                TextButton({ showTileGuide = false }) {
                    Text("知道了", color = c.accent, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

private fun label(sec: Int): String = when (sec) {
    0 -> "永不"
    30 -> "30 秒"
    60 -> "1 分钟"
    120 -> "2 分钟"
    300 -> "5 分钟"
    else -> "${sec}秒"
}

/** 剪贴板自动清空当前值的紧凑展示（Pill 用）。 */
private fun clipboardLabel(sec: Int): String = when (sec) {
    0 -> "关闭"
    30 -> "30 秒"
    60 -> "1 分钟"
    else -> "${sec}秒"
}

/** Android 13+ 的 POST_NOTIFICATIONS 是否已授予；更低版本无此运行时权限，视为已授予。 */
private fun hasPostNotificationsPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

private fun fmtTime(at: Long?): String =
    at?.takeIf { it > 0 }?.let {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(it))
    } ?: "从未"

private fun statusText(auto: SettingsViewModel.AutoBackupUi): String {
    val base = "上次成功：${fmtTime(auto.lastSuccessAt)} · 本地备份 ${auto.localCount} 份"
    val err = auto.lastError
    return if (err.isNullOrBlank()) base else "$base\n最近问题：$err"
}

/** 字节数 → 便于阅读的大小（KB 取整，与备份完成提示口径一致）。 */
private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.CHINA, "%.1f MB", bytes / 1024.0 / 1024.0)
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

/** 统一的机密输入框：默认掩码，右侧眼睛切换明文，降低长主密码输错概率。 */
@Composable
private fun SecretField(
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
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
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
                    contentDescription = if (revealed) "隐藏密码" else "显示密码",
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
private fun ImportModeOption(
    selected: Boolean,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.07f) else Color.Transparent)
            .border(1.dp, if (selected) accent else c.border, RoundedCornerShape(12.dp))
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

@Composable
private fun SheetOptionRow(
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
        if (selected) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(c.accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "已选中",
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
private fun DiagnosticRow(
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
private fun CsvToggleRow(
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
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)?,
    iconTint: Color? = null,
    iconBg: Color? = null,
    trailing: @Composable () -> Unit = {
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = BkTheme.colors.textTertiary
        )
    }
) {
    val c = BkTheme.colors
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
