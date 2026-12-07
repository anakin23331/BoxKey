package com.boxkey.vault.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.boxkey.vault.data.db.VaultGroup
import com.boxkey.vault.ui.theme.BkAdaptiveBottomSheet
import com.boxkey.vault.ui.theme.BkAdaptiveDialog
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.MarathonListItemRow
import com.boxkey.vault.ui.theme.MarathonReticlePlus
import com.boxkey.vault.ui.theme.tactileClickable

/** 详情/卡片里的小标签胶囊 / Marathon 0dp 铭牌。 */
@Composable
fun TagPill(name: String, modifier: Modifier = Modifier) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    Box(
        modifier
            .then(
                if (isMarathon) {
                    Modifier
                        .background(c.surfaceElevated)
                        .border(1.dp, c.border)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.surfaceMuted)
                }
            )
            .padding(horizontal = if (isMarathon) 7.dp else 9.dp, vertical = if (isMarathon) 2.5.dp else 4.dp)
    ) {
        Text(
            text = "# $name",
            fontSize = if (isMarathon) 11.sp else 12.sp,
            fontWeight = if (isMarathon) FontWeight.Bold else FontWeight.Medium,
            fontFamily = if (isMarathon) c.monoFamily else null,
            color = c.textSecondary
        )
    }
}

/** 详情/主页卡片展示所属分组的精致胶囊 / Marathon 0dp 方块分域签。 */
@Composable
fun GroupPill(name: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    Row(
        modifier
            .then(
                if (isMarathon) {
                    Modifier
                        .background(c.accentSoft)
                        .border(1.dp, c.accent.copy(alpha = 0.42f))
                } else {
                    Modifier
                        .clip(RoundedCornerShape(if (compact) 6.dp else 8.dp))
                        .background(c.accentSoft)
                }
            )
            .padding(
                horizontal = if (compact) 6.dp else 9.dp,
                vertical = if (compact) 2.dp else 4.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .size(if (compact) 3.5.dp else 4.dp)
                .then(if (isMarathon) Modifier else Modifier.clip(CircleShape))
                .background(c.accent)
        )
        Text(
            text = name,
            fontSize = if (compact) 10.sp else 11.5.sp,
            fontWeight = if (isMarathon) FontWeight.Bold else FontWeight.SemiBold,
            fontFamily = if (isMarathon) c.monoFamily else null,
            color = c.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 编辑页标签选择器：已有标签弹性点选 + 回车/按钮快速添加。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagChipsEditor(
    allTags: List<String>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onAdd: (String) -> Unit
) {
    val c = BkTheme.colors
    var input by remember { mutableStateOf("") }

    fun submitNew() {
        val n = input.trim()
        if (n.isNotEmpty()) {
            onAdd(n)
            input = ""
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val shown = (selected + allTags).distinct().sorted()
        if (shown.isEmpty()) {
            Text(
                "暂无标签，可在下方输入并回车添加",
                fontSize = 12.5.sp,
                color = c.textTertiary
            )
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                shown.forEach { name ->
                    val isSel = name in selected
                    val bg by animateColorAsState(if (isSel) c.accentSoft else c.surfaceMuted, tween(150), label = "tagBg")
                    val fg by animateColorAsState(if (isSel) c.accent else c.textSecondary, tween(150), label = "tagFg")
                    val stroke by animateColorAsState(if (isSel) c.accent.copy(alpha = 0.45f) else c.border, tween(150), label = "tagStroke")
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .border(0.75.dp, stroke, RoundedCornerShape(999.dp))
                            .tactileClickable(pressedScale = 0.94f, haptic = true) { onToggle(name) }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isSel) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
                        }
                        Text(
                            text = name,
                            fontSize = 12.5.sp,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                            color = fg
                        )
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("输入新标签", fontSize = 14.sp, color = c.textTertiary) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accent,
                    unfocusedBorderColor = c.border,
                    focusedContainerColor = c.surface,
                    unfocusedContainerColor = c.surfaceMuted.copy(alpha = 0.4f)
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitNew() }),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (input.isNotBlank()) c.accent else c.surfaceMuted)
                    .tactileClickable(enabled = input.isNotBlank(), pressedScale = 0.92f, haptic = true) { submitNew() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = "添加标签",
                    tint = if (input.isNotBlank()) c.onAccent else c.textTertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/* ============ 紧凑单行分组选择器（编辑页顶部不占高） ============ */

@Composable
private fun GroupChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    val bg by animateColorAsState(if (selected) c.accent else c.surfaceMuted, tween(150), label = "grpBg")
    val fg by animateColorAsState(if (selected) c.onAccent else c.textPrimary.copy(alpha = 0.82f), tween(150), label = "grpFg")

    Row(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
        }
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}

/**
 * 编辑页单行横向分组选择器：无论多少分组都只占 1 行高度，
 * 右侧固定「+ 新建」按钮，绝不把表单主体挤到屏外。
 */
@Composable
fun GroupSelector(
    groups: List<VaultGroup>,
    selectedGroupId: Long?,
    onSelect: (Long?) -> Unit,
    onCreateGroup: (String) -> Unit
) {
    val c = BkTheme.colors
    var showCreate by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "none") {
                GroupChip(label = "未分组", selected = selectedGroupId == null) { onSelect(null) }
            }
            items(groups, key = { it.id }) { g ->
                GroupChip(label = g.name, selected = selectedGroupId == g.id) { onSelect(g.id) }
            }
        }

        // 固定在右侧，不会被分组列表挤出屏幕
        Row(
            Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(c.accentSoft)
                .tactileClickable(pressedScale = 0.93f, haptic = true) { showCreate = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = "新建分组", tint = c.accent, modifier = Modifier.size(15.dp))
            Text("新建", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.accent)
        }
    }

    if (showCreate) {
        GroupNameDialog(
            title = "新建分组",
            initial = "",
            confirmText = "创建",
            onDismiss = { showCreate = false },
            onConfirm = { name ->
                onCreateGroup(name)
                showCreate = false
            }
        )
    }
}

