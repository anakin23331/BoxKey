package com.boxkey.vault.ui.prompt

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.data.db.PromptField
import com.boxkey.vault.data.db.PromptImage
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkCopyButton
import com.boxkey.vault.ui.components.BkDangerBlock
import com.boxkey.vault.ui.components.BkFieldRow
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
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
import com.boxkey.vault.ui.theme.MarathonCardStrip
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.MarathonReveal
import com.boxkey.vault.ui.theme.MarathonRevealMode
import com.boxkey.vault.ui.theme.MarathonScrambleText
import com.boxkey.vault.ui.theme.MarathonSplitBadge
import com.boxkey.vault.ui.theme.MarathonVaultCard
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.util.ImageExporter
import com.boxkey.vault.util.PromptTemplate
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private fun isLongPromptText(text: String): Boolean =
    text.length > 100 || text.count { it == '\n' } >= 3

private sealed interface CustomFieldBlock {
    data class Long(val field: PromptField) : CustomFieldBlock
    data class ShortGroup(val fields: List<PromptField>) : CustomFieldBlock
}

/** 保持用户原有字段顺序：相邻短字段合并为一张卡片，长文本原位独立可折叠展示。 */
private fun groupCustomFieldsInOrder(fields: List<PromptField>): List<CustomFieldBlock> {
    val result = mutableListOf<CustomFieldBlock>()
    val shortBuffer = mutableListOf<PromptField>()
    fun flushShort() {
        if (shortBuffer.isNotEmpty()) {
            result.add(CustomFieldBlock.ShortGroup(shortBuffer.toList()))
            shortBuffer.clear()
        }
    }
    fields.forEach { f ->
        if (f.value.length > 80 || f.value.contains('\n')) {
            flushShort()
            result.add(CustomFieldBlock.Long(f))
        } else {
            shortBuffer.add(f)
        }
    }
    flushShort()
    return result
}

