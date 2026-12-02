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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.boxkey.vault.ui.components.BkPinButton
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupPill
import com.boxkey.vault.ui.components.TagPill
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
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
    var endpointSheet by remember { mutableStateOf(false) }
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
    Scaffold(
        containerColor = c.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.background),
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

                    d.keys.forEach { key ->
                        val isRevealed = key.id in revealedKeyIds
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
                            // 代码片段入口：.env / export / curl 三格式一键生成并复制
                            SnippetEntryBar(onClick = { snippetKey = key })
                        }
                    }
                }

                // 连通性测试卡片
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BkSectionLabel("连通性测试")
                    BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                        BkPrimaryButton(
                            text = "发起连通性测试",
                            // 列表类端点仅验 Key、不依赖捆绑模型；有任意 Key 即可开始
                            enabled = d.keys.isNotEmpty(),
                            height = 46.dp,
                            onClick = { vm.showTestDialog() }
                        )

                        AnimatedVisibility(
                            visible = test.result != null,
                            enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                            exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
                        ) {
                            test.result?.let { r ->
                                val (bg, fg) = when (r) {
                                    is ConnectivityTester.Result.Success -> c.okSoft to c.ok
                                    is ConnectivityTester.Result.Failure -> c.dangerSoft to c.danger
                                }
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(bg)
                                        .padding(12.dp)
                                ) {
                                    when (r) {
                                        is ConnectivityTester.Result.Success -> {
                                            Text(
                                                "通过 · HTTP ${r.code} · ${r.latencyMs}ms",
                                                color = fg,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(Modifier.height(3.dp))
                                            Text(r.summary, color = fg, fontSize = 12.5.sp)
                                        }

                                        is ConnectivityTester.Result.Failure -> {
                                            Text(
                                                "失败 · ${r.code?.let { "HTTP $it" } ?: "网络错误"} · ${r.latencyMs}ms",
                                                color = fg,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(Modifier.height(3.dp))
                                            Text(r.reason, color = fg, fontSize = 12.5.sp, lineHeight = 18.sp)
                                        }
                                    }
                                }
                            }
                        }

                        if (d.entry.lastTestStatus != null && test.result == null) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "上次测试：${d.entry.lastTestStatus}" +
                                    (d.entry.lastTestedAt?.let {
                                        "（" + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
                                            .format(java.util.Date(it)) + "）"
                                    } ?: ""),
                                fontSize = 12.sp,
                                color = c.textTertiary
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

    // 端点选择底部面板（6 个端点 + 小屏：内容可滚动，底部避开手势条）
    if (endpointSheet) {
        ModalBottomSheet(
            onDismissRequest = { endpointSheet = false },
            containerColor = c.surface
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text("选择测试端点", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                Spacer(Modifier.height(10.dp))
                ConnectivityTester.Endpoint.entries.forEach { ep ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                vm.selectEndpoint(ep)
                                endpointSheet = false
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = test.endpoint == ep,
                            onClick = {
                                vm.selectEndpoint(ep)
                                endpointSheet = false
                            }
                        )
                        Text(
                            text = ep.label,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            color = c.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // 代码片段面板：协议 / 格式 / 模型三行选择 + 代码预览 + 一键复制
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

    // 测试配置对话框
    if (test.visible && d != null) {
        val selectedKey = d.keys.getOrNull(test.selectedKeyIndex)
        val keyModels = selectedKey?.models ?: emptyList()
        AlertDialog(
            onDismissRequest = { vm.hideTestDialog() },
            containerColor = c.surface,
            title = { Text("连通性测试", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        d.entry.baseUrl,
                        fontSize = 12.sp,
                        fontFamily = c.monoFamily,
                        color = c.textTertiary
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("API Key", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                    d.keys.forEachIndexed { i, k ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { vm.selectKey(i) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = test.selectedKeyIndex == i,
                                onClick = { vm.selectKey(i) }
                            )
                            Column {
                                Text(k.name.ifBlank { "API Key" }, fontSize = 13.5.sp, color = c.textPrimary)
                                Text(
                                    "••••" + k.apiKey.takeLast(4),
                                    fontSize = 11.5.sp,
                                    fontFamily = c.monoFamily,
                                    color = c.textTertiary
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("模型 ID", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                    if (keyModels.isEmpty()) {
                        Text(
                            text = if (!test.endpoint.requiresModel) {
                                "当前端点 ${test.endpoint.path} 无需指定模型，可直接测试 Key 连通性"
                            } else {
                                "该 Key 暂无捆绑模型，请先在编辑页获取或添加，或切换至无需模型的列表端点"
                            },
                            fontSize = 12.sp,
                            color = c.textTertiary,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    } else {
                        keyModels.forEachIndexed { i, m ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { vm.selectModel(i) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = test.selectedModelIndex == i,
                                    onClick = { vm.selectModel(i) }
                                )
                                Text(m, fontSize = 13.sp, fontFamily = c.monoFamily, color = c.textPrimary)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surfaceMuted)
                            .clickable { endpointSheet = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "端点：${test.endpoint.path}",
                            fontSize = 12.5.sp,
                            fontFamily = c.monoFamily,
                            color = c.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text("切换", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.accent)
                    }
                    if (test.running) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                            Spacer(Modifier.width(8.dp))
                            Text("正在请求端点…", fontSize = 12.5.sp, color = c.textSecondary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.startTest() },
                    // 列表类端点（无需模型）允许 0 模型 Key；其余端点必须选中模型才能发请求
                    enabled = !test.running && selectedKey != null &&
                        (!test.endpoint.requiresModel || keyModels.isNotEmpty())
                ) {
                    Text(
                        if (test.result == null) "开始测试" else "重新测试",
                        color = c.accent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton({ vm.hideTestDialog() }, enabled = !test.running) {
                    Text("关闭", color = c.textSecondary)
                }
            }
        )
    }

    if (confirmDelete && d != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = c.surface,
            title = { Text("移入回收站？", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = { Text("「${d.entry.title}」将移入回收站保留 30 天，到期后自动彻底清除。", color = c.textSecondary) },
            confirmButton = {
                TextButton({ vm.delete(); confirmDelete = false }) {
                    Text("移入回收站", color = c.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton({ confirmDelete = false }) { Text("取消", color = c.textSecondary) }
            }
        )
    }
}

/** 模型 ID 胶囊：点击即复制，带绿色 ✓ 态变与弹性按压反馈。 */
@Composable
private fun ModelCopyChip(model: String, onCopy: () -> Unit) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1300)
            copied = false
        }
    }

    val bg by animateColorAsState(if (copied) c.okSoft else c.surfaceMuted, tween(150), label = "modelBg")
    val fg by animateColorAsState(if (copied) c.ok else c.textPrimary, tween(150), label = "modelFg")
    val stroke by animateColorAsState(if (copied) c.ok.copy(alpha = 0.4f) else c.border, tween(150), label = "modelBorder")

    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(0.75.dp, stroke, RoundedCornerShape(10.dp))
            .tactileClickable(pressedScale = 0.94f) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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

/* ============ 一键代码片段（.env / export / curl） ============ */

/** 每个 Key 卡片底部的紧凑入口：左侧说明，右侧品牌色胶囊。 */
@Composable
private fun SnippetEntryBar(onClick: () -> Unit) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "快捷代码片段",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = c.textTertiary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = ".env · export · curl",
                fontSize = 12.sp,
                fontFamily = c.monoFamily,
                color = c.textSecondary
            )
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(c.accentSoft)
                .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = "生成 / 复制",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.accent
            )
        }
    }
}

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

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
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
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.surfaceMuted)
                    .border(0.5.dp, c.border, RoundedCornerShape(12.dp))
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
