package com.boxkey.vault.ui.home

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.boxkey.vault.R
import com.boxkey.vault.data.HomeSortOrder
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.Tag
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkLanWorkbenchGlyph
import com.boxkey.vault.ui.theme.BkAdaptiveBottomSheet
import com.boxkey.vault.ui.theme.BkAdaptiveDialog
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.MarathonCheckbox
import com.boxkey.vault.ui.theme.MarathonMicroMatrix
import com.boxkey.vault.ui.theme.MicroMatrixShape
import com.boxkey.vault.ui.theme.MicroMatrixVariant
import com.boxkey.vault.ui.theme.marathonClickBurst
import com.boxkey.vault.ui.theme.rememberMarathonBurstState
import com.boxkey.vault.ui.theme.tactileClickable

/* ============ 枚举 → 本地化文案映射（不改动 SettingsStore / HomeViewModel 中的枚举定义） ============ */

/** [GroupScope] → 分组域展示名资源（账号 / AI 配置 / 提示词 / 2FA）。 */
@StringRes
internal fun groupScopeLabelRes(scope: GroupScope): Int = when (scope) {
    GroupScope.ACCOUNT -> R.string.home_group_scope_accounts
    GroupScope.AI -> R.string.home_group_scope_ai
    GroupScope.PROMPT -> R.string.home_group_scope_prompts
    GroupScope.TOTP -> R.string.home_group_scope_totp
}

/** [HomeSortOrder] → 排序方式展示名资源（菜单里逐项展示）。 */
@StringRes
internal fun sortOrderLabelRes(order: HomeSortOrder): Int = when (order) {
    HomeSortOrder.RECENT_USED -> R.string.home_sort_recent
    HomeSortOrder.NAME_ASC -> R.string.home_sort_name_asc
    HomeSortOrder.UPDATED_DESC -> R.string.home_sort_updated
}

/* ============ 搜索栏内嵌标签筛选按钮 + 弹窗 ============ */

