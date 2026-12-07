package com.boxkey.vault.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.ai.AiProtocol
import com.boxkey.vault.ai.AiSnippetGenerator
import com.boxkey.vault.ai.ConnectivityTester
import com.boxkey.vault.ai.SnippetFormat
import com.boxkey.vault.data.db.AiKey
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkDangerBlock
import com.boxkey.vault.ui.components.BkFieldRow
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkOpenExternalGlyph
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkPinButton
import com.boxkey.vault.ui.components.BkPrimaryButton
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
import com.boxkey.vault.ui.theme.MarathonMicroMatrix
import com.boxkey.vault.ui.theme.MarathonReveal
import com.boxkey.vault.ui.theme.MarathonRevealMode
import com.boxkey.vault.ui.theme.MarathonScrambleText
import com.boxkey.vault.ui.theme.MarathonSplitBadge
import com.boxkey.vault.ui.theme.MarathonVaultCard
import com.boxkey.vault.ui.theme.MicroMatrixShape
import com.boxkey.vault.ui.theme.MicroMatrixVariant
import com.boxkey.vault.ui.theme.marathonClickBurst
import com.boxkey.vault.ui.theme.rememberMarathonBurstState
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.util.UrlUtils
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** AI 配置详情：Key 独立显隐、模型胶囊点击态变复制、分组卡片与平滑连通性测试结果。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiConfigDetailScreen(vault: VaultSession, aiConfigId: Long, nav: NavController) {
    val vm: AiConfigDetailViewModel = viewModel(factory = AiConfigDetailViewModel.factory(vault))
    val ui by vm.ui.collectAsState()
    val test by vm.test.collectAsState()
    val c = BkTheme.colors

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var revealedKeyIds by remember { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    // 代码片段面板当前操作哪一把 Key（null = 面板关闭）
    var snippetKey by remember { mutableStateOf<AiKey?>(null) }

    LaunchedEffect(aiConfigId) { vm.load(aiConfigId) }
    LaunchedEffect(ui.deleted) { if (ui.deleted) nav.popBackStack() }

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
                    if (isMarathon) {
                        Box(Modifier.padding(end = 12.dp)) {
                            MarathonKeycap(
                                label = "编辑",
                                highlighted = true,
                                onClick = { nav.navigate("ai/edit?aiConfigId=$aiConfigId") }
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.accentSoft,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .tactileClickable(pressedScale = 0.94f) {
                                    nav.navigate("ai/edit?aiConfigId=$aiConfigId")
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
            val allRevealed = d.keys.isNotEmpty() && d.keys.all { it.id in revealedKeyIds }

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
                    MarathonReveal(mode = MarathonRevealMode.WIPE, replayKey = aiConfigId) {
                        MarathonVaultCard(
                            strip = MarathonCardStrip.MINT,
                            active = d.entry.pinned,
                            code = "AI // ENDPOINT_NODE",
                            badge = { MarathonSplitBadge(label = "${d.keys.size} KEYS", pixelGlyphSeed = 1) },
                            bodyPadding = 14.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BkAvatar(d.entry.title, size = 50.dp, pinned = d.entry.pinned)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    MarathonScrambleText(
                                        text = d.entry.title,
                                        replayKey = aiConfigId,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = c.textPrimary
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        d.entry.baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/'),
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
                                d.entry.baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/'),
                                fontSize = 12.5.sp,
                                fontFamily = c.monoFamily,
                                color = c.textSecondary
                            )
                        }
                    }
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

                // BaseURL 卡片
                val baseUrl = d.entry.baseUrl
                val launchUrl = remember(baseUrl) { UrlUtils.normalizeLaunchUrl(baseUrl) }
                BkGroupCard {
                    // 只有规范化成功时才多出一枚「打开」胶囊，非法地址保持原有形状。
                    val openUrlAction: (@Composable () -> Unit)? = launchUrl?.let { url ->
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
                                BkOpenExternalGlyph(tint = c.accent, modifier = Modifier.size(13.dp))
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
                    BkFieldRow(
                        label = "BaseURL",
                        value = baseUrl,
                        mono = true,
                        onCopy = { vm.copy("BaseURL", baseUrl) },
                        extraAction = openUrlAction
                    )
                }

                // API Keys 分组
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BkSectionLabel("API Keys（${d.keys.size}）") {
                        if (d.keys.size > 1) {
                            Text(
                                text = if (allRevealed) "全部隐藏" else "全部显示",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tactileClickable(pressedScale = 0.94f) {
                                        revealedKeyIds = if (allRevealed) emptySet() else d.keys.map { it.id }.toSet()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    d.keys.forEachIndexed { idx, key ->
                        val isRevealed = key.id in revealedKeyIds
                        val keyReport = test.sessionReports[key.id]
                        BkGroupCard {
                            BkFieldRow(
                                label = key.name.ifBlank { "API Key" },
                                value = key.apiKey,
                                revealed = isRevealed,
                                maskedText = maskKey(key.apiKey),
                                onToggleReveal = {
                                    revealedKeyIds = if (isRevealed) revealedKeyIds - key.id else revealedKeyIds + key.id
                                },
                                mono = true,
                                onCopy = { vm.copy(key.name.ifBlank { "API Key" }, key.apiKey) }
                            )
                            BkGroupDivider()
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(
                                    "捆绑模型（${key.models.size}）",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textTertiary
                                )
                                Spacer(Modifier.height(8.dp))
                                if (key.models.isEmpty()) {
                                    Text(
                                        "暂无模型 · 点右上角「编辑」可从 /models 一键获取",
                                        fontSize = 12.5.sp,
                                        color = c.textTertiary
                                    )
                                } else {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        key.models.forEach { m ->
                                            ModelCopyChip(model = m) { vm.copy("模型 ID", m) }
                                        }
                                    }
                                }
                            }
                            BkGroupDivider()
                            // 单把 Key 底部双入口：直达该 Key 连通性测试 + 一键代码片段
                            KeyActionBar(
                                sessionReport = keyReport,
                                onTest = { vm.showTestDialog(initialKeyIndex = idx) },
                                onSnippet = { snippetKey = key }
                            )
                        }
                    }
                }

                // 连通性测试总览卡片
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BkSectionLabel("连通性测试")
                    BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                        BkPrimaryButton(
                            text = if (test.latestReport == null) "打开连通性测试" else "再次测试连通性",
                            enabled = d.keys.isNotEmpty(),
                            height = 46.dp,
                            onClick = { vm.showTestDialog() }
                        )

                        AnimatedVisibility(
                            visible = test.latestReport != null,
                            enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                            exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
                        ) {
                            test.latestReport?.let { r ->
                                val bg = if (r.success) c.okSoft else c.dangerSoft
                                val fg = if (r.success) c.ok else c.danger
                                val matchedKeyIdx = d.keys.indexOfFirst { key ->
                                    test.sessionReports[key.id]?.testedAtMs == r.testedAtMs
                                }.takeIf { it >= 0 }
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(bg)
                                        .border(0.75.dp, fg.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                        .tactileClickable(pressedScale = 0.985f) {
                                            vm.showTestDialog(initialKeyIndex = matchedKeyIdx)
                                        }
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = (if (r.success) "✓ " else "✗ ") + r.headline,
                                            color = fg,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${r.httpCode?.let { "HTTP $it" } ?: "网络异常"} · ${r.latencyMs}ms",
                                            color = fg,
                                            fontSize = 11.5.sp,
                                            fontFamily = c.monoFamily,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${r.testedKeyName} · ${r.protocol.label} · ${r.mode.label}",
                                            color = c.textSecondary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "完整诊断 ›",
                                            color = fg,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        if (d.entry.lastTestStatus != null && test.latestReport == null) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "上次测试：${d.entry.lastTestStatus}" +
                                    (d.entry.lastTestedAt?.let {
                                        "（" + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
                                            .format(java.util.Date(it)) + "）"
                                    } ?: ""),
                                fontSize = 12.sp,
                                color = c.textTertiary,
                                lineHeight = 17.sp
                            )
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

    // 代码片段面板：协议 / 格式 /（可选）模型三行选择 + 代码预览 + 一键复制
    val sheetKey = snippetKey
    if (sheetKey != null && d != null) {
        AiSnippetSheet(
            configTitle = d.entry.title,
            baseUrl = d.entry.baseUrl,
            key = sheetKey,
            onDismiss = { snippetKey = null },
            onCopy = { format, snippet ->
                vm.copy("AI 配置片段", snippet)
                snippetKey = null
                scope.launch { snackbarHostState.showSnackbar("已复制 ${format.label} 代码片段") }
            }
        )
    }

    // 统一连通性测试底部工作台：选协议 / 模式 / Key / 模型 + 实时预览 + 窗口内直出完整诊断结果
    if (test.visible && d != null) {
        ConnectivityTestSheet(
            configTitle = d.entry.title,
            baseUrl = d.entry.baseUrl,
            keys = d.keys,
            state = test,
            onDismiss = { vm.hideTestDialog() },
            onSelectKey = { vm.selectKey(it) },
            onSelectProtocol = { vm.selectProtocol(it) },
            onSelectMode = { vm.selectMode(it) },
            onSelectOpenAiApiStyle = { vm.selectOpenAiApiStyle(it) },
            onUpdateModel = { vm.updateModel(it) },
            onPickDiscoveredModel = { vm.pickDiscoveredModelForInference(it) },
            onStartTest = { vm.startTest() },
            onCancelTest = { vm.cancelTest() },
            onCopyReport = { vm.copyDiagnosticReport(it) }
        )
    }

    if (confirmDelete && d != null) {
        BkAdaptiveDialog(
            onDismissRequest = { confirmDelete = false },
            title = "移入回收站？",
            code = "AI // TRASH",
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

/** 模型 ID 胶囊：点击即复制，带绿色 ✓ 态变与弹性按压反馈。 */
@Composable
private fun ModelCopyChip(model: String, onCopy: () -> Unit) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val haptics = LocalHapticFeedback.current
    var copied by remember { mutableStateOf(false) }
    val burstState = rememberMarathonBurstState()

    LaunchedEffect(copied) {
        if (copied) {
            delay(1300)
            copied = false
        }
    }

    val bg by animateColorAsState(if (copied) c.okSoft else c.surfaceMuted, tween(150), label = "modelBg")
    val fg by animateColorAsState(if (copied) c.ok else c.textPrimary, tween(150), label = "modelFg")
    val stroke by animateColorAsState(if (copied) c.ok.copy(alpha = if (isMarathon) 0.75f else 0.4f) else if (isMarathon) c.borderStrong else c.border, tween(150), label = "modelBorder")
    val chipShape = RoundedCornerShape(if (isMarathon) 0.dp else 10.dp)

    Row(
        Modifier
            .clip(chipShape)
            .background(bg)
            .border(if (isMarathon) 1.dp else 0.75.dp, stroke, chipShape)
            .then(
                if (isMarathon) {
                    Modifier.marathonClickBurst(burstState, BurstVariant.SHARDS, c.ok)
                } else Modifier
            )
            .tactileClickable(pressedScale = 0.94f) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (isMarathon) burstState.fire()
                onCopy()
                copied = true
            }
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        AnimatedContent(
            targetState = copied,
            transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(100)) },
            label = "modelChipCheck"
        ) { isCopied ->
            if (isCopied) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            }
        }
        Text(
            text = model,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = c.monoFamily,
            color = fg
        )
    }
}

private fun maskKey(apiKey: String): String {
    val tail = apiKey.takeLast(4)
    val prefix = if (apiKey.startsWith("sk-") && apiKey.length > 8) "sk-" else ""
    return "$prefix••••••••••••$tail"
}

/* ============ 单把 Key 底部双入口（测通 + 代码片段） ============ */

/** 每个 Key 卡片底部的操作栏：左侧展示本次会话测通状态或快捷提示，右侧提供「测通」与「代码片段」双胶囊。 */
@Composable
private fun KeyActionBar(
    sessionReport: ConnectivityTester.ProbeReport?,
    onTest: () -> Unit,
    onSnippet: () -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (sessionReport != null) {
            val fg = if (sessionReport.success) c.ok else c.danger
            val bg = if (sessionReport.success) c.okSoft else c.dangerSoft
            val summary = if (sessionReport.success) {
                "通过 · ${sessionReport.latencyMs}ms"
            } else {
                sessionReport.httpCode?.let { "HTTP $it" } ?: "连接异常"
            }
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .tactileClickable(pressedScale = 0.96f, onClick = onTest)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
                Text(
                    text = summary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = c.monoFamily,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "快捷操作",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.textTertiary
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = ".env · export · curl",
                    fontSize = 11.5.sp,
                    fontFamily = c.monoFamily,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val isMarathon = BkTheme.isMarathon
        val testBg = when (sessionReport?.success) {
            true -> c.okSoft
            false -> c.dangerSoft
            null -> c.surfaceMuted
        }
        val testFg = when (sessionReport?.success) {
            true -> c.ok
            false -> c.danger
            null -> c.textPrimary
        }
        val testBorder = when (sessionReport?.success) {
            true -> c.ok.copy(alpha = if (isMarathon) 0.7f else 0.25f)
            false -> c.danger.copy(alpha = if (isMarathon) 0.7f else 0.25f)
            null -> c.borderStrong
        }
        if (isMarathon) {
            MarathonKeycap(
                label = if (sessionReport != null) "重测" else "测通",
                highlighted = sessionReport != null,
                accentColor = if (sessionReport?.success == false) c.danger else c.ok,
                onClick = onTest
            )
            MarathonKeycap(
                label = "代码片段",
                highlighted = true,
                onClick = onSnippet
            )
        } else {
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(testBg)
                    .border(0.75.dp, testBorder, RoundedCornerShape(999.dp))
                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onTest)
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (sessionReport != null) "重测" else "测通",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = testFg
                )
            }

            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(c.accentSoft)
                    .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onSnippet)
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "代码片段",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accent
                )
            }
        }
    }
}

/* ============ 统一连通性测试底部工作台（v2 探测引擎） ============ */

/**
 * 统一连通性测试面板：
 * - 单一底部面板内完成「协议 / 模式 / API Key / 模型 / 接口风格」全部配置，彻底消除嵌套弹窗；
 * - 实时展示即将请求的 HTTP 方法与完整目标 URL；
 * - 测试发起与完整诊断报告（结论、耗时、步骤追踪、排查建议、发现的模型目录、脱敏报告复制）全部直出在本窗口内；
 * - 任意时刻可取消进行中的请求或关闭面板。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ConnectivityTestSheet(
    configTitle: String,
    baseUrl: String,
    keys: List<AiKey>,
    state: AiConfigDetailViewModel.TestState,
    onDismiss: () -> Unit,
    onSelectKey: (Int) -> Unit,
    onSelectProtocol: (AiProtocol) -> Unit,
    onSelectMode: (ConnectivityTester.ProbeMode) -> Unit,
    onSelectOpenAiApiStyle: (ConnectivityTester.OpenAiApiStyle) -> Unit,
    onUpdateModel: (String) -> Unit,
    onPickDiscoveredModel: (String) -> Unit,
    onStartTest: () -> Unit,
    onCancelTest: () -> Unit,
    onCopyReport: (ConnectivityTester.ProbeReport) -> Unit
) {
    val c = BkTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    val selectedKey = keys.getOrNull(state.selectedKeyIndex)
    val keyModels = selectedKey?.models.orEmpty()
    val needsModel = state.mode == ConnectivityTester.ProbeMode.INFERENCE
    val canStart = !state.running && selectedKey != null && (!needsModel || state.selectedModel.isNotBlank())

    // 实时构造目标请求预览（纯函数，绝不抛异常、不联网）
    val previewPair = remember(
        baseUrl,
        state.protocol,
        state.mode,
        state.selectedModel,
        state.openAiApiStyle
    ) {
        ConnectivityTester.buildProbePreview(
            ConnectivityTester.ProbeRequest(
                baseUrl = baseUrl,
                apiKey = "",
                protocol = state.protocol,
                mode = state.mode,
                model = state.selectedModel.trim(),
                openAiApiStyle = state.openAiApiStyle
            )
        )
    }

    // 每次收到新的探测报告时自动平滑滚动到窗口底部，保证结果卡片第一时间完整呈现。
    LaunchedEffect(state.report?.testedAtMs) {
        if (state.report != null) {
            delay(90)
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    val isMarathon = BkTheme.isMarathon

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = "连通性测试",
        code = "AI // DIAGNOSTICS",
        subtitle = configTitle,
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
                            text = "连通性测试",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            color = c.textPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = configTitle,
                            fontSize = 12.sp,
                            color = c.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                BkGroupDivider(startIndent = 0.dp)
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. 协议选择
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "接口协议",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (state.protocolLockedByUser) "已手动指定" else "自动识别",
                            fontSize = 11.sp,
                            color = c.textTertiary
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        AiProtocol.entries.forEach { p ->
                            BkFilterPill(
                                label = p.label,
                                selected = state.protocol == p,
                                compact = true,
                                onClick = { if (!state.running) onSelectProtocol(p) }
                            )
                        }
                    }
                }

                // 2. 测试模式三联卡（智能探测 / 仅验 Key / 真实测通）
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "测试模式",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textSecondary
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ConnectivityTester.ProbeMode.entries.forEach { mode ->
                            val badge = when (mode) {
                                ConnectivityTester.ProbeMode.SMART -> "推荐"
                                ConnectivityTester.ProbeMode.KEY_ONLY -> "零额度"
                                ConnectivityTester.ProbeMode.INFERENCE -> "极少额度"
                            }
                            ProbeModeTile(
                                title = mode.label,
                                badge = badge,
                                selected = state.mode == mode,
                                enabled = !state.running,
                                onClick = { onSelectMode(mode) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(
                        text = state.mode.shortDesc,
                        fontSize = 11.5.sp,
                        color = c.textTertiary,
                        lineHeight = 16.sp
                    )
                }

                // 3. API Key 选择
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        text = if (keys.size > 1) "选择 API Key（${keys.size}）" else "测试 API Key",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textSecondary
                    )
                    if (keys.size == 1) {
                        val onlyKey = keys.first()
                        val prev = state.sessionReports[onlyKey.id]
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(c.surfaceMuted)
                                .border(0.75.dp, c.border, RoundedCornerShape(11.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (prev != null) {
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (prev.success) c.ok else c.danger)
                                )
                            }
                            Text(
                                text = onlyKey.name.ifBlank { "API Key" },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "••••${onlyKey.apiKey.takeLast(4)}",
                                fontSize = 11.5.sp,
                                fontFamily = c.monoFamily,
                                color = c.textTertiary
                            )
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(keys) { idx, k ->
                                val selected = idx == state.selectedKeyIndex
                                val prev = state.sessionReports[k.id]
                                val bg by animateColorAsState(
                                    targetValue = if (selected) c.accentSoft else c.surfaceMuted,
                                    animationSpec = tween(150),
                                    label = "keyChipBg"
                                )
                                val stroke by animateColorAsState(
                                    targetValue = if (selected) c.accent else c.border,
                                    animationSpec = tween(150),
                                    label = "keyChipBorder"
                                )
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(bg)
                                        .border(if (selected) 1.1.dp else 0.75.dp, stroke, RoundedCornerShape(11.dp))
                                        .tactileClickable(
                                            enabled = !state.running,
                                            pressedScale = 0.95f,
                                            haptic = true
                                        ) { onSelectKey(idx) }
                                        .padding(horizontal = 11.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (prev != null) {
                                        Box(
                                            Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (prev.success) c.ok else c.danger)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = k.name.ifBlank { "Key #${idx + 1}" },
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) c.accent else c.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 140.dp)
                                        )
                                        Text(
                                            text = "••••${k.apiKey.takeLast(4)}",
                                            fontSize = 11.sp,
                                            fontFamily = c.monoFamily,
                                            color = c.textTertiary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. 模型 ID 与 OpenAI 接口风格（仅验 Key 模式自动折叠，保持界面干爽）
                AnimatedVisibility(
                    visible = state.mode != ConnectivityTester.ProbeMode.KEY_ONLY,
                    enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                    exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (needsModel) {
                                "模型 ID（必填）"
                            } else {
                                "模型 ID（选填 · 用于目录校验或回退测通）"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textSecondary
                        )

                        if (keyModels.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(keyModels) { m ->
                                    BkFilterPill(
                                        label = m,
                                        selected = state.selectedModel.trim() == m,
                                        compact = true,
                                        onClick = { if (!state.running) onUpdateModel(m) }
                                    )
                                }
                            }
                        }

                        ModelInputBox(
                            value = state.selectedModel,
                            onValueChange = onUpdateModel,
                            enabled = !state.running,
                            placeholder = if (needsModel) {
                                "点选上方或手动输入模型 ID，如 gpt-4o-mini"
                            } else {
                                "留空则只测模型目录，填写则一并核验"
                            }
                        )

                        // OpenAI 协议下允许在 Chat Completions 与 Responses API 之间切换
                        AnimatedVisibility(
                            visible = state.protocol == AiProtocol.OPENAI,
                            enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(160)),
                            exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(110))
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "接口风格",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textTertiary
                                )
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    ConnectivityTester.OpenAiApiStyle.entries.forEach { style ->
                                        BkFilterPill(
                                            label = style.label,
                                            selected = state.openAiApiStyle == style,
                                            compact = true,
                                            onClick = { if (!state.running) onSelectOpenAiApiStyle(style) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. 即将探测的目标地址预览（请求前一目了然）
                val (method, previewUrl) = previewPair
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surfaceMuted)
                        .border(0.5.dp, c.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isGet = method.equals("GET", ignoreCase = true)
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isGet) c.okSoft else c.accentSoft)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = method,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = c.monoFamily,
                            color = if (isGet) c.ok else c.accent
                        )
                    }
                    Text(
                        text = previewUrl,
                        fontSize = 11.5.sp,
                        fontFamily = c.monoFamily,
                        color = c.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 16.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 6. 主操作区：发起测试 / 运行中一键取消
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.running) {
                        val isMarathon = BkTheme.isMarathon
                        val cancelShape = RoundedCornerShape(if (isMarathon) 0.dp else 13.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(cancelShape)
                                .background(c.dangerSoft)
                                .border(if (isMarathon) 1.dp else 0.75.dp, c.danger.copy(alpha = if (isMarathon) 0.7f else 0.35f), cancelShape)
                                .tactileClickable(pressedScale = 0.975f, haptic = true, onClick = onCancelTest),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isMarathon) {
                                // AI 连通性实测进行中：以 3×3 战术脉冲微点阵替代系统转圈
                                MarathonMicroMatrix(
                                    variant = MicroMatrixVariant.MICRO_3X3,
                                    size = 15.dp,
                                    color = c.danger,
                                    shape = MicroMatrixShape.SQUARE,
                                    speed = 1.25f
                                )
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = c.danger
                                )
                            }
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = "正在探测端点… 点击取消",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.danger
                            )
                        }
                    } else {
                        BkPrimaryButton(
                            text = if (state.report == null) "开始测试" else "重新测试",
                            enabled = canStart,
                            height = 46.dp,
                            onClick = onStartTest
                        )
                        if (!canStart && needsModel) {
                            Text(
                                text = "「真实测通」需要先选择或填写一个模型 ID",
                                fontSize = 11.5.sp,
                                color = c.warn
                            )
                        }
                    }
                }

                // 7. 完整诊断结果面板（直接呈现在连通性测试窗口内部！）
                AnimatedVisibility(
                    visible = state.report != null,
                    enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(200)),
                    exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
                ) {
                    state.report?.let { report ->
                        ProbeReportPanel(
                            report = report,
                            onCopyReport = { onCopyReport(report) },
                            onPickDiscoveredModel = { model ->
                                onPickDiscoveredModel(model)
                                scope.launch { scrollState.animateScrollTo(0) }
                            }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

/** 测试模式三联选择卡（单行等宽，紧凑清晰）。 */
@Composable
private fun ProbeModeTile(
    title: String,
    badge: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = BkTheme.colors
    val bg by animateColorAsState(
        targetValue = if (selected) c.accentSoft else c.surfaceMuted,
        animationSpec = tween(150),
        label = "modeTileBg"
    )
    val stroke by animateColorAsState(
        targetValue = if (selected) c.accent else c.border,
        animationSpec = tween(150),
        label = "modeTileBorder"
    )
    val titleColor by animateColorAsState(
        targetValue = if (selected) c.accent else c.textPrimary,
        animationSpec = tween(150),
        label = "modeTileTitle"
    )
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (selected) 1.2.dp else 0.75.dp, stroke, RoundedCornerShape(12.dp))
            .tactileClickable(enabled = enabled, pressedScale = 0.96f, haptic = true, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = badge,
            fontSize = 10.5.sp,
            color = if (selected) c.accent.copy(alpha = 0.85f) else c.textTertiary,
            maxLines = 1
        )
    }
}

