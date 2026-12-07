package com.boxkey.vault.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpCode
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.AccountPlatformGrouper
import com.boxkey.vault.data.AccountSibling
import com.boxkey.vault.data.LinkedTotpMatch
import com.boxkey.vault.data.LinkedTotpMatchReason
import com.boxkey.vault.data.db.PasswordHistory
import com.boxkey.vault.findMainActivity
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkCopyButton
import com.boxkey.vault.ui.components.BkDangerBlock
import com.boxkey.vault.ui.components.BkFieldRow
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkOpenExternalGlyph
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkPinButton
import com.boxkey.vault.ui.components.BkSearchField
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupPill
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.components.TagPill
import com.boxkey.vault.ui.theme.BkAdaptiveBottomSheet
import com.boxkey.vault.ui.theme.BkAdaptiveDialog
import com.boxkey.vault.ui.theme.BkAdaptiveSnackbarHost
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.MarathonCardStrip
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.MarathonListItemRow
import com.boxkey.vault.ui.theme.MarathonReveal
import com.boxkey.vault.ui.theme.MarathonRevealMode
import com.boxkey.vault.ui.theme.MarathonScrambleText
import com.boxkey.vault.ui.theme.MarathonSplitBadge
import com.boxkey.vault.ui.theme.MarathonVaultCard
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.util.PinyinSearch
import com.boxkey.vault.util.UrlUtils
import com.boxkey.vault.vault.ExportDirectoryManager
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 账号详情：分组卡片、平滑密码显隐、一键态变复制与触觉反馈。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountDetailScreen(vault: VaultSession, accountId: Long, nav: NavController) {
    val vm: AccountDetailViewModel = viewModel(factory = AccountDetailViewModel.factory(vault))
    val ui by vm.ui.collectAsState()
    val csvExport by vm.csvExport.collectAsState()
    val csvExportDirUri by vm.csvExportDirUri.collectAsState()
    val biometricBound by vm.biometricBound.collectAsState()
    val feedback by vm.feedback.collectAsState()
    val c = BkTheme.colors

    val context = LocalContext.current
    val activity = context.findMainActivity()
    val app = context.applicationContext as BoxKeyApp
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeAccountId by rememberSaveable(accountId) { mutableLongStateOf(accountId) }
    var showPw by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showSiblingPicker by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var showBatchExportPicker by remember { mutableStateOf(false) }

    LaunchedEffect(activeAccountId) {
        showPw = false
        vm.load(activeAccountId)
    }
    LaunchedEffect(ui.deleted) { if (ui.deleted) nav.popBackStack() }

    // 离开详情页时无条件复位重锁豁免，避免导出流程被打断导致永久免锁
    DisposableEffect(Unit) {
        onDispose { app.container.backupOperationActive.value = false }
    }
    LaunchedEffect(csvExport.authDialogOpen, csvExport.pendingSafCsv, csvExport.busy, showBatchExportPicker) {
        app.container.backupOperationActive.value =
            csvExport.authDialogOpen || csvExport.pendingSafCsv != null || csvExport.busy || showBatchExportPicker
    }
    LaunchedEffect(feedback) {
        feedback?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearFeedback()
        }
    }
    LaunchedEffect(csvExport.pendingSafCsv) {
        val pending = csvExport.pendingSafCsv ?: return@LaunchedEffect
        if (activity == null) {
            vm.writePendingSafCsvTo(null)
            return@LaunchedEffect
        }
        activity.launchSafCreate(
            displayName = pending.first,
            mimeType = ExportDirectoryManager.MIME_CSV,
            initialUri = ExportDirectoryManager.toInitialDocumentUri(csvExportDirUri)
        ) { uri ->
            vm.writePendingSafCsvTo(uri)
        }
    }

    fun launchPickCsvDir() {
        if (activity == null) {
            scope.launch { snackbarHostState.showSnackbar("无法获取文件夹选择器") }
            return
        }
        activity.launchSafOpenTree(ExportDirectoryManager.toInitialDocumentUri(csvExportDirUri)) { uri ->
            vm.onCsvExportDirSelected(uri)
        }
    }

    // 无浏览器 / 无匹配 Activity 时只温和提示，绝不把异常抛给用户。
    fun openWebsite(url: String) {
        val launched = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.isSuccess
        if (!launched) {
            scope.launch { snackbarHostState.showSnackbar("无法打开该网址") }
        }
    }

    val d = ui.data
    val isMarathon = BkTheme.isMarathon
    val scaffoldBg = if (isMarathon) androidx.compose.ui.graphics.Color.Transparent else c.background
    Scaffold(
        containerColor = scaffoldBg,
        snackbarHost = { BkAdaptiveSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scaffoldBg),
                title = { },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = c.textPrimary)
                    }
                },
                actions = {
                    BkPinButton(
                        pinned = d?.entry?.pinned == true,
                        onClick = { vm.togglePin() }
                    )
                    Spacer(Modifier.width(4.dp))
                    // CSV 导出：单账号直接触发导出；同平台多账号展开下拉菜单（只导当前 / 批量勾选导出）
                    if (d != null) {
                        val hasSiblings = ui.siblings.size >= 2
                        Box {
                            if (isMarathon) {
                                MarathonKeycap(
                                    label = if (hasSiblings) "CSV ▾" else "CSV",
                                    onClick = {
                                        if (hasSiblings) {
                                            showExportMenu = true
                                        } else {
                                            vm.requestCsvExport(listOf(d.entry.id))
                                        }
                                    }
                                )
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = c.surfaceMuted,
                                    modifier = Modifier.tactileClickable(pressedScale = 0.94f, haptic = true) {
                                        if (hasSiblings) {
                                            showExportMenu = true
                                        } else {
                                            vm.requestCsvExport(listOf(d.entry.id))
                                        }
                                    }
                                ) {
                                    Row(
                                        Modifier.padding(
                                            start = 11.dp,
                                            end = if (hasSiblings) 7.dp else 11.dp,
                                            top = 7.dp,
                                            bottom = 7.dp
                                        ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "导出 CSV",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = c.textPrimary
                                        )
                                        if (hasSiblings) {
                                            Icon(
                                                imageVector = Icons.Filled.KeyboardArrowDown,
                                                contentDescription = "展开导出选项",
                                                tint = c.textSecondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            DropdownMenu(
                                expanded = showExportMenu,
                                onDismissRequest = { showExportMenu = false },
                                containerColor = c.surface,
                                shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                                border = if (isMarathon) BorderStroke(1.dp, c.borderStrong) else null
                            ) {
                                val currentIdentifier = AccountPlatformGrouper.accountIdentifier(d.entry)
                                    .ifBlank { d.entry.title }
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = "只导出当前账号",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = c.textPrimary
                                            )
                                            Text(
                                                text = currentIdentifier,
                                                fontSize = 11.5.sp,
                                                color = c.textTertiary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    },
                                    onClick = {
                                        showExportMenu = false
                                        vm.requestCsvExport(listOf(d.entry.id))
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = "批量导出同平台账号",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = c.textPrimary
                                            )
                                            Text(
                                                text = "共 ${ui.siblings.size} 个账号 · 可搜索勾选",
                                                fontSize = 11.5.sp,
                                                color = c.textTertiary
                                            )
                                        }
                                    },
                                    onClick = {
                                        showExportMenu = false
                                        vm.refreshCsvExportDirValidity()
                                        showBatchExportPicker = true
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    if (isMarathon) {
                        Box(Modifier.padding(end = 12.dp)) {
                            MarathonKeycap(
                                label = "编辑",
                                highlighted = true,
                                onClick = { nav.navigate("account/edit?accountId=$activeAccountId") }
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.accentSoft,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .tactileClickable(pressedScale = 0.94f) {
                                    nav.navigate("account/edit?accountId=$activeAccountId")
                                }
                        ) {
                            Text(
                                "编辑",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            )
        }
    ) { inner ->
        if (d == null) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = c.accent)
            }
        } else {
            Column(
                Modifier
                    .padding(inner)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 英雄区
                if (isMarathon) {
                    MarathonReveal(mode = MarathonRevealMode.WIPE, replayKey = activeAccountId) {
                        MarathonVaultCard(
                            strip = if (d.entry.pinned) MarathonCardStrip.VOLT else MarathonCardStrip.WHITE,
                            active = d.entry.pinned,
                            code = if (d.entry.pinned) "ACC // PINNED_RECORD" else "ACC // VAULT_RECORD",
                            badge = { MarathonSplitBadge(label = "VAULT", pixelGlyphSeed = 0) },
                            bodyPadding = 14.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BkAvatar(d.entry.title, size = 50.dp, pinned = d.entry.pinned)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    MarathonScrambleText(
                                        text = d.entry.title,
                                        replayKey = activeAccountId,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = c.textPrimary
                                    )
                                    val subHero = d.entry.username.takeIf { it.isNotBlank() } ?: d.entry.email.orEmpty()
                                    if (subHero.isNotBlank()) {
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = subHero,
                                            fontSize = 12.sp,
                                            fontFamily = c.monoFamily,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BkAvatar(d.entry.title, size = 56.dp, pinned = d.entry.pinned)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                d.entry.title,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                color = c.textPrimary
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                d.entry.username.ifBlank { "账号条目" },
                                fontSize = 13.sp,
                                color = c.textSecondary
                            )
                        }
                    }
                }

                // 同平台多账号快切胶囊 + 弹窗搜索滚动选择（无需退出重进，多号也能秒选）
                AnimatedVisibility(
                    visible = ui.siblings.size >= 2,
                    enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                    exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
                ) {
                    SiblingAccountSwitcherBar(
                        siblings = ui.siblings,
                        activeId = activeAccountId,
                        onSelect = { targetId ->
                            if (targetId != activeAccountId) {
                                activeAccountId = targetId
                            }
                        },
                        onOpenPicker = { showSiblingPicker = true }
                    )
                }

                if (ui.groupName != null || d.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        ui.groupName?.let { GroupPill(it) }
                        d.tags.forEach { TagPill(it.name) }
                    }
                }

                // 核心凭据卡片
                BkGroupCard {
                    BkFieldRow(
                        label = "用户名",
                        value = d.entry.username,
                        onCopy = { vm.copy("用户名", d.entry.username) }
                    )
                    BkGroupDivider()
                    BkFieldRow(
                        label = "密码",
                        value = d.entry.password,
                        revealed = showPw,
                        maskedText = "••••••••••••",
                        onToggleReveal = { showPw = !showPw },
                        mono = true,
                        onCopy = { vm.copy("密码", d.entry.password) }
                    )
                }

                // 历史密码记录（v10）：默认折叠，仅当确有记录时出现，紧贴核心凭据下方
                if (d.passwordHistory.isNotEmpty()) {
                    PasswordHistoryCard(
                        history = d.passwordHistory,
                        onCopy = { vm.copy("历史密码", it) },
                        onDelete = { vm.deletePasswordHistory(it) },
                        onClearAll = { vm.clearPasswordHistory() }
                    )
                }

                // 关联 2FA 验证码（内嵌实时码，最多 3 条）
                // 仅在有话说时才启动 200ms 心跳：没有关联 2FA 的账号零定时器开销。
                if (ui.linkedTotps.isNotEmpty()) {
                    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            nowMs = System.currentTimeMillis()
                            delay(200)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel(
                            if (ui.linkedTotps.size > 1) {
                                "关联 2FA 验证码（${ui.linkedTotps.size}）"
                            } else {
                                "关联 2FA 验证码"
                            }
                        )
                        BkGroupCard {
                            ui.linkedTotps.forEachIndexed { i, match ->
                                if (i > 0) BkGroupDivider()
                                LinkedTotpRow(
                                    match = match,
                                    nowMs = nowMs,
                                    onCopy = { code, totpId -> vm.copyTotp(code, totpId) }
                                )
                            }
                        }
                    }
                }

                // 关联联系方式与网址
                val extrasList = buildList<Pair<String, String>> {
                    d.entry.email?.takeIf { it.isNotBlank() }?.let { add("邮箱" to it) }
                    d.entry.phone?.takeIf { it.isNotBlank() }?.let { add("手机号" to it) }
                    d.entry.websiteUrl?.takeIf { it.isNotBlank() }?.let { add("网址" to it) }
                }
                if (extrasList.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel("联系与站点")
                        BkGroupCard {
                            extrasList.forEachIndexed { i, (label, value) ->
                                if (i > 0) BkGroupDivider()
                                val launchUrl = remember(value) { UrlUtils.normalizeLaunchUrl(value) }
                                // 只有「网址」行且规范化成功时才多出一枚「打开」快捷按钮，其余行形状不变。
                                val openUrlAction: (@Composable () -> Unit)? =
                                    if (label == "网址") {
                                        launchUrl?.let { url ->
                                            {
                                                Row(
                                                    Modifier
                                                        .clip(RoundedCornerShape(9.dp))
                                                        .background(c.accentSoft)
                                                        .tactileClickable(pressedScale = 0.92f, haptic = true) {
                                                            openWebsite(url)
                                                        }
                                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    BkOpenExternalGlyph(
                                                        tint = c.accent,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                    Text(
                                                        text = "打开",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = c.accent
                                                    )
                                                }
                                                // 与右侧复制按钮之间留 2.dp，避免两个按钮贴在一起。
                                                Spacer(Modifier.width(2.dp))
                                            }
                                        }
                                    } else {
                                        null
                                    }
                                BkFieldRow(
                                    label = label,
                                    value = value,
                                    mono = label == "网址",
                                    onCopy = { vm.copy(label, value) },
                                    extraAction = openUrlAction
                                )
                            }
                        }
                    }
                }

                // 自定义字段：敏感字段默认遮蔽（眼睛临时查看），非敏感字段保持明文
                if (d.customFields.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel("自定义字段（${d.customFields.size}）")
                        BkGroupCard {
                            d.customFields.forEachIndexed { i, f ->
                                if (i > 0) BkGroupDivider()
                                if (f.sensitive) {
                                    // 每条敏感字段独立控制显隐，绝不互相牵连
                                    var revealed by remember(f.id) { mutableStateOf(false) }
                                    BkFieldRow(
                                        label = "${f.name} · 敏感",
                                        value = f.value,
                                        revealed = revealed,
                                        maskedText = "••••••••••••",
                                        onToggleReveal = { revealed = !revealed },
                                        mono = true,
                                        onCopy = { vm.copy(f.name, f.value) }
                                    )
                                } else {
                                    BkFieldRow(
                                        label = f.name,
                                        value = f.value,
                                        onCopy = { vm.copy(f.name, f.value) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 备注
                d.entry.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel("备注")
                        BkGroupCard {
                            BkFieldRow(
                                label = "说明",
                                value = notes,
                                onCopy = { vm.copy("备注", notes) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                BkDangerBlock(
                    title = "移入回收站",
                    desc = "「${d.entry.title}」将移入回收站保留 30 天，期间可在首页顶栏或设置中的「回收站」恢复。",
                    buttonText = "移入回收站",
                    onButton = { confirmDelete = true }
                )
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    if (showSiblingPicker && ui.siblings.size >= 2) {
        SiblingAccountPickerSheet(
            siblings = ui.siblings,
            activeId = activeAccountId,
            onSelect = { targetId ->
                if (targetId != activeAccountId) {
                    activeAccountId = targetId
                }
                showSiblingPicker = false
            },
            onDismiss = { showSiblingPicker = false }
        )
    }

    if (showBatchExportPicker && ui.siblings.size >= 2) {
        BatchCsvExportPickerSheet(
            siblings = ui.siblings,
            csvDirUri = csvExportDirUri,
            csvDirValid = csvExport.csvDirValid,
            onPickExportDir = ::launchPickCsvDir,
            onConfirmSelection = { chosenIds ->
                showBatchExportPicker = false
                vm.requestCsvExport(chosenIds)
            },
            onDismiss = { showBatchExportPicker = false }
        )
    }

    if (csvExport.authDialogOpen && csvExport.targetIds.isNotEmpty()) {
        CsvExportAuthDialog(
            ui = csvExport,
            biometricBound = biometricBound,
            csvDirUri = csvExportDirUri,
            onPickExportDir = ::launchPickCsvDir,
            onClearExportDir = vm::clearCsvExportDir,
            onVerifyBiometric = {
                if (activity != null) {
                    vm.verifyBiometricAndExportCsv(activity)
                } else {
                    vm.switchCsvAuthToPassword()
                }
            },
            onSwitchToPassword = vm::switchCsvAuthToPassword,
            onVerifyPassword = vm::verifyPasswordAndExportCsv,
            onDismiss = vm::dismissCsvExportDialog
        )
    }

    if (confirmDelete && d != null) {
        BkAdaptiveDialog(
            onDismissRequest = { confirmDelete = false },
            title = "移入回收站？",
            code = "VAULT // TRASH",
            danger = true,
            confirmText = "移入回收站",
            onConfirm = { vm.delete(); confirmDelete = false },
            dismissText = "取消"
        ) {
            Text(
                "「${d.entry.title}」将移入回收站保留 30 天，到期后自动彻底清除。",
                color = c.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp
            )
        }
    }
}

/* ============ 同平台账号原地快切栏 + 搜索滚动选择弹窗 ============ */

/**
 * 同平台存在多个账号时展示的横向快切条：
 * - 顶部栏展示数量与「全部 / 搜索」按钮，多号时可一键打开带实时拼音搜索与纵向滚动的选择面板；
 * - 下方横向胶囊适合 2～4 个常用号直接单手点切，且在弹窗切换后自动滚至当前选中胶囊。
 */
@Composable
private fun SiblingAccountSwitcherBar(
    siblings: List<AccountSibling>,
    activeId: Long,
    onSelect: (Long) -> Unit,
    onOpenPicker: () -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val haptics = LocalHapticFeedback.current
    val rowState = rememberLazyListState()

    // 通过弹窗切到靠后的账号时，横向胶囊条同步滚动对齐当前项
    LaunchedEffect(activeId, siblings) {
        val activeIndex = siblings.indexOfFirst { it.entry.id == activeId }
        if (activeIndex >= 0) {
            rowState.animateScrollToItem(activeIndex)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isMarathon) "SIBLINGS // ${siblings.size}" else "同平台账号（${siblings.size}）",
                fontSize = if (isMarathon) 11.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = if (isMarathon) c.monoFamily else null,
                letterSpacing = if (isMarathon) 0.8.sp else 0.sp,
                color = if (isMarathon) c.accent else c.textSecondary,
                modifier = Modifier.weight(1f)
            )
            if (isMarathon) {
                MarathonKeycap(
                    label = "搜索 / 全部",
                    highlighted = true,
                    onClick = onOpenPicker
                )
            } else {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.accentSoft)
                        .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onOpenPicker)
                        .padding(horizontal = 10.dp, vertical = 4.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "搜索 / 全部",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent
                    )
                }
            }
        }
        val chipShape = RoundedCornerShape(if (isMarathon) 0.dp else 999.dp)
        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(siblings, key = { it.entry.id }) { sibling ->
                val selected = sibling.entry.id == activeId
                val bg by animateColorAsState(
                    targetValue = if (selected) c.accent else c.surface,
                    animationSpec = tween(160),
                    label = "siblingBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) c.onAccent else c.textPrimary,
                    animationSpec = tween(160),
                    label = "siblingFg"
                )
                val stroke by animateColorAsState(
                    targetValue = if (selected) c.accent else c.borderStrong,
                    animationSpec = tween(160),
                    label = "siblingStroke"
                )
                Row(
                    Modifier
                        .clip(chipShape)
                        .background(bg)
                        .border(if (isMarathon) 1.dp else 0.75.dp, stroke, chipShape)
                        .tactileClickable(pressedScale = 0.94f) {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(sibling.entry.id)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (sibling.entry.pinned) {
                        Box(
                            Modifier
                                .size(5.5.dp)
                                .clip(if (isMarathon) RoundedCornerShape(0.dp) else CircleShape)
                                .background(if (selected) c.onAccent.copy(alpha = 0.9f) else c.gold)
                        )
                    }
                    Text(
                        text = sibling.chipLabel,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = if (isMarathon) c.monoFamily else null,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 同平台多账号选择弹窗：内置离线拼音 / 用户名 / 邮箱 / 标题 / 备注搜索 + 纵向滚动列表，
 * 专为同平台十几个甚至几十个账号的场景设计，点选即原地切号。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SiblingAccountPickerSheet(
    siblings: List<AccountSibling>,
    activeId: Long,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }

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
                        .thenByDescending { it.first.entry.id == activeId }
                        .thenByDescending { it.first.entry.pinned }
                        .thenByDescending { it.first.entry.lastUsedAt }
                )
                .map { it.first }
        }
    }

    val isMarathon = BkTheme.isMarathon
    val subtitleText = if (query.isBlank()) {
        "共 ${siblings.size} 个账号 · 可下拉滚动或搜索筛选"
    } else {
        "找到 ${filtered.size} / ${siblings.size} 个匹配账号"
    }

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = "切换同平台账号",
        code = "VAULT // SIBLINGS",
        subtitle = subtitleText,
        sheetState = sheetState
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
        ) {
            if (!isMarathon) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "切换同平台账号",
                            fontSize = 17.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            color = c.textPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitleText,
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

            Spacer(Modifier.height(6.dp))

            // 纵向滚动列表（带键盘安全高度上限）
            if (filtered.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "未找到匹配「${query.trim()}」的账号",
                        fontSize = 13.5.sp,
                        color = c.textSecondary
                    )
                    if (isMarathon) {
                        MarathonKeycap(label = "清空搜索", highlighted = true, onClick = { query = "" })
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
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(filtered, key = { it.entry.id }) { sibling ->
                        val e = sibling.entry
                        val selected = e.id == activeId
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
                                selected = selected,
                                onClick = { onSelect(e.id) },
                                burstVariant = BurstVariant.RETICLE,
                                modifier = Modifier.border(
                                    1.dp,
                                    if (selected) c.accent.copy(alpha = 0.65f) else c.border
                                )
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 13.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (e.pinned) {
                                                Box(Modifier.size(6.dp).background(c.gold))
                                            }
                                            Text(
                                                text = sibling.chipLabel,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selected) c.accent else c.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (subInfo.isNotEmpty()) {
                                            Text(
                                                text = subInfo,
                                                fontSize = 11.5.sp,
                                                fontFamily = c.monoFamily,
                                                color = c.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (selected) {
                                        BkPill(text = "当前", style = PillStyle.BRAND, withDot = false)
                                    }
                                }
                            }
                        } else {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) c.accentSoft else c.surfaceMuted.copy(alpha = 0.55f))
                                    .border(
                                        width = if (selected) 1.dp else 0.5.dp,
                                        color = if (selected) c.accent.copy(alpha = 0.45f) else c.border,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .tactileClickable(pressedScale = 0.985f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelect(e.id)
                                    }
                                    .padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (e.pinned) {
                                            Box(
                                                Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(c.gold)
                                            )
                                        }
                                        Text(
                                            text = sibling.chipLabel,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) c.accent else c.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (subInfo.isNotEmpty()) {
                                        Text(
                                            text = subInfo,
                                            fontSize = 12.sp,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (selected) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        BkPill(text = "当前", style = PillStyle.BRAND, withDot = false)
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = "当前选中",
                                            tint = c.accent,
                                            modifier = Modifier.size(16.dp)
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
}

/* ============ 详情页内嵌 2FA 行（实时码 + 紧凑倒计时环 + 下一码预显） ============ */

/**
 * 单条关联 2FA：左侧平台 / 账号 + 动态码，右侧 32dp 倒计时环与复制按钮。
 *
 * 时间计算全部走整数窗口（floorDiv / floorMod），与 [TotpGenerator] 完全一致，
 * 跨窗口瞬间不会出现「码已换、倒计时还在上一周期」的抖动。
 * 密钥损坏时 `runCatching` 兜底为 null，只显示「密钥无效」，绝不让详情页崩溃。
 */
@Composable
private fun LinkedTotpRow(
    match: LinkedTotpMatch,
    nowMs: Long,
    onCopy: (code: String, totpId: Long) -> Unit
) {
    val entry = match.entry
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current

    val period = entry.period.coerceAtLeast(1)
    val periodMs = period * 1000L
    val window = Math.floorDiv(nowMs / 1000L, period.toLong())
    val elapsedMs = Math.floorMod(nowMs, periodMs)

    val totp: TotpCode? = remember(entry.secret, entry.algorithm, entry.digits, entry.period, window) {
        runCatching {
            TotpGenerator.generateCode(
                secret = entry.secret,
                nowMs = window * periodMs,
                period = period,
                digits = entry.digits,
                algorithm = TotpAlgorithm.from(entry.algorithm)
            )
        }.getOrNull()
    }

    val remaining = (((periodMs - elapsedMs) + 999L) / 1000L).toInt().coerceIn(1, period)
    val progress = (periodMs - elapsedMs).toFloat() / periodMs.toFloat()
    val urgent = remaining <= 5

    // 只在最后 5 秒预算下一码：每个周期最多算 1 次，常态零开销。
    val nextTotp: TotpCode? = remember(
        entry.secret,
        entry.algorithm,
        entry.digits,
        entry.period,
        window,
        urgent
    ) {
        if (!urgent) {
            null
        } else {
            runCatching {
                TotpGenerator.generateCode(
                    secret = entry.secret,
                    nowMs = (window + 1L) * periodMs,
                    period = period,
                    digits = entry.digits,
                    algorithm = TotpAlgorithm.from(entry.algorithm)
                )
            }.getOrNull()
        }
    }

    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1300)
            copied = false
        }
    }

    var nextCopied by remember { mutableStateOf(false) }
    LaunchedEffect(nextCopied) {
        if (nextCopied) {
            delay(1300)
            nextCopied = false
        }
    }
    // 跨周期立刻收掉「已复制下一码」态，避免新码沿用旧的复制反馈
    LaunchedEffect(window) { nextCopied = false }

    // 退场动画期间 nextTotp 已为 null，用最后一次有效值撑住收起过程，内容不瞬间消失
    var lastNextTotp by remember { mutableStateOf<TotpCode?>(null) }
    LaunchedEffect(nextTotp) {
        if (nextTotp != null) lastNextTotp = nextTotp
    }

    val codeColor by animateColorAsState(
        targetValue = when {
            copied -> c.ok
            urgent -> c.danger
            else -> c.textPrimary
        },
        animationSpec = tween(260),
        label = "linkedTotpCodeColor"
    )

    // 整行点击 = 复制当前码（损坏密钥时无码可复制，静默忽略）
    val copyCurrent: () -> Unit = {
        val code = totp
        if (code != null) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCopy(code.code, entry.id)
            copied = true
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.995f) { copyCurrent() }
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = entry.issuer.ifBlank { "2FA" },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                val (badgeText, badgeStyle) = when (match.reason) {
                    LinkedTotpMatchReason.ACCOUNT_MATCH -> "账号匹配" to PillStyle.OK
                    LinkedTotpMatchReason.PLATFORM_FALLBACK -> "平台兜底" to PillStyle.MUT
                }
                BkPill(text = badgeText, style = badgeStyle, withDot = false)
            }
            if (entry.account.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = entry.account,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(5.dp))
            if (totp == null) {
                Text(
                    text = "密钥无效",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.danger
                )
            } else {
                AnimatedContent(
                    targetState = totp.formatted,
                    transitionSpec = {
                        (fadeIn(tween(200)) + scaleIn(initialScale = 0.94f, animationSpec = BkMotion.snappy()))
                            .togetherWith(fadeOut(tween(120)))
                    },
                    label = "linkedTotpCode"
                ) { formatted ->
                    Text(
                        text = formatted,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        letterSpacing = 1.5.sp,
                        color = codeColor
                    )
                }
            }
            AnimatedVisibility(
                visible = urgent && nextTotp != null,
                enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(130))
            ) {
                val next = nextTotp ?: lastNextTotp
                if (next != null) {
                    Row(
                        Modifier
                            .padding(top = 5.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (nextCopied) c.okSoft else c.surfaceMuted)
                            .tactileClickable(pressedScale = 0.94f) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCopy(next.code, entry.id)
                                nextCopied = true
                            }
                            .padding(horizontal = 7.dp, vertical = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (nextCopied) "已复制下一码" else "下一码",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (nextCopied) c.ok else c.textTertiary
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = next.formatted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = c.monoFamily,
                            letterSpacing = 0.6.sp,
                            color = if (nextCopied) c.ok else c.textSecondary
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        LinkedTotpRing(progress = progress, seconds = remaining, danger = urgent)
        BkCopyButton(
            onCopy = { copyCurrent() },
            compact = true,
            externalCopied = copied,
            contentDescription = "复制验证码",
            modifier = Modifier.padding(start = 2.dp)
        )
    }
}

/** 32dp 紧凑圆形倒计时环：内嵌剩余秒数，最后 5 秒整体转红。 */
@Composable
private fun LinkedTotpRing(
    progress: Float,
    seconds: Int,
    danger: Boolean,
    diameter: Dp = 32.dp
) {
    val c = BkTheme.colors
    val arcColor by animateColorAsState(
        targetValue = if (danger) c.danger else c.accent,
        animationSpec = tween(420),
        label = "linkedTotpRingColor"
    )
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(220, easing = LinearEasing),
        label = "linkedTotpRingProgress"
    )
    val secondsColor by animateColorAsState(
        targetValue = if (danger) c.danger else c.textSecondary,
        animationSpec = tween(420),
        label = "linkedTotpRingSeconds"
    )

    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = 2.4.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            drawArc(
                color = c.surfaceMuted,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            if (animated > 0.002f) {
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animated,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
        }
        Text(
            text = "$seconds",
            fontSize = (diameter.value * 0.32f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = c.monoFamily,
            color = secondsColor
        )
    }
}

/* ============ 历史密码记录（可折叠 / 默认遮挡 / 单条可删） ============ */

/**
 * 账号历史密码（v10）：改密时旧密码自动保留最近 10 次。
 *
 * 设计取舍：
 * - **默认折叠**：详情页的日常诉求是「拿到当前密码」，历史只是回溯能力，不该挤占首屏；
 * - **默认遮挡**：折叠头行已经给足信息量，展开后仍需再点一次眼睛才见明文，避免旁人扫一眼；
 * - **逐条可删**：误存 / 不再需要某一条时可以精准清掉，底部再留一个二次确认的「清空全部」。
 */
@Composable
private fun PasswordHistoryCard(
    history: List<PasswordHistory>,
    onCopy: (String) -> Unit,
    onDelete: (Long) -> Unit,
    onClearAll: () -> Unit
) {
    val c = BkTheme.colors
    var open by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val sorted = remember(history) {
        history.sortedWith(
            compareByDescending<PasswordHistory> { it.changedAt }.thenByDescending { it.id }
        )
    }

    BkGroupCard {
        Row(
            Modifier
                .fillMaxWidth()
                .tactileClickable(pressedScale = 0.995f) { open = !open }
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "历史密码记录（${sorted.size}）",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "改密自动保留最近 10 次",
                    fontSize = 12.sp,
                    color = c.textTertiary
                )
            }
            val arrow by animateFloatAsState(
                targetValue = if (open) 180f else 0f,
                animationSpec = BkMotion.smooth(),
                label = "passwordHistoryArrow"
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = if (open) "收起历史密码" else "展开历史密码",
                tint = c.textTertiary,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = arrow }
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(160)),
            exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
        ) {
            Column {
                BkGroupDivider(startIndent = 0.dp)
                sorted.forEachIndexed { index, item ->
                    if (index > 0) BkGroupDivider()
                    // 每条独立显隐，互不影响
                    var revealed by remember(item.id) { mutableStateOf(false) }
                    val time = remember(item.changedAt) {
                        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(item.changedAt))
                    }
                    BkFieldRow(
                        label = "修改于 $time",
                        value = item.password,
                        revealed = revealed,
                        maskedText = "••••••••••••",
                        onToggleReveal = { revealed = !revealed },
                        mono = true,
                        extraAction = {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .tactileClickable(pressedScale = 0.9f) { onDelete(item.id) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "删除这条历史密码",
                                    tint = c.textTertiary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        },
                        onCopy = { onCopy(item.password) }
                    )
                }
                BkGroupDivider(startIndent = 0.dp)
                // 温和的危险操作：小字 + 二次确认，不与正文抢视觉
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "清空全部历史密码",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.danger,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .tactileClickable(pressedScale = 0.94f) { confirmClear = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }

    if (confirmClear) {
        BkAdaptiveDialog(
            onDismissRequest = { confirmClear = false },
            title = "清空全部历史密码？",
            code = "VAULT // PURGE_HIST",
            danger = true,
            confirmText = "清空",
            onConfirm = {
                confirmClear = false
                onClearAll()
            },
            dismissText = "取消"
        ) {
            Text(
                "将删除该账号的全部历史密码记录（共 ${sorted.size} 条），此操作不可撤销。",
                color = c.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp
            )
        }
    }
}