@Composable
internal fun TagSearchTrigger(
    activeTag: String?,
    onOpenSheet: () -> Unit,
    onClear: () -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val active = activeTag != null
    val tagChipLabel = stringResource(R.string.home_tag_chip)
    val clearTagDescription = stringResource(R.string.home_cd_clear_tag)
    val chipShape = RoundedCornerShape(if (isMarathon) 0.dp else 9.dp)
    Row(
        Modifier
            .padding(start = 4.dp)
            .clip(chipShape)
            .background(if (active) c.accentSoft else c.surfaceMuted)
            .border(if (isMarathon) 1.dp else 0.5.dp, if (active) c.accent.copy(alpha = 0.55f) else c.border, chipShape)
            .tactileClickable(pressedScale = 0.93f, haptic = true, onClick = onOpenSheet)
            .padding(start = 9.dp, end = if (active) 5.dp else 9.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = if (activeTag != null) "# $activeTag" else tagChipLabel,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) c.accent else c.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (active) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .tactileClickable(pressedScale = 0.85f, haptic = true, onClick = onClear),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Close, contentDescription = clearTagDescription, tint = c.accent, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TagFilterSheet(
    tagEntities: List<Tag>,
    selected: String?,
    onSelect: (String?) -> Unit,
    onRename: (Long, String, String) -> Unit,
    onDelete: (Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = BkTheme.colors
    var managing by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Tag?>(null) }
    var deleteTarget by remember { mutableStateOf<Tag?>(null) }

    val tagFilterTitle = stringResource(R.string.home_tag_filter_title)
    val tagManageTitle = stringResource(R.string.home_tag_manage_title)
    val tagClearLabel = stringResource(R.string.home_tag_clear)
    val tagManageLabel = stringResource(R.string.home_tag_manage)
    val doneLabel = stringResource(R.string.common_done)
    val tagAllLabel = stringResource(R.string.home_tag_all)
    val tagEmptyLabel = stringResource(R.string.home_tag_empty)
    val tagRenameLabel = stringResource(R.string.home_tag_rename)
    val deleteLabel = stringResource(R.string.common_delete)
    val cancelLabel = stringResource(R.string.common_cancel)
    val tagManageHint = stringResource(R.string.home_tag_manage_hint)
    val tagRenameTitle = stringResource(R.string.home_tag_rename_title)

    val isMarathon = BkTheme.isMarathon

    BkAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        title = if (managing) tagManageTitle else tagFilterTitle,
        code = if (managing) "VAULT // MANAGE_TAGS" else "VAULT // TAG_FILTER"
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = if (isMarathon) 14.dp else 0.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!isMarathon) {
                    Text(
                        text = if (managing) tagManageTitle else tagFilterTitle,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Text(
                        text = "TAGS // ${tagEntities.size}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        color = c.textTertiary,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!managing && selected != null) {
                    Text(
                        text = tagClearLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(if (isMarathon) 0.dp else 8.dp))
                            .tactileClickable(pressedScale = 0.92f) { onSelect(null) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                if (tagEntities.isNotEmpty() || managing) {
                    Text(
                        text = if (managing) doneLabel else tagManageLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isMarathon) c.accent else c.textSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(if (isMarathon) 0.dp else 8.dp))
                            .tactileClickable(pressedScale = 0.92f, haptic = true) { managing = !managing }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (!managing) {
                // 普通态：保持清爽的胶囊点选筛选
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BkFilterPill(
                        label = tagAllLabel,
                        selected = selected == null,
                        onClick = { onSelect(null) },
                        compact = true
                    )
                    tagEntities.forEach { t ->
                        BkFilterPill(
                            label = "# ${t.name}",
                            selected = selected == t.name,
                            onClick = { onSelect(t.name) },
                            compact = true
                        )
                    }
                }
            } else if (tagEntities.isEmpty()) {
                Text(
                    text = tagEmptyLabel,
                    fontSize = 13.sp,
                    color = c.textTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                )
            } else {
                // 管理态：与分组管理面板 100% 同一套分组卡片视觉
                BkGroupCard {
                    tagEntities.forEachIndexed { index, t ->
                        if (index > 0) BkGroupDivider(startIndent = 16.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "# ${t.name}",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = tagRenameLabel,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tactileClickable(pressedScale = 0.92f, haptic = true) { renameTarget = t }
                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                            )
                            Text(
                                text = deleteLabel,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tactileClickable(pressedScale = 0.92f, haptic = true) { deleteTarget = t }
                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
                Text(
                    text = tagManageHint,
                    fontSize = 11.5.sp,
                    color = c.textTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    renameTarget?.let { t ->
        TagNameDialog(
            title = tagRenameTitle,
            initial = t.name,
            takenNames = tagEntities.filter { it.id != t.id }.map { it.name }.toSet(),
            confirmText = stringResource(R.string.common_save),
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                onRename(t.id, t.name, name)
                renameTarget = null
            }
        )
    }

    deleteTarget?.let { t ->
        BkAdaptiveDialog(
            onDismissRequest = { deleteTarget = null },
            title = stringResource(R.string.home_tag_delete_title, t.name),
            code = "VAULT // DEL_TAG",
            danger = true,
            confirmText = deleteLabel,
            onConfirm = { onDelete(t.id, t.name); deleteTarget = null },
            dismissText = cancelLabel
        ) {
            Text(
                stringResource(R.string.home_tag_delete_desc),
                fontSize = 13.5.sp,
                color = c.textSecondary,
                lineHeight = 20.sp
            )
        }
    }
}

@Composable
internal fun TagNameDialog(
    title: String,
    initial: String,
    takenNames: Set<String> = emptySet(),
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    var name by remember { mutableStateOf(initial) }
    val trimmed = name.trim()
    val duplicated = trimmed.isNotEmpty() && trimmed in takenNames
    val canSave = trimmed.isNotEmpty() && !duplicated

    fun submit() {
        if (canSave) onConfirm(trimmed)
    }

    BkAdaptiveDialog(
        onDismissRequest = onDismiss,
        title = title,
        code = "VAULT // TAG_EDIT",
        confirmText = confirmText,
        onConfirm = { submit() },
        confirmEnabled = canSave,
        dismissText = stringResource(R.string.common_cancel)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = {
                    Text(
                        stringResource(R.string.home_tag_name_placeholder),
                        fontSize = 14.sp,
                        color = c.textTertiary
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = if (duplicated) c.danger else c.accent,
                    unfocusedBorderColor = if (duplicated) c.danger else c.borderStrong
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth()
            )
            if (duplicated) {
                Text(
                    stringResource(R.string.home_tag_duplicate),
                    fontSize = 12.sp,
                    color = c.danger
                )
            }
        }
    }
}

/* ============ 顶栏与分组工具下拉选择器 ============ */

@Composable
internal fun TopActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color? = null
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val shape = RoundedCornerShape(if (isMarathon) 0.dp else 10.dp)
    val burstState = rememberMarathonBurstState()
    Box(
        Modifier
            .size(34.dp)
            .then(
                if (!c.isDark && !isMarathon) Modifier.shadow(
                    elevation = 0.75.dp,
                    shape = shape,
                    ambientColor = Color(0x0F000000),
                    spotColor = Color(0x12000000)
                ) else Modifier
            )
            .clip(shape)
            .background(c.surface)
            .border(if (isMarathon) 1.dp else 0.5.dp, if (isMarathon) c.borderStrong else c.border, shape)
            .then(if (isMarathon) Modifier.marathonClickBurst(burstState, BurstVariant.RETICLE, tint ?: c.accent) else Modifier)
            .tactileClickable(pressedScale = 0.9f, haptic = true) {
                if (isMarathon) burstState.fire()
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: c.textSecondary,
            modifier = Modifier.size(17.dp)
        )
    }
}

/**
 * 首页顶栏「局域网工作台」紧凑图标入口（与回收站、锁定、设置保持统一 34dp 视觉栅格，
 * 把充裕的水平空间留给左上角分区标题，杜绝窄屏与大字号下标题被挤压成省略号）。
 *
 * 未运行 → 品牌色柔和底 + 显示器图标；
 * 已运行 → 翡翠绿柔和底 + 绿色显示器图标 + 右上角运行态绿点。
 */
@Composable
internal fun LanWorkbenchTopButton(running: Boolean, onClick: () -> Unit) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val shape = RoundedCornerShape(if (isMarathon) 0.dp else 10.dp)
    val label = stringResource(
        if (running) R.string.home_lan_running else R.string.home_lan_workbench
    )
    val bg by animateColorAsState(
        targetValue = if (running) c.okSoft else c.accentSoft,
        animationSpec = tween(160),
        label = "lanWorkbenchBg"
    )
    val stroke by animateColorAsState(
        targetValue = if (running) c.ok.copy(alpha = if (isMarathon) 0.75f else 0.35f) else c.accent.copy(alpha = if (isMarathon) 0.55f else 0.28f),
        animationSpec = tween(160),
        label = "lanWorkbenchStroke"
    )
    val glyphTint by animateColorAsState(
        targetValue = if (running) c.ok else c.accent,
        animationSpec = tween(160),
        label = "lanWorkbenchTint"
    )
    Box(
        Modifier
            .size(34.dp)
            .then(
                if (!c.isDark && !isMarathon) Modifier.shadow(
                    elevation = 0.75.dp,
                    shape = shape,
                    ambientColor = Color(0x0F000000),
                    spotColor = Color(0x12000000)
                ) else Modifier
            )
            .clip(shape)
            .background(bg)
            .border(if (isMarathon) 1.dp else 0.75.dp, stroke, shape)
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .tactileClickable(pressedScale = 0.9f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isMarathon && running) {
            // 局域网工作台运行态：嵌入 5×4 实时信号均衡器微点阵，一眼辨识在线链路
            MarathonMicroMatrix(
                variant = MicroMatrixVariant.EQUALIZER,
                size = 14.dp,
                color = c.ok,
                shape = MicroMatrixShape.SQUARE,
                speed = 1.0f
            )
        } else {
            BkLanWorkbenchGlyph(tint = glyphTint, modifier = Modifier.size(16.5.dp))
            if (running) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 4.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(c.ok)
                )
            }
        }
    }
}

/**
 * 分组栏右侧紧凑下拉选择器：仅占 40×38dp，把 >85% 的水平空间让给分组标签滑动；
 * 展开后集中提供排序方式（单选直切）、分组管理（新建/拖拽排序）与批量选择。
 */
@Composable
internal fun GroupToolbarDropdownButton(
    expanded: Boolean,
    sortOrder: HomeSortOrder,
    hasGroups: Boolean,
    groupCount: Int,
    canSelect: Boolean,
    onToggle: () -> Unit,
    onDismiss: () -> Unit,
    onSelectSort: (HomeSortOrder) -> Unit,
    onManageGroups: () -> Unit,
    onEnterSelection: () -> Unit,
    onOpenAudit: (() -> Unit)? = null,
    groupSamePlatform: Boolean? = null,
    onToggleGroupSamePlatform: (() -> Unit)? = null
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val customSort = sortOrder != HomeSortOrder.RECENT_USED
    val highlighted = expanded || customSort
    val bg by animateColorAsState(
        targetValue = if (highlighted) c.accentSoft else c.surface,
        animationSpec = tween(160),
        label = "groupToolsBg"
    )
    val stroke by animateColorAsState(
        targetValue = if (highlighted) c.accent.copy(alpha = if (isMarathon) 0.8f else 0.45f) else c.borderStrong.copy(alpha = 0.8f),
        animationSpec = tween(160),
        label = "groupToolsBorder"
    )
    val iconTint by animateColorAsState(
        targetValue = if (highlighted) c.accent else c.textSecondary,
        animationSpec = tween(160),
        label = "groupToolsTint"
    )
    val btnShape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp)

    Box {
        Box(
            Modifier
                .width(42.dp)
                .height(if (isMarathon) 36.dp else 38.dp)
                .then(
                    if (!c.isDark && !highlighted && !isMarathon) Modifier.shadow(
                        elevation = 0.75.dp,
                        shape = btnShape,
                        ambientColor = Color(0x0F000000),
                        spotColor = Color(0x12000000)
                    ) else Modifier
                )
                .clip(btnShape)
                .background(bg)
                .border(if (isMarathon) 1.dp else 0.75.dp, stroke, btnShape)
                .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            TuneSlidersGlyph(tint = iconTint, modifier = Modifier.size(18.dp))
            if (customSort) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 5.dp, end = 5.dp)
                        .size(5.5.dp)
                        .then(if (isMarathon) Modifier else Modifier.clip(CircleShape))
                        .background(c.accent)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            offset = DpOffset(x = 0.dp, y = 6.dp),
            shape = RoundedCornerShape(if (isMarathon) 0.dp else 16.dp),
            containerColor = c.surface,
            tonalElevation = 0.dp,
            shadowElevation = if (c.isDark || isMarathon) 4.dp else 10.dp,
            border = BorderStroke(if (isMarathon) 1.dp else 0.5.dp, if (isMarathon) c.borderStrong else c.border),
            modifier = Modifier.width(224.dp)
        ) {
            Text(
                text = stringResource(R.string.home_sort_menu_header),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textTertiary,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp)
            )
            HomeSortOrder.entries.forEach { order ->
                val selected = order == sortOrder
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) c.accentSoft else Color.Transparent)
                        .tactileClickable(pressedScale = 0.97f, haptic = true) { onSelectSort(order) }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(sortOrderLabelRes(order)),
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) c.accent else c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = stringResource(R.string.home_cd_selected),
                            tint = c.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                thickness = 0.5.dp,
                color = c.border
            )

            // 账号 Tab 专属视图开关：同平台多账号折叠合并 / 平铺显示
            val toggleGrouping = onToggleGroupSamePlatform
            if (groupSamePlatform != null && toggleGrouping != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (groupSamePlatform) c.accentSoft.copy(alpha = 0.55f) else Color.Transparent)
                        .tactileClickable(pressedScale = 0.97f, haptic = true, onClick = toggleGrouping)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.home_group_same_platform_title),
                            fontSize = 13.5.sp,
                            fontWeight = if (groupSamePlatform) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (groupSamePlatform) c.accent else c.textPrimary
                        )
                        Text(
                            text = stringResource(R.string.home_group_same_platform_desc),
                            fontSize = 11.sp,
                            color = c.textTertiary
                        )
                    }
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (groupSamePlatform) c.accent else Color.Transparent)
                            .border(
                                width = if (groupSamePlatform) 0.dp else 1.4.dp,
                                color = if (groupSamePlatform) Color.Transparent else c.borderStrong,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (groupSamePlatform) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = stringResource(R.string.home_cd_selected),
                                tint = c.onAccent,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    thickness = 0.5.dp,
                    color = c.border
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 1.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .tactileClickable(pressedScale = 0.97f, haptic = true, onClick = onManageGroups)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (hasGroups) Icons.Filled.Settings else Icons.Filled.Add,
                    contentDescription = null,
                    tint = c.accent,
                    modifier = Modifier.size(17.dp)
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (hasGroups) {
                            stringResource(R.string.home_group_manage)
                        } else {
                            stringResource(R.string.home_group_new)
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.textPrimary
                    )
                    Text(
                        text = if (hasGroups) {
                            stringResource(R.string.home_group_count, groupCount)
                        } else {
                            stringResource(R.string.home_group_create_hint)
                        },
                        fontSize = 11.5.sp,
                        color = c.textTertiary
                    )
                }
            }

            if (canSelect) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .tactileClickable(pressedScale = 0.97f, haptic = true, onClick = onEnterSelection)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = c.textSecondary,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = stringResource(R.string.home_batch_select),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.textPrimary
                    )
                }
            }

            // 账号 Tab 专属快捷入口：本地密码安全体检（两行文案，保持下拉菜单克制）
            val auditAction = onOpenAudit
            if (auditAction != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .tactileClickable(pressedScale = 0.97f, haptic = true, onClick = auditAction)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(17.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.home_audit_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.textPrimary
                        )
                        Text(
                            text = stringResource(R.string.home_audit_desc),
                            fontSize = 11.5.sp,
                            color = c.textTertiary
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

/** 极简滑块调谐图标（纯 Canvas，直观传达排序与分组设置）。 */
@Composable
internal fun TuneSlidersGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val sw = 1.65.dp.toPx()
        val cap = StrokeCap.Round
        val pad = size.width * 0.12f
        val end = size.width - pad
        val y1 = size.height * 0.28f
        val y2 = size.height * 0.72f
        val k1 = size.width * 0.64f
        val k2 = size.width * 0.36f
        val r = 2.4.dp.toPx()

        drawLine(tint, Offset(pad, y1), Offset(k1 - r, y1), sw, cap)
        drawLine(tint, Offset(k1 + r, y1), Offset(end, y1), sw, cap)
        drawCircle(tint, radius = r, center = Offset(k1, y1), style = Stroke(sw))

        drawLine(tint, Offset(pad, y2), Offset(k2 - r, y2), sw, cap)
        drawLine(tint, Offset(k2 + r, y2), Offset(end, y2), sw, cap)
        drawCircle(tint, radius = r, center = Offset(k2, y2), style = Stroke(sw))
    }
}