@Composable
private fun GroupNameDialog(
    title: String,
    initial: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    var name by remember { mutableStateOf(initial) }

    fun submit() {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) onConfirm(trimmed)
    }

    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = title,
        code = "VAULT // GROUP",
        confirmText = confirmText,
        onConfirm = { submit() },
        confirmEnabled = name.isNotBlank(),
        dismissText = "取消"
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            placeholder = { Text("分组名称", fontSize = 14.sp, color = c.textTertiary) },
            singleLine = true,
            shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = c.accent,
                unfocusedBorderColor = c.borderStrong
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/* ============ 2×3 极简圆点握把（纯 Canvas，绝不依赖 material-icons-extended） ============ */

@Composable
private fun GroupDragHandle(active: Boolean) {
    val c = BkTheme.colors
    val tint by animateColorAsState(
        targetValue = if (active) c.accent else c.textTertiary,
        animationSpec = tween(150),
        label = "groupGripTint"
    )
    Canvas(
        Modifier
            .width(12.dp)
            .height(18.dp)
    ) {
        val radius = 1.4.dp.toPx()
        val xs = floatArrayOf(size.width * 0.30f, size.width * 0.70f)
        val ys = floatArrayOf(size.height * 0.17f, size.height * 0.50f, size.height * 0.83f)
        xs.forEach { x ->
            ys.forEach { y -> drawCircle(color = tint, radius = radius, center = Offset(x, y)) }
        }
    }
}