/** 轻量单行模型 ID 输入框（等宽字体 + 聚焦高光描边 + 一键清空）。 */
@Composable
private fun ModelInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    placeholder: String
) {
    val c = BkTheme.colors
    var focused by remember { mutableStateOf(false) }
    val stroke by animateColorAsState(
        targetValue = if (focused) c.accent else c.borderStrong,
        animationSpec = tween(150),
        label = "modelInputBorder"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(c.surfaceMuted)
            .border(if (focused) 1.2.dp else 0.75.dp, stroke, RoundedCornerShape(11.dp))
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = c.textPrimary,
                fontSize = 13.sp,
                fontFamily = c.monoFamily
            ),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
        ) { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 12.5.sp,
                        color = c.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                inner()
            }
        }
        if (value.isNotEmpty() && enabled) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .tactileClickable(pressedScale = 0.88f) { onValueChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "清空模型",
                    tint = c.textTertiary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/** 窗口内完整诊断报告卡：结论头 + 元信息微标 + 步骤追踪 + 排查建议 + 发现模型直选 + 脱敏报告复制。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProbeReportPanel(
    report: ConnectivityTester.ProbeReport,
    onCopyReport: () -> Unit,
    onPickDiscoveredModel: (String) -> Unit
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val toneBg = if (report.success) c.okSoft else c.dangerSoft
    val toneFg = if (report.success) c.ok else c.danger

    var reportCopied by remember(report.testedAtMs) { mutableStateOf(false) }
    LaunchedEffect(reportCopied) {
        if (reportCopied) {
            delay(1500)
            reportCopied = false
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(toneBg)
            .border(0.75.dp, toneFg.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. 结论标题行
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(toneFg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (report.success) Icons.Filled.Check else Icons.Filled.Close,
                    contentDescription = null,
                    tint = c.onAccent,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = report.headline,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = toneFg,
                modifier = Modifier.weight(1f)
            )
        }

        // 2. 元信息胶囊（HTTP 状态 / 耗时 / 协议模式 / 测试 Key）
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BkPill(
                text = report.httpCode?.let { "HTTP $it" } ?: "无 HTTP 响应",
                style = if (report.success) PillStyle.OK else PillStyle.ERR,
                withDot = false
            )
            BkPill(
                text = "${report.latencyMs} ms",
                style = PillStyle.MUT,
                withDot = false
            )
            BkPill(
                text = "${report.protocol.label} · ${report.mode.label}",
                style = PillStyle.BRAND,
                withDot = false
            )
            if (report.testedKeyName.isNotBlank()) {
                BkPill(
                    text = report.testedKeyName,
                    style = PillStyle.MUT,
                    withDot = false
                )
            }
        }

        // 3. 详细说明与模型核验提示
        if (report.detail.isNotBlank()) {
            Text(
                text = report.detail,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = c.textPrimary
            )
        }

        val activeModel = report.responseModel?.takeIf { it.isNotBlank() }
            ?: report.testedModel?.takeIf { it.isNotBlank() }
        if (activeModel != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (report.responseModel != null) "响应模型：" else "指定模型：",
                    fontSize = 11.5.sp,
                    color = c.textSecondary
                )
                Text(
                    text = activeModel,
                    fontSize = 11.5.sp,
                    fontFamily = c.monoFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
            }
        }

        if (report.modelMatchedInCatalog == false) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(c.warnSoft)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "指定模型未出现在返回的目录中，建议切换到「真实测通」进一步确认是否可调用。",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = c.warn
                )
            }
        }

        // 4. 探测步骤追踪
        if (report.steps.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.surface.copy(alpha = 0.85f))
                    .border(0.5.dp, c.border, RoundedCornerShape(11.dp))
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "诊断步骤",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textTertiary
                )
                report.steps.forEach { step ->
                    val stepFg = if (step.ok) c.ok else c.danger
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            Modifier
                                .padding(top = 2.dp)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(if (step.ok) c.okSoft else c.dangerSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (step.ok) Icons.Filled.Check else Icons.Filled.Close,
                                contentDescription = null,
                                tint = stepFg,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = step.title,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                step.latencyMs?.let { ms ->
                                    Text(
                                        text = "${ms}ms",
                                        fontSize = 11.sp,
                                        fontFamily = c.monoFamily,
                                        color = c.textTertiary
                                    )
                                }
                            }
                            if (step.detail.isNotBlank()) {
                                Text(
                                    text = step.detail,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    color = c.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. 可执行排查建议（失败或异常时高亮呈现）
        val suggestion = report.suggestion?.trim().orEmpty()
        if (suggestion.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.warnSoft)
                    .border(0.75.dp, c.warn.copy(alpha = 0.3f), RoundedCornerShape(11.dp))
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "排查建议",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.warn
                )
                Text(
                    text = suggestion,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = c.textPrimary
                )
            }
        }

        // 6. 发现的模型快捷入口（点选一键填入模型并切至「真实测通」）
        if (report.discoveredModels.isNotEmpty()) {
            val total = report.discoveredModelCount ?: report.discoveredModels.size
            val previewModels = remember(report.discoveredModels) { report.discoveredModels.take(16) }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "发现 $total 个可用模型 · 点选填入并切换「真实测通」",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.textSecondary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(previewModels) { m ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.surface)
                                .border(0.75.dp, c.borderStrong, RoundedCornerShape(8.dp))
                                .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                    onPickDiscoveredModel(m)
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = m,
                                fontSize = 11.5.sp,
                                fontFamily = c.monoFamily,
                                fontWeight = FontWeight.Medium,
                                color = c.textPrimary
                            )
                        }
                    }
                    if (total > previewModels.size) {
                        item {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(c.surfaceMuted)
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "+${total - previewModels.size} 个",
                                    fontSize = 11.5.sp,
                                    color = c.textTertiary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 7. 底部实际地址 + 脱敏报告复制按钮（窗口内即时态变，不依赖被面板遮挡的 Snackbar）
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = report.finalUrl.ifBlank { report.endpointPath },
                fontSize = 10.5.sp,
                fontFamily = c.monoFamily,
                color = c.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 14.sp,
                modifier = Modifier.weight(1f)
            )
            Row(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (reportCopied) c.okSoft else c.surface)
                    .border(
                        0.75.dp,
                        if (reportCopied) c.ok.copy(alpha = 0.4f) else c.borderStrong,
                        RoundedCornerShape(9.dp)
                    )
                    .tactileClickable(pressedScale = 0.94f) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCopyReport()
                        reportCopied = true
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (reportCopied) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = c.ok,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = if (reportCopied) "已复制报告" else "复制诊断报告",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (reportCopied) c.ok else c.textPrimary
                )
            }
        }
    }
}

/* ============ 一键代码片段（.env / export / curl） ============ */

/**
 * 代码片段面板：协议 / 格式 /（可选）模型三行胶囊 + 等宽代码预览 + 一键复制。
 *
 * 协议默认由 [AiSnippetGenerator.detectProtocol] 按 BaseURL 与当前模型自动预选，
 * 一旦用户手选就锁定该协议，不再跟着模型变化跳变。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AiSnippetSheet(
    configTitle: String,
    baseUrl: String,
    key: AiKey,
    onDismiss: () -> Unit,
    onCopy: (SnippetFormat, String) -> Unit
) {
    val c = BkTheme.colors
    val models = key.models
    var selectedModelIndex by remember(key.id) { mutableStateOf(0) }
    val selectedModel = models.getOrNull(selectedModelIndex) ?: models.firstOrNull()
    // null = 跟随自动推断；用户点过之后即为手选值
    var protocolOverride by remember(key.id, baseUrl) { mutableStateOf<AiProtocol?>(null) }
    val protocol = protocolOverride ?: AiSnippetGenerator.detectProtocol(baseUrl, selectedModel)
    var format by remember(key.id) { mutableStateOf(SnippetFormat.DOT_ENV) }

    val snippet = remember(baseUrl, key.apiKey, selectedModel, protocol, format) {
        AiSnippetGenerator.generate(
            baseUrl = baseUrl,
            apiKey = key.apiKey,
            model = selectedModel,
            protocol = protocol,
            format = format
        )
    }

    val isMarathon = BkTheme.isMarathon

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = "复制代码片段",
        code = "AI // SNIPPET",
        subtitle = "$configTitle · ${key.name.ifBlank { "API Key" }}"
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = if (isMarathon) 12.dp else 0.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (!isMarathon) {
                Column {
                    Text("复制代码片段", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "$configTitle · ${key.name.ifBlank { "API Key" }}",
                        fontSize = 12.sp,
                        color = c.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text("协议", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = c.textTertiary)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                AiProtocol.entries.forEach { p ->
                    BkFilterPill(
                        label = p.label,
                        selected = protocol == p,
                        compact = true,
                        onClick = { protocolOverride = p }
                    )
                }
            }

            Text("格式", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = c.textTertiary)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                SnippetFormat.entries.forEach { f ->
                    BkFilterPill(
                        label = f.label,
                        selected = format == f,
                        compact = true,
                        onClick = { format = f }
                    )
                }
            }

            // 只有 Key 捆绑了模型才需要这一行：模型 ID 会写进片段与 curl body
            if (models.isNotEmpty()) {
                Text("模型", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = c.textTertiary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    itemsIndexed(models) { i, m ->
                        BkFilterPill(
                            label = m,
                            selected = i == selectedModelIndex,
                            compact = true,
                            onClick = { selectedModelIndex = i }
                        )
                    }
                }
            }

            // 代码预览：等宽、不换行、可横向滑动，长 curl 也不会错乱折行
            val previewShape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(previewShape)
                    .background(if (isMarathon) c.background else c.surfaceMuted)
                    .border(if (isMarathon) 1.dp else 0.5.dp, if (isMarathon) c.borderStrong else c.border, previewShape)
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = snippet,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = c.monoFamily,
                    color = c.textPrimary,
                    softWrap = false
                )
            }

            Spacer(Modifier.height(2.dp))
            BkPrimaryButton(
                text = "复制片段",
                height = 46.dp,
                onClick = { onCopy(format, snippet) }
            )
        }
    }
}