@Composable
internal fun ResetFiltersButton(onClick: () -> Unit, label: String? = null) {
    val c = BkTheme.colors
    val text = label ?: stringResource(R.string.home_reset_filters)
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.accentSoft)
            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.accent)
    }
}

/* ============ 多选态顶部栏 / 底部操作栏 ============ */

@Composable
internal fun SelectionTopBar(
    count: Int,
    allSelected: Boolean,
    onClose: () -> Unit,
    onToggleAll: () -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(c.background)
            .statusBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TopActionIcon(
            icon = Icons.Filled.Close,
            contentDescription = stringResource(R.string.home_cd_exit_selection),
            onClick = onClose
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.home_selection_count, count),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            color = c.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (allSelected) {
                stringResource(R.string.home_deselect_all)
            } else {
                stringResource(R.string.home_select_all)
            },
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.accent,
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onToggleAll)
                .padding(horizontal = 10.dp, vertical = 7.dp)
        )
    }
}

@Composable
internal fun BatchSelectionBar(
    count: Int,
    enabled: Boolean,
    onMoveGroup: () -> Unit,
    onDelete: () -> Unit
) {
    val c = BkTheme.colors
    val bg by animateColorAsState(
        targetValue = if (enabled) c.accent else c.surfaceMuted,
        animationSpec = tween(180),
        label = "batchBarBg"
    )
    val fg by animateColorAsState(
        targetValue = if (enabled) c.onAccent else c.textTertiary,
        animationSpec = tween(180),
        label = "batchBarFg"
    )
    val deleteBg by animateColorAsState(
        targetValue = if (enabled) c.dangerSoft else c.surfaceMuted,
        animationSpec = tween(180),
        label = "batchDeleteBg"
    )
    val deleteFg by animateColorAsState(
        targetValue = if (enabled) c.danger else c.textTertiary,
        animationSpec = tween(180),
        label = "batchDeleteFg"
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = c.surface,
        shadowElevation = if (c.isDark) 0.dp else 6.dp
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左：主操作（移至分组），沿用主色样式
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = bg,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .tactileClickable(enabled = enabled, pressedScale = 0.97f, haptic = true, onClick = onMoveGroup)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (count > 0) {
                            stringResource(R.string.home_batch_move, count)
                        } else {
                            stringResource(R.string.home_batch_pick_hint)
                        },
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 右：危险操作（批量删除），未勾选时整体降级为静默灰
            Row(
                Modifier
                    .weight(0.56f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(deleteBg)
                    .then(
                        if (enabled) {
                            Modifier.border(
                                0.75.dp,
                                c.danger.copy(alpha = 0.35f),
                                RoundedCornerShape(14.dp)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .tactileClickable(enabled = enabled, pressedScale = 0.96f, haptic = true, onClick = onDelete),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = null,
                    tint = deleteFg,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.common_delete),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = deleteFg,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun SelectionIndicator(selected: Boolean) {
    if (BkTheme.isMarathon) {
        MarathonCheckbox(checked = selected, size = 20.dp)
        return
    }
    val c = BkTheme.colors
    val fill by animateColorAsState(
        targetValue = if (selected) c.accent else Color.Transparent,
        animationSpec = tween(160),
        label = "selectFill"
    )
    val ring by animateColorAsState(
        targetValue = if (selected) c.accent else c.borderStrong,
        animationSpec = tween(160),
        label = "selectRing"
    )
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.5.dp, ring, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = selected,
            enter = scaleIn(BkMotion.bouncy()) + fadeIn(tween(120)),
            exit = scaleOut(tween(110)) + fadeOut(tween(90))
        ) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = c.onAccent,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

/* ============ 统一线宽的底部导航 4 枚矢量图标（20dp，零扩展图标依赖） ============ */

@Composable
internal fun NavKeyGlyph(tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val sw = 1.75.dp.toPx()
        val r = size.minDimension * 0.21f
        val cx = size.width * 0.30f
        val cy = size.height * 0.50f
        drawCircle(tint, radius = r, center = Offset(cx, cy), style = Stroke(sw))
        drawLine(tint, Offset(cx + r, cy), Offset(size.width * 0.88f, cy), sw, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.70f, cy), Offset(size.width * 0.70f, cy + size.height * 0.19f), sw, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.86f, cy), Offset(size.width * 0.86f, cy + size.height * 0.14f), sw, StrokeCap.Round)
    }
}

@Composable
internal fun NavAiGlyph(tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val sw = 1.75.dp.toPx()
        val inset = size.width * 0.23f
        val boxSize = size.width - inset * 2f
        drawRoundRect(
            color = tint,
            topLeft = Offset(inset, inset),
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(sw)
        )
        // 芯片四侧短引脚
        val p1 = size.width * 0.38f
        val p2 = size.width * 0.62f
        val edge = size.width * 0.08f
        val far = size.width * 0.92f
        drawLine(tint, Offset(p1, edge), Offset(p1, inset), sw, StrokeCap.Round)
        drawLine(tint, Offset(p2, edge), Offset(p2, inset), sw, StrokeCap.Round)
        drawLine(tint, Offset(p1, size.height - inset), Offset(p1, far), sw, StrokeCap.Round)
        drawLine(tint, Offset(p2, size.height - inset), Offset(p2, far), sw, StrokeCap.Round)
        drawLine(tint, Offset(edge, p1), Offset(inset, p1), sw, StrokeCap.Round)
        drawLine(tint, Offset(edge, p2), Offset(inset, p2), sw, StrokeCap.Round)
        drawLine(tint, Offset(size.width - inset, p1), Offset(far, p1), sw, StrokeCap.Round)
        drawLine(tint, Offset(size.width - inset, p2), Offset(far, p2), sw, StrokeCap.Round)
    }
}

@Composable
internal fun NavPromptGlyph(tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val sw = 1.75.dp.toPx()
        val l = size.width * 0.18f
        val t = size.height * 0.12f
        drawRoundRect(
            color = tint,
            topLeft = Offset(l, t),
            size = Size(size.width * 0.64f, size.height * 0.76f),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(sw)
        )
        val x1 = size.width * 0.33f
        drawLine(tint, Offset(x1, size.height * 0.36f), Offset(size.width * 0.67f, size.height * 0.36f), sw, StrokeCap.Round)
        drawLine(tint, Offset(x1, size.height * 0.53f), Offset(size.width * 0.67f, size.height * 0.53f), sw, StrokeCap.Round)
        drawLine(tint, Offset(x1, size.height * 0.70f), Offset(size.width * 0.54f, size.height * 0.70f), sw, StrokeCap.Round)
    }
}

@Composable
internal fun NavTotpGlyph(tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val sw = 1.75.dp.toPx()
        val pad = size.width * 0.14f
        val d = size.width - pad * 2f
        drawArc(
            color = tint,
            startAngle = -55f,
            sweepAngle = 295f,
            useCenter = false,
            topLeft = Offset(pad, pad),
            size = Size(d, d),
            style = Stroke(sw, cap = StrokeCap.Round)
        )
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        drawLine(tint, Offset(cx, cy), Offset(cx, size.height * 0.30f), sw, StrokeCap.Round)
        drawLine(tint, Offset(cx, cy), Offset(size.width * 0.68f, cy + size.height * 0.08f), sw, StrokeCap.Round)
    }
}