/* ============ 分组管理面板（带条目数、防键盘遮挡） ============ */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupManageSheet(
    groups: List<VaultGroup>,
    scopeLabel: String = "",
    groupCounts: Map<Long, Int> = emptyMap(),
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onReorder: (List<Long>) -> Unit = {}
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val defaultRowHeightPx = with(LocalDensity.current) { 62.dp.toPx() }

    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<VaultGroup?>(null) }
    var deleteTarget by remember { mutableStateOf<VaultGroup?>(null) }

    /* ---------- 丝滑自定义拖拽排序（本地顺序驱动，绝不让外部重组打断手势） ---------- */
    var ordered by remember { mutableStateOf(groups) }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    /** 最近一次提交给仓库的顺序：用于忽略「数据库还没写回」的旧发射，避免松手瞬间回弹。 */
    var committedIds by remember { mutableStateOf<List<Long>?>(null) }
    val rowHeights = remember { mutableStateMapOf<Long, Float>() }

    // pointerInput 协程只随 group.id 重建，用最新值快照避免读到旧的分组列表
    val latestGroups by rememberUpdatedState(groups)

    LaunchedEffect(groups, draggingId) {
        if (draggingId == null) {
            val incoming = groups.map { it.id }
            val expected = committedIds
            val staleOldOrder = expected != null &&
                incoming != expected &&
                incoming.toSet() == expected.toSet()
            if (!staleOldOrder) {
                committedIds = null
                ordered = groups
            }
        }
    }

    fun commitOrder() {
        val ids = ordered.map { it.id }
        if (ids != latestGroups.map { it.id }) {
            committedIds = ids
            onReorder(ids)
        }
    }

    fun submitNew() {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            onCreate(trimmed)
            newName = ""
        }
    }

    val isMarathon = BkTheme.isMarathon
    val sheetTitle = if (scopeLabel.isBlank()) "管理分组" else "管理${scopeLabel}分组"
    val sheetSubtitle = when {
        groups.size >= 2 && scopeLabel.isNotBlank() ->
            "按住左侧握把上下拖动排序 · 仅作用于${scopeLabel}"
        groups.size >= 2 -> "按住左侧握把上下拖动排序"
        scopeLabel.isBlank() -> "用分组整理条目"
        else -> "仅作用于${scopeLabel}，与其他类型完全独立"
    }

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = sheetTitle,
        code = "VAULT // GROUPS",
        subtitle = sheetSubtitle
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                // 拖拽期间禁用面板滚动，避免手势被 ModalBottomSheet 抢走
                .verticalScroll(rememberScrollState(), enabled = draggingId == null)
                .padding(horizontal = 20.dp)
                .padding(top = if (isMarathon) 14.dp else 0.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!isMarathon) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = sheetTitle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = sheetSubtitle,
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("输入新分组名称", fontSize = 14.sp, color = c.textTertiary) },
                    singleLine = true,
                    shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = if (isMarathon) c.borderStrong else c.border,
                        focusedContainerColor = c.surface,
                        unfocusedContainerColor = if (isMarathon) c.background else c.surfaceMuted.copy(alpha = 0.45f)
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitNew() }),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                val addBtnShape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp)
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(addBtnShape)
                        .background(if (newName.isNotBlank()) c.accent else c.surfaceMuted)
                        .then(if (isMarathon) Modifier.border(1.dp, if (newName.isNotBlank()) c.accent else c.borderStrong) else Modifier)
                        .tactileClickable(enabled = newName.isNotBlank(), pressedScale = 0.92f, haptic = true) { submitNew() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "创建分组",
                        tint = if (newName.isNotBlank()) c.onAccent else c.textTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (groups.isEmpty()) {
                Text(
                    text = "还没有${scopeLabel}分组，输入名称即可创建",
                    fontSize = 13.sp,
                    color = c.textTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                )
            } else {
                val sortable = ordered.size >= 2
                BkGroupCard {
                    ordered.forEachIndexed { index, group ->
                        if (index > 0) BkGroupDivider(startIndent = if (sortable) 38.dp else 16.dp)
                        key(group.id) {
                            val dragging = draggingId == group.id
                            val dragScale by animateFloatAsState(
                                targetValue = if (dragging) 1.02f else 1f,
                                animationSpec = BkMotion.snappy(),
                                label = "groupDragScale"
                            )
                            val count = groupCounts[group.id]
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { rowHeights[group.id] = it.size.height.toFloat() }
                                    .zIndex(if (dragging) 1f else 0f)
                                    .graphicsLayer {
                                        translationY = if (dragging) dragOffsetY else 0f
                                        scaleX = dragScale
                                        scaleY = dragScale
                                    },
                                shape = if (dragging) RoundedCornerShape(12.dp) else RoundedCornerShape(0.dp),
                                color = if (dragging) c.surfaceElevated else Color.Transparent,
                                contentColor = c.textPrimary,
                                border = if (dragging) {
                                    BorderStroke(0.75.dp, c.accent.copy(alpha = 0.45f))
                                } else null,
                                shadowElevation = if (dragging) 6.dp else 0.dp
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = if (sortable) 0.dp else 16.dp,
                                            end = 8.dp,
                                            top = 6.dp,
                                            bottom = 6.dp
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (sortable) {
                                        // 握把即拖拽热区：零长按延迟，抓起来就走
                                        Box(
                                            Modifier
                                                .width(38.dp)
                                                .height(44.dp)
                                                .pointerInput(group.id) {
                                                    detectDragGestures(
                                                        onDragStart = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            dragOffsetY = 0f
                                                            draggingId = group.id
                                                        },
                                                        onDrag = { change, dragAmount ->
                                                            // 消费事件，绝不让 ModalBottomSheet 借机下滑关闭
                                                            change.consume()
                                                            dragOffsetY += dragAmount.y
                                                            val idx = ordered.indexOfFirst { it.id == group.id }
                                                            if (idx >= 0) {
                                                                when {
                                                                    dragOffsetY > 0f && idx < ordered.lastIndex -> {
                                                                        val nextH = rowHeights[ordered[idx + 1].id]
                                                                            ?: defaultRowHeightPx
                                                                        if (dragOffsetY > nextH * 0.55f) {
                                                                            ordered = ordered.toMutableList().apply {
                                                                                val moved = this[idx]
                                                                                this[idx] = this[idx + 1]
                                                                                this[idx + 1] = moved
                                                                            }
                                                                            dragOffsetY -= nextH
                                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                        }
                                                                    }
                                                                    dragOffsetY < 0f && idx > 0 -> {
                                                                        val prevH = rowHeights[ordered[idx - 1].id]
                                                                            ?: defaultRowHeightPx
                                                                        if (dragOffsetY < -prevH * 0.55f) {
                                                                            ordered = ordered.toMutableList().apply {
                                                                                val moved = this[idx]
                                                                                this[idx] = this[idx - 1]
                                                                                this[idx - 1] = moved
                                                                            }
                                                                            dragOffsetY += prevH
                                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        },
                                                        onDragEnd = {
                                                            commitOrder()
                                                            draggingId = null
                                                            dragOffsetY = 0f
                                                        },
                                                        onDragCancel = {
                                                            commitOrder()
                                                            draggingId = null
                                                            dragOffsetY = 0f
                                                        }
                                                    )
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            GroupDragHandle(active = dragging)
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = group.name,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = c.textPrimary
                                        )
                                        if (count != null) {
                                            Text(
                                                text = "$count 项",
                                                fontSize = 11.5.sp,
                                                color = c.textTertiary
                                            )
                                        }
                                    }
                                    Text(
                                        text = "重命名",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.textSecondary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .tactileClickable(pressedScale = 0.92f, haptic = true) { renameTarget = group }
                                            .padding(horizontal = 9.dp, vertical = 7.dp)
                                    )
                                    Text(
                                        text = "删除",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.danger,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .tactileClickable(pressedScale = 0.92f, haptic = true) { deleteTarget = group }
                                            .padding(horizontal = 9.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { group ->
        GroupNameDialog(
            title = "重命名分组",
            initial = group.name,
            confirmText = "保存",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                onRename(group.id, name)
                renameTarget = null
            }
        )
    }

    deleteTarget?.let { group ->
        BkAdaptiveDialog(
            onDismissRequest = { deleteTarget = null },
            title = "删除「${group.name}」？",
            code = "VAULT // DEL_GROUP",
            danger = true,
            confirmText = "删除",
            onConfirm = { onDelete(group.id); deleteTarget = null },
            dismissText = "取消"
        ) {
            Text(
                "删除分组不会删除里面的条目，它们将自动回到「未分组」。",
                fontSize = 13.5.sp,
                color = c.textSecondary,
                lineHeight = 20.sp
            )
        }
    }
}

/* ============ 批量/单条 移至分组面板 ============ */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchGroupSheet(
    scopeLabel: String,
    selectedCount: Int,
    groups: List<VaultGroup>,
    onDismiss: () -> Unit,
    onApplyGroup: (Long?) -> Unit,
    onCreateAndApply: (String) -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    var newName by remember { mutableStateOf("") }

    fun submitNew() {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            onCreateAndApply(trimmed)
            newName = ""
        }
    }

    val sheetTitle = if (selectedCount <= 1) "设置${scopeLabel}分组" else "将 $selectedCount 项${scopeLabel}移至分组"
    val sheetSubtitle = "点选分组立即生效，或输入名称新建并移入"

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = sheetTitle,
        code = "VAULT // ASSIGN_GROUP",
        subtitle = sheetSubtitle
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = if (isMarathon) 14.dp else 0.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!isMarathon) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = sheetTitle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = sheetSubtitle,
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("新建${scopeLabel}分组并移入", fontSize = 14.sp, color = c.textTertiary) },
                    singleLine = true,
                    shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = if (isMarathon) c.borderStrong else c.border,
                        focusedContainerColor = c.surface,
                        unfocusedContainerColor = if (isMarathon) c.background else c.surfaceMuted.copy(alpha = 0.45f)
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitNew() }),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                val addBtnShape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp)
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(addBtnShape)
                        .background(if (newName.isNotBlank()) c.accent else c.surfaceMuted)
                        .then(if (isMarathon) Modifier.border(1.dp, if (newName.isNotBlank()) c.accent else c.borderStrong) else Modifier)
                        .tactileClickable(enabled = newName.isNotBlank(), pressedScale = 0.92f, haptic = true) { submitNew() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "新建分组并移入",
                        tint = if (newName.isNotBlank()) c.onAccent else c.textTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            BkGroupCard {
                if (isMarathon) {
                    MarathonListItemRow(
                        onClick = { onApplyGroup(null) },
                        burstVariant = BurstVariant.RETICLE
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(Modifier.size(7.dp).background(c.textTertiary.copy(alpha = 0.45f)))
                            Text("移出分组（未分组）", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = c.textSecondary, modifier = Modifier.weight(1f))
                        }
                    }
                    groups.forEach { group ->
                        BkGroupDivider(startIndent = 16.dp)
                        MarathonListItemRow(
                            onClick = { onApplyGroup(group.id) },
                            burstVariant = BurstVariant.RETICLE
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(Modifier.size(7.dp).background(c.accent))
                                Text(group.name, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = c.textPrimary, modifier = Modifier.weight(1f))
                                MarathonReticlePlus(symbol = ">", size = 22.dp)
                            }
                        }
                    }
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .tactileClickable(pressedScale = 0.98f, haptic = true) { onApplyGroup(null) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(c.textTertiary.copy(alpha = 0.45f)))
                        Text("移出分组（未分组）", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = c.textSecondary, modifier = Modifier.weight(1f))
                    }
                    groups.forEach { group ->
                        BkGroupDivider(startIndent = 16.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .tactileClickable(pressedScale = 0.98f, haptic = true) { onApplyGroup(group.id) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(c.accent))
                            Text(group.name, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = c.textPrimary, modifier = Modifier.weight(1f))
                            Text("移入", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.accent)
                        }
                    }
                }
            }
        }
    }
}