/** 提示词详情：高可读性卡片 + 渐隐折叠长文本 + 明确的一键复制态变按钮 + 沉浸全屏看图。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PromptDetailScreen(vault: VaultSession, promptId: Long, nav: NavController) {
    val vm: PromptDetailViewModel = viewModel(factory = PromptDetailViewModel.factory(vault))
    val ui by vm.ui.collectAsState()
    val c = BkTheme.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var confirmDelete by remember { mutableStateOf(false) }
    var viewerImage by remember { mutableStateOf<ByteArray?>(null) }
    var allExpanded by remember { mutableStateOf(false) }
    var expandSignalVersion by remember { mutableIntStateOf(0) }
    // 待填空的卡片（title to content）；非空即弹出填空面板。
    var fillTarget by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(promptId) { vm.load(promptId) }
    LaunchedEffect(ui.deleted) { if (ui.deleted) nav.popBackStack() }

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
                                onClick = { nav.navigate("prompt/edit?promptId=$promptId") }
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.accentSoft,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .tactileClickable(pressedScale = 0.94f) {
                                    nav.navigate("prompt/edit?promptId=$promptId")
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
            val type = PromptType.from(d.entry.type)
            val (typeTitle, pillLabel, pillStyle) = when (type) {
                PromptType.IMAGEGEN -> Triple("生图提示词", "生图", PillStyle.BRAND)
                PromptType.CUSTOM -> Triple("自定义提示词", "自定义", PillStyle.WARN)
                PromptType.REGULAR -> Triple("常规提示词", "常规", PillStyle.MUT)
            }

            Column(
                Modifier
                    .padding(inner)
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 英雄区
                if (isMarathon) {
                    MarathonReveal(mode = MarathonRevealMode.WIPE, replayKey = promptId) {
                        MarathonVaultCard(
                            strip = when (type) {
                                PromptType.IMAGEGEN -> MarathonCardStrip.VIOLET
                                PromptType.CUSTOM -> MarathonCardStrip.VOLT
                                PromptType.REGULAR -> MarathonCardStrip.WHITE
                            },
                            active = d.entry.pinned,
                            code = "PROMPT // ${type.name}",
                            badge = { MarathonSplitBadge(label = pillLabel, pixelGlyphSeed = 2) },
                            bodyPadding = 14.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BkAvatar(d.entry.title, size = 50.dp, pinned = d.entry.pinned)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    MarathonScrambleText(
                                        text = d.entry.title,
                                        replayKey = promptId,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = c.textPrimary
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(typeTitle, fontSize = 12.sp, fontFamily = c.monoFamily, color = c.textSecondary)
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
                            Text(typeTitle, fontSize = 13.sp, color = c.textSecondary)
                        }
                        BkPill(pillLabel, pillStyle, withDot = false)
                    }
                }

                if (d.tags.isNotEmpty() || ui.groupName != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        ui.groupName?.let { GroupPill(it) }
                        d.tags.forEach { TagPill(it.name) }
                    }
                }

                when (type) {
                    PromptType.REGULAR -> {
                        val collapsibleCount = remember(d.items) { d.items.count { isLongPromptText(it.content) } }
                        BkSectionLabel(
                            text = "提示词内容（${d.items.size}）",
                            trailing = if (collapsibleCount >= 2) {
                                {
                                    Text(
                                        text = if (allExpanded) "全部收起" else "全部展开",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .tactileClickable(pressedScale = 0.93f, haptic = true) {
                                                allExpanded = !allExpanded
                                                expandSignalVersion++
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            } else null
                        )
                        if (d.items.isEmpty()) {
                            BkGroupCard(contentPadding = PaddingValues(16.dp)) {
                                Text("暂无内容，点右上角「编辑」添加提示词。", fontSize = 13.sp, color = c.textTertiary)
                            }
                        } else {
                            d.items.forEach { item ->
                                val cardTitle = item.name.ifBlank { "提示词" }
                                PromptContentCard(
                                    title = cardTitle,
                                    content = item.content,
                                    expandSignalVersion = expandSignalVersion,
                                    expandSignalTarget = allExpanded,
                                    onCopy = { vm.copy(cardTitle, item.content) },
                                    onFillCopy = if (PromptTemplate.hasVariables(item.content)) {
                                        { fillTarget = cardTitle to item.content }
                                    } else null
                                )
                            }
                        }
                    }

                    PromptType.IMAGEGEN -> {
                        val positive = d.items.firstOrNull { it.name == "正面提示词" }?.content.orEmpty()
                        val negative = d.items.firstOrNull { it.name == "负面提示词" }?.content.orEmpty()

                        PromptContentCard(
                            title = "正面提示词",
                            content = positive,
                            onCopy = if (positive.isNotBlank()) ({ vm.copy("正面提示词", positive) }) else null,
                            onFillCopy = if (PromptTemplate.hasVariables(positive)) {
                                { fillTarget = "正面提示词" to positive }
                            } else null
                        )
                        PromptContentCard(
                            title = "负面提示词",
                            content = negative,
                            placeholder = "未填写负面提示词",
                            onCopy = if (negative.isNotBlank()) ({ vm.copy("负面提示词", negative) }) else null,
                            onFillCopy = if (PromptTemplate.hasVariables(negative)) {
                                { fillTarget = "负面提示词" to negative }
                            } else null
                        )
                        PromptImagesGallery(d.images, onOpen = { viewerImage = it })
                    }

                    PromptType.CUSTOM -> {
                        val blocks = remember(d.fields) { groupCustomFieldsInOrder(d.fields) }
                        val longCount = remember(blocks) { blocks.count { it is CustomFieldBlock.Long } }
                        BkSectionLabel(
                            text = "自定义字段（${d.fields.size}）",
                            trailing = if (longCount >= 2) {
                                {
                                    Text(
                                        text = if (allExpanded) "全部收起" else "全部展开",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .tactileClickable(pressedScale = 0.93f, haptic = true) {
                                                allExpanded = !allExpanded
                                                expandSignalVersion++
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            } else null
                        )
                        if (d.fields.isEmpty()) {
                            BkGroupCard(contentPadding = PaddingValues(16.dp)) {
                                Text("暂无字段，点右上角「编辑」添加。", fontSize = 13.sp, color = c.textTertiary)
                            }
                        } else {
                            blocks.forEach { block ->
                                when (block) {
                                    is CustomFieldBlock.Long -> PromptContentCard(
                                        title = block.field.name,
                                        content = block.field.value,
                                        expandSignalVersion = expandSignalVersion,
                                        expandSignalTarget = allExpanded,
                                        onCopy = { vm.copy(block.field.name, block.field.value) },
                                        onFillCopy = if (PromptTemplate.hasVariables(block.field.value)) {
                                            { fillTarget = block.field.name to block.field.value }
                                        } else null
                                    )

                                    is CustomFieldBlock.ShortGroup -> BkGroupCard {
                                        block.fields.forEachIndexed { i, f ->
                                            if (i > 0) BkGroupDivider()
                                            BkFieldRow(label = f.name, value = f.value) {
                                                vm.copy(f.name, f.value)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        PromptImagesGallery(d.images, onOpen = { viewerImage = it })
                    }
                }

                d.entry.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel("备注")
                        BkGroupCard {
                            BkFieldRow("说明", notes) { vm.copy("备注", notes) }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                BkDangerBlock(
                    title = "移入回收站",
                    desc = "「${d.entry.title}」将移入回收站并保留 30 天，期间可在首页顶栏或设置中的「回收站」一键恢复。",
                    buttonText = "移入回收站",
                    onButton = { confirmDelete = true }
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // 沉浸式全屏看图
    viewerImage?.let { bytes ->
        PromptImageViewerDialog(
            bytes = bytes,
            titleHint = d?.entry?.title ?: "提示词参考图",
            onDismiss = { viewerImage = null }
        )
    }

    // 变量填空面板：填完即复制成品，不关闭详情页也能看到 Snackbar 反馈
    fillTarget?.let { target ->
        val fillTitle = target.first
        val fillContent = target.second
        PromptFillSheet(
            title = fillTitle,
            content = fillContent,
            onDismiss = { fillTarget = null },
            onCopyRendered = { rendered ->
                vm.copy(fillTitle, rendered)
                fillTarget = null
                scope.launch { snackbarHostState.showSnackbar("已复制填充后的提示词") }
            }
        )
    }

    if (confirmDelete && d != null) {
        BkAdaptiveDialog(
            onDismissRequest = { confirmDelete = false },
            title = "移入回收站？",
            code = "PROMPT // TRASH",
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

/** 提示词内容卡片：长文本自动收缩 + 底部柔和渐隐遮罩 + 点击展开；右上角始终复制完整全文。 */
@Composable
private fun PromptContentCard(
    title: String,
    content: String,
    placeholder: String = "—",
    expandSignalVersion: Int = 0,
    expandSignalTarget: Boolean = false,
    onCopy: (() -> Unit)?,
    onFillCopy: (() -> Unit)? = null
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    var expanded by remember(content) { mutableStateOf(false) }
    var canCollapse by remember(content) {
        mutableStateOf(content.length > 140 || content.count { it == '\n' } >= 4)
    }

    LaunchedEffect(expandSignalVersion) {
        if (expandSignalVersion > 0 && canCollapse) {
            expanded = expandSignalTarget
        }
    }

    fun toggle() {
        if (!canCollapse) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        expanded = !expanded
    }

    BkGroupCard(modifier = Modifier.animateContentSize(animationSpec = BkMotion.smooth())) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textSecondary,
                modifier = Modifier.weight(1f)
            )
            if (canCollapse && !expanded) {
                Text(
                    text = "${content.length} 字",
                    fontSize = 11.5.sp,
                    color = c.textTertiary,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
            // 模板含 {{变量}} 时，在复制按钮左侧提供「填空复制」入口
            if (onFillCopy != null) {
                if (BkTheme.isMarathon) {
                    MarathonKeycap(
                        label = "填空复制",
                        highlighted = true,
                        onClick = onFillCopy
                    )
                } else {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(c.accentSoft)
                            .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onFillCopy)
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "填空复制",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.accent
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
            }
            if (onCopy != null) {
                BkCopyButton(onCopy = onCopy, contentDescription = "复制$title")
            }
        }
        BkGroupDivider(startIndent = 0.dp)

        Box(
            Modifier
                .fillMaxWidth()
                .then(
                    if (canCollapse) Modifier.tactileClickable(pressedScale = 0.99f) { toggle() }
                    else Modifier
                )
        ) {
            Text(
                text = content.ifBlank { placeholder },
                fontSize = 14.5.sp,
                lineHeight = 22.sp,
                color = if (content.isBlank()) c.textTertiary else c.textPrimary,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (!expanded) canCollapse = result.hasVisualOverflow
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            )
            if (canCollapse && !expanded) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(28.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, c.surface.copy(alpha = 0.92f))
                            )
                        )
                )
            }
        }

        if (canCollapse) {
            val arrow by animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                animationSpec = BkMotion.snappy(),
                label = "collapseArrow"
            )
            BkGroupDivider(startIndent = 16.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .tactileClickable(pressedScale = 0.99f, haptic = true) { toggle() }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (expanded) "收起" else "展开全部",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accent,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = arrow }
                )
            }
        }
    }
}