/* ============ 卡片长按统一底部操作面板（Action Sheet） ============ */

data class BkSheetAction(
    val label: String,
    val icon: ImageVector? = null,
    val danger: Boolean = false,
    val onClick: () -> Unit,
    val customIcon: (@Composable (Color) -> Unit)? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryActionSheet(
    title: String,
    subtitle: String? = null,
    actions: List<BkSheetAction>,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    if (isMarathon) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            containerColor = c.surface,
            dragHandle = null,
            shape = RoundedCornerShape(0.dp)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                // 1:1 `.mui-modal-head` 实心主色合约顶栏
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(c.accent)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "ACTION // DISPATCH",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        letterSpacing = 1.2.sp,
                        color = c.onAccent.copy(alpha = 0.78f)
                    )
                    Text(
                        text = title,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.onAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            fontSize = 11.5.sp,
                            fontFamily = c.monoFamily,
                            color = c.onAccent.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .border(1.dp, c.borderStrong)
                ) {
                    actions.forEachIndexed { idx, act ->
                        if (idx > 0) BkGroupDivider(startIndent = 0.dp)
                        val color = if (act.danger) c.danger else c.textPrimary
                        val iconTint = if (act.danger) c.danger else c.accent
                        MarathonListItemRow(
                            onClick = {
                                onDismiss()
                                act.onClick()
                            },
                            accentColor = if (act.danger) c.danger else c.accent,
                            burstVariant = BurstVariant.SHARDS
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                when {
                                    act.customIcon != null -> act.customIcon.invoke(iconTint)
                                    act.icon != null -> Icon(act.icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
                                }
                                Text(
                                    text = act.label,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = color,
                                    modifier = Modifier.weight(1f)
                                )
                                MarathonReticlePlus(
                                    symbol = if (act.danger) "!" else ">",
                                    size = 20.dp,
                                    accentColor = if (act.danger) c.danger else c.accent
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 12.5.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            BkGroupCard {
                actions.forEachIndexed { idx, act ->
                    if (idx > 0) BkGroupDivider(startIndent = 48.dp)
                    val color = if (act.danger) c.danger else c.textPrimary
                    val iconTint = if (act.danger) c.danger else c.textSecondary
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .tactileClickable(pressedScale = 0.98f, haptic = true) {
                                onDismiss()
                                act.onClick()
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        when {
                            act.customIcon != null -> act.customIcon.invoke(iconTint)
                            act.icon != null -> Icon(act.icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
                        }
                        Text(act.label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = color)
                    }
                }
            }
        }
    }
}