/**
 * 变量填空面板：逐项输入 `{{变量}}` 值并实时预览成品，一键复制渲染结果。
 *
 * 留空的变量保留原始占位符（由 [PromptTemplate.render] 保证），避免复制出残缺提示词。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromptFillSheet(
    title: String,
    content: String,
    onDismiss: () -> Unit,
    onCopyRendered: (String) -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val variables = remember(content) { PromptTemplate.extractVariables(content) }
    val values = remember(content) { mutableStateMapOf<String, String>() }
    val rendered = PromptTemplate.render(content, values)

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = "填空并复制",
        code = "PROMPT // TEMPLATE",
        subtitle = "$title · 共 ${variables.size} 个变量（留空保留原占位符）"
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = if (isMarathon) 12.dp else 0.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!isMarathon) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "填空并复制",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "$title · 共 ${variables.size} 个变量（留空则保留原占位符）",
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                }
            }

            variables.forEach { varName ->
                OutlinedTextField(
                    value = values[varName].orEmpty(),
                    onValueChange = { values[varName] = it },
                    label = { Text(varName, fontSize = 12.5.sp) },
                    maxLines = 3,
                    shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.borderStrong,
                        focusedLabelColor = c.accent,
                        unfocusedLabelColor = c.textSecondary,
                        cursorColor = c.accent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            BkSectionLabel("成品预览")
            val previewShape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(previewShape)
                    .background(if (isMarathon) c.background else c.surfaceMuted)
                    .then(if (isMarathon) Modifier.border(1.dp, c.borderStrong) else Modifier)
                    .padding(horizontal = 12.dp, vertical = 11.dp)
            ) {
                Text(
                    text = rendered,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    color = c.textPrimary
                )
            }

            Spacer(Modifier.height(2.dp))
            BkPrimaryButton(text = "复制成品提示词", onClick = { onCopyRendered(rendered) })
        }
    }
}

/**
 * 沉浸式参考图查看器：双指缩放 / 双击放大 / 保存相册 / 系统分享。
 *
 * 图片解码始终在 [Dispatchers.IO]，手势缩放、平移与保存/分享反馈都在弹窗内完成，
 * 无需退出看图即可确认操作结果。
 */
@Composable
private fun PromptImageViewerDialog(
    bytes: ByteArray,
    titleHint: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        // 解码放 IO 线程：全屏原图在主线程同步 decode 会明显卡顿
        val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = bytes) {
            value = withContext(Dispatchers.IO) {
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
        var scale by remember(bytes) { mutableStateOf(1f) }
        var offset by remember(bytes) { mutableStateOf(Offset.Zero) }
        var containerSize by remember { mutableStateOf(IntSize.Zero) }
        var saving by remember(bytes) { mutableStateOf(false) }
        var feedback by remember(bytes) { mutableStateOf<String?>(null) }
        var lastFeedback by remember(bytes) { mutableStateOf("") }
        var feedbackTick by remember(bytes) { mutableIntStateOf(0) }

        // 每 2 秒自动淡出反馈胶囊；用递增计数作 key，保证连续两次同样文案也会重新计时
        LaunchedEffect(feedbackTick) {
            if (feedbackTick > 0) {
                delay(2000)
                feedback = null
            }
        }

        fun showFeedback(message: String) {
            lastFeedback = message
            feedback = message
            feedbackTick++
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xF2000000))
                .onSizeChanged { containerSize = it }
        ) {
            val image = bitmap
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(bytes) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            if (nextScale <= 1.01f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                val maxX = (containerSize.width * (nextScale - 1f)) / 2f
                                val maxY = (containerSize.height * (nextScale - 1f)) / 2f
                                scale = nextScale
                                offset = Offset(
                                    x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                )
                            }
                        }
                    }
                    .pointerInput(bytes) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                    offset = Offset.Zero
                                }
                            },
                            onTap = {
                                // 放大状态下单击不退出，避免误关
                                if (scale <= 1.05f) onDismiss()
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (image == null) {
                    // 加载中的克制占位，避免整屏黑闪
                    Box(Modifier.fillMaxSize().background(Color(0x14FFFFFF)))
                } else {
                    Image(
                        bitmap = image,
                        contentDescription = "查看图片",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                    )
                }
            }

            // 顶栏浮层：缩放倍数胶囊 + 关闭
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (scale > 1.05f) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x59FFFFFF))
                            .tactileClickable(pressedScale = 0.92f) {
                                scale = 1f
                                offset = Offset.Zero
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${(scale * 10f).roundToInt() / 10f}×",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0x66FFFFFF))
                        .tactileClickable(pressedScale = 0.9f) { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "关闭",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // 底部操作胶囊：保存相册 / 分享
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xA6141418))
                    .border(BorderStroke(0.5.dp, Color(0x33FFFFFF)), RoundedCornerShape(999.dp))
                    .padding(horizontal = 7.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .tactileClickable(enabled = !saving, pressedScale = 0.94f, haptic = true) {
                            saving = true
                            scope.launch {
                                val ok = ImageExporter.saveToGallery(context, bytes, titleHint)
                                saving = false
                                showFeedback(if (ok) "已保存到相册" else "保存失败")
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BkDownloadGlyph(tint = Color.White, modifier = Modifier.size(15.dp))
                    Text(
                        text = "保存相册",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }

                Box(Modifier.width(0.5.dp).height(18.dp).background(Color(0x33FFFFFF)))

                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .tactileClickable(pressedScale = 0.94f, haptic = true) {
                            scope.launch {
                                val ok = ImageExporter.shareImage(context, bytes, titleHint)
                                if (!ok) showFeedback("无法调起系统分享")
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "分享",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            // 保存/分享反馈：底部胶囊正上方浮现 2 秒
            AnimatedVisibility(
                visible = feedback != null,
                enter = fadeIn(tween(160)) + slideInVertically(tween(200)) { it / 2 },
                exit = fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 78.dp)
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xE61E1E22))
                        .border(BorderStroke(0.5.dp, Color(0x33FFFFFF)), RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = lastFeedback,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

/** 极简下载箭头（纯 Canvas，零扩展图标库依赖）。 */
@Composable
private fun BkDownloadGlyph(tint: Color, modifier: Modifier = Modifier.size(15.dp)) {
    Canvas(modifier) {
        val stroke = 1.6.dp.toPx()
        val cap = StrokeCap.Round
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val shaftTop = h * 0.10f
        val shaftBottom = h * 0.58f
        drawLine(tint, Offset(cx, shaftTop), Offset(cx, shaftBottom), stroke, cap)
        drawLine(tint, Offset(cx, shaftBottom), Offset(cx - w * 0.24f, shaftBottom - w * 0.24f), stroke, cap)
        drawLine(tint, Offset(cx, shaftBottom), Offset(cx + w * 0.24f, shaftBottom - w * 0.24f), stroke, cap)
        val trayY = h * 0.88f
        drawLine(tint, Offset(w * 0.14f, trayY), Offset(w * 0.86f, trayY), stroke, cap)
    }
}

@Composable
private fun PromptImagesGallery(images: List<PromptImage>, onOpen: (ByteArray) -> Unit) {
    if (images.isEmpty()) return
    val c = BkTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BkSectionLabel("图片示例（${images.size}）")
        val sorted = remember(images) { images.sortedBy { it.sort } }
        val rows = sorted.chunked(2)
        rows.forEach { pair ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { img ->
                    // 缩略图异步解码：不做主线程同步 decode
                    val bmp by produceState<ImageBitmap?>(initialValue = null, key1 = img.id) {
                        value = withContext(Dispatchers.IO) {
                            android.graphics.BitmapFactory
                                .decodeByteArray(img.image, 0, img.image.size)
                                ?.asImageBitmap()
                        }
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(150.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.surfaceMuted)
                            .border(0.5.dp, c.border, RoundedCornerShape(14.dp))
                            .tactileClickable(pressedScale = 0.97f) { onOpen(img.image) }
                    ) {
                        bmp?.let { image ->
                            Image(
                                bitmap = image,
                                contentDescription = "图片示例",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
