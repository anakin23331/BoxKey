package com.boxkey.vault.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.di.AppContainer
import com.boxkey.vault.ui.components.BkBottomNavBar
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkNavTab
import com.boxkey.vault.ui.components.BkQrGlyph
import com.boxkey.vault.ui.components.BkSearchField
import com.boxkey.vault.ui.components.GroupManageSheet
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.theme.BkAdaptiveSnackbarHost
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.DotMatrixShape
import com.boxkey.vault.ui.theme.DotMatrixTone
import com.boxkey.vault.ui.theme.DotMatrixVariant
import com.boxkey.vault.ui.theme.MarathonActionSlab
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.MarathonMicroMatrix
import com.boxkey.vault.ui.theme.MarathonReveal
import com.boxkey.vault.ui.theme.MarathonRevealMode
import com.boxkey.vault.ui.theme.MarathonScrambleText
import com.boxkey.vault.ui.theme.MarathonTopCrtEmblem
import com.boxkey.vault.ui.theme.MicroMatrixShape
import com.boxkey.vault.ui.theme.MicroMatrixVariant
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.delay

/** 首页内容区里的「搜索聚合页」虚拟页签：与 0..3 的 Tab 复用同一个 [AnimatedContent] 容器。 */
private const val HOME_SEARCH_PANE = -1

internal data class ActionTarget(
    val target: HomeViewModel.DeleteTarget,
    val id: Long,
    val title: String,
    val subtitle: String?,
    val pinned: Boolean,
    /** 仅 2FA 条目非空：卡片长按菜单据此提供「导出二维码」。 */
    val totpEntry: TotpEntry? = null
)

@Composable
fun HomeScreen(vault: VaultSession, nav: NavController) {
    val app = LocalContext.current.applicationContext as BoxKeyApp
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.factory(vault, app.container.settings))
    val tab by vm.tab.collectAsState()
    val query by vm.query.collectAsState()
    val tag by vm.tag.collectAsState()
    val tags by vm.allTags.collectAsState()
    val tagEntities by vm.allTagEntities.collectAsState()
    val groups by vm.groups.collectAsState()
    val groupCounts by vm.groupCounts.collectAsState()
    val groupFilter by vm.groupFilter.collectAsState()
    val list by vm.list.collectAsState()
    val sortOrder by vm.sortOrder.collectAsState()
    val groupSamePlatform by vm.groupSamePlatformAccounts.collectAsState()
    val accountCount by vm.accountCount.collectAsState()
    val aiCount by vm.aiCount.collectAsState()
    val promptCount by vm.promptCount.collectAsState()
    val totpCount by vm.totpCount.collectAsState()
    val trashCount by vm.trashCount.collectAsState()
    val pendingDelete by vm.pendingDelete.collectAsState()
    val selectionMode by vm.selectionMode.collectAsState()
    val selectedIds by vm.selectedIds.collectAsState()
    val batchFeedback by vm.batchFeedback.collectAsState()
    val searchMatches by vm.searchMatches.collectAsState()
    val globalSearch by vm.globalSearch.collectAsState()
    val searchScope by vm.searchScope.collectAsState()
    // 是否处于全局聚合搜索态：决定筛选栏形态、列表主体与 2FA 心跳是否需要常驻
    val searching = query.isNotBlank()
    val undoDelete by vm.undoDelete.collectAsState()
    val backupOverdue by app.container.autoBackup.overdue.collectAsState()
    val pendingShortcut by app.container.pendingShortcut.collectAsState()
    // 局域网工作台入口常驻顶栏：运行态直接驱动「工作台 / 运行中」双形态
    val lanState by app.container.lanTransferServer.state.collectAsState()

    val haptics = LocalHapticFeedback.current
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon

    var showGroupSheet by remember { mutableStateOf(false) }
    var showTagSheet by remember { mutableStateOf(false) }
    var showGroupToolsMenu by remember { mutableStateOf(false) }
    var batchSheetOpen by remember { mutableStateOf(false) }
    var batchDeleteConfirmOpen by remember { mutableStateOf(false) }
    var actionTarget by remember { mutableStateOf<ActionTarget?>(null) }
    var singleMoveId by remember { mutableStateOf<Long?>(null) }
    var qrExportEntry by remember { mutableStateOf<TotpEntry?>(null) }
    var showQuickPwGen by remember { mutableStateOf(false) }
    var overdueDismissed by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val groupMap = remember(groups) { groups.associate { it.id to it.name } }

    val currentIds = remember(list) {
        when (val l = list) {
            is HomeList.Accounts -> l.items.map { it.entry.id }
            is HomeList.Ai -> l.items.map { it.entry.id }
            is HomeList.Prompts -> l.items.map { it.entry.id }
            is HomeList.Totps -> l.items.map { it.id }
        }
    }
    val allSelected = currentIds.isNotEmpty() && currentIds.all { it in selectedIds }

    val currentTotalCount = when (tab) {
        0 -> accountCount
        1 -> aiCount
        2 -> promptCount
        else -> totpCount
    }
    val sectionTitleRes = when (tab) {
        0 -> R.string.home_section_accounts
        1 -> R.string.home_section_ai
        2 -> R.string.home_section_prompts
        else -> R.string.home_section_totp
    }

    // 所有界面文案统一在 Composable 作用域内提前解析：
    // 1) 保证 LaunchedEffect / onClick / onUse 等非 @Composable 回调里不再调用 stringResource；
    // 2) 切换语言时随重组自然刷新。
    val sectionTitle = stringResource(sectionTitleRes)
    val undoLabel = stringResource(R.string.home_undo)
    // 分组域展示名（账号 / AI 配置 / 提示词 / 2FA）：分组面板、批量移动与删除确认复用同一份
    val scopeLabel = stringResource(groupScopeLabelRes(scopeForTab(tab)))
    // 顶栏图标与悬浮按钮的无障碍/可见文案
    val trashDescription = if (trashCount > 0) {
        stringResource(R.string.home_cd_trash_count, trashCount)
    } else {
        stringResource(R.string.home_cd_trash)
    }
    val lockDescription = stringResource(R.string.home_cd_lock_now)
    val settingsDescription = stringResource(R.string.home_cd_settings)
    val addDescription = stringResource(R.string.home_cd_add)
    val addTotpManualDescription = stringResource(R.string.home_cd_add_totp_manual)
    val scanAddLabel = stringResource(R.string.home_fab_scan_add)
    val fabNewLabel = stringResource(
        when (tab) {
            0 -> R.string.home_fab_new_account
            1 -> R.string.home_fab_new_ai
            else -> R.string.home_fab_new_prompt
        }
    )
    // 搜索栏占位与分组筛选胶囊
    val searchPlaceholder = stringResource(R.string.home_search_placeholder)
    val groupAllLabel = stringResource(R.string.home_group_all)
    val groupUngroupedLabel = stringResource(R.string.home_group_ungrouped)
    // 备份逾期提醒
    val backupOverdueTitle = stringResource(R.string.home_backup_overdue_title)
    val backupOverdueDesc = stringResource(R.string.home_backup_overdue_desc)
    val backupOverdueAction = stringResource(R.string.home_backup_overdue_action)
    val dismissBackupDescription = stringResource(R.string.home_cd_dismiss_backup)
    // 桌面快捷方式「生成密码」
    val generatedPwClipLabel = stringResource(R.string.home_clip_generated_password)
    val generatedPwFeedback = stringResource(R.string.home_feedback_generated_password)

    BackHandler(enabled = selectionMode && !batchSheetOpen && !batchDeleteConfirmOpen) { vm.exitSelectionMode() }

    // 多选被外部关闭（切 Tab / 批量操作完成）时，顺手收掉可能残留的删除确认框状态
    LaunchedEffect(selectionMode) {
        if (!selectionMode) batchDeleteConfirmOpen = false
    }

    LaunchedEffect(batchFeedback) {
        batchFeedback?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearBatchFeedback()
        }
    }

    // 软删除后的「撤销」出口：Snackbar 停留期间点一下即原地恢复，超时/滑掉则确认入回收站
    LaunchedEffect(undoDelete) {
        val undo = undoDelete ?: return@LaunchedEffect
        val res = snackbarHostState.showSnackbar(
            message = undo.message,
            actionLabel = undoLabel,
            withDismissAction = true,
            duration = SnackbarDuration.Short
        )
        if (res == SnackbarResult.ActionPerformed) {
            vm.undoLastDelete()
        } else {
            vm.clearUndoDelete()
        }
    }

    // 备份逾期提醒：手动收起只在本次逾期期间有效，恢复健康态后自动复位
    LaunchedEffect(backupOverdue) {
        if (!backupOverdue) overdueDismissed = false
    }

    // 桌面快捷方式「生成密码」：消费一次立刻复位，避免返回首页时重复弹窗
    LaunchedEffect(pendingShortcut) {
        if (pendingShortcut == AppContainer.SHORTCUT_PW_GENERATOR) {
            app.container.pendingShortcut.value = null
            showQuickPwGen = true
        }
    }

    // 四个 Tab 各自记忆独立滚动位置，切换时保持原位
    val accountListState = rememberLazyListState()
    val aiListState = rememberLazyListState()
    val promptListState = rememberLazyListState()
    val totpListState = rememberLazyListState()
    val activeListState = when (tab) {
        0 -> accountListState
        1 -> aiListState
        2 -> promptListState
        else -> totpListState
    }
    val fabExpanded by remember(activeListState) {
        derivedStateOf {
            activeListState.firstVisibleItemIndex == 0 && activeListState.firstVisibleItemScrollOffset < 40
        }
    }

    // 2FA 时间轴：200ms 心跳驱动倒计时环与自动翻码。
    // 除 2FA Tab 外，全局搜索结果里只要命中 2FA，也必须让卡片实时跳码、倒计时流畅。
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tab, searching, globalSearch.totps.isNotEmpty()) {
        if (tab == 3 || (searching && globalSearch.totps.isNotEmpty())) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(200)
            }
        }
    }

    // ---------- 各类底部面板与确认框 ----------

    if (showGroupSheet) {
        GroupManageSheet(
            groups = groups,
            scopeLabel = scopeLabel,
            groupCounts = groupCounts,
            onDismiss = { showGroupSheet = false },
            onCreate = vm::createGroup,
            onRename = vm::renameGroup,
            onDelete = vm::deleteGroup,
            onReorder = vm::reorderGroups
        )
    }

    if (showTagSheet && tab != 3) {
        TagFilterSheet(
            tagEntities = tagEntities,
            selected = tag,
            onSelect = { chosen ->
                vm.setTag(chosen)
                showTagSheet = false
            },
            onRename = vm::renameTag,
            onDelete = vm::deleteTag,
            onDismiss = { showTagSheet = false }
        )
    }

    if (batchSheetOpen) {
        HomeBatchMoveSheet(
            scopeLabel = scopeLabel,
            selectedCount = selectedIds.size,
            groups = groups,
            onDismiss = { batchSheetOpen = false },
            onApplyGroup = { gid, label ->
                vm.batchMoveToGroup(gid, label)
                batchSheetOpen = false
            },
            onCreateAndApply = { name ->
                vm.batchCreateAndMove(name)
                batchSheetOpen = false
            }
        )
    }

    singleMoveId?.let { itemId ->
        HomeBatchMoveSheet(
            scopeLabel = scopeLabel,
            selectedCount = 1,
            groups = groups,
            onDismiss = { singleMoveId = null },
            onApplyGroup = { gid, label ->
                vm.moveSingleToGroup(itemId, gid, label)
                singleMoveId = null
            },
            onCreateAndApply = { name ->
                vm.createGroupAndMoveSingle(itemId, name)
                singleMoveId = null
            }
        )
    }

    actionTarget?.let { target ->
        EntryActionTargetSheet(
            target = target,
            onDismiss = { actionTarget = null },
            onTogglePin = {
                when (target.target) {
                    HomeViewModel.DeleteTarget.ACCOUNT -> vm.toggleAccountPin(target.id, !target.pinned)
                    HomeViewModel.DeleteTarget.AI -> vm.toggleAiPin(target.id, !target.pinned)
                    HomeViewModel.DeleteTarget.PROMPT -> vm.togglePromptPin(target.id, !target.pinned)
                    HomeViewModel.DeleteTarget.TOTP -> vm.toggleTotpPin(target.id, !target.pinned)
                }
            },
            onMoveToGroup = { singleMoveId = target.id },
            onEnterSelection = { vm.enterSelectionMode(initialId = target.id) },
            onEdit = {
                nav.navigate(
                    when (target.target) {
                        HomeViewModel.DeleteTarget.ACCOUNT -> "account/edit?accountId=${target.id}"
                        HomeViewModel.DeleteTarget.AI -> "ai/edit?aiConfigId=${target.id}"
                        HomeViewModel.DeleteTarget.PROMPT -> "prompt/edit?promptId=${target.id}"
                        HomeViewModel.DeleteTarget.TOTP -> "totp/edit?totpId=${target.id}"
                    }
                )
            },
            onDuplicate = { vm.duplicateEntry(target.target, target.id) },
            onExportQr = { qrExportEntry = target.totpEntry },
            onDelete = {
                vm.requestDelete(
                    HomeViewModel.PendingDelete(target.target, target.id, target.title)
                )
            }
        )
    }

    qrExportEntry?.let { entry ->
        TotpQrExportDialog(entry = entry, onDismiss = { qrExportEntry = null })
    }

    // 桌面快捷方式「生成密码」：不落库、直达生成面板，采用后直接复制到剪贴板
    if (showQuickPwGen) {
        QuickPasswordGeneratorSheet(
            onDismiss = { showQuickPwGen = false },
            onUse = { pw ->
                copyToClipboard(app, generatedPwClipLabel, pw)
                showQuickPwGen = false
                vm.showFeedback(generatedPwFeedback)
            }
        )
    }

    if (batchDeleteConfirmOpen && selectedIds.isNotEmpty()) {
        BatchDeleteConfirmDialog(
            count = selectedIds.size,
            scopeLabel = scopeLabel,
            isTotpTab = tab == 3,
            onDismiss = { batchDeleteConfirmOpen = false },
            onConfirm = {
                batchDeleteConfirmOpen = false
                vm.batchDeleteSelected()
            }
        )
    }

    pendingDelete?.let { item ->
        PendingDeleteDialog(
            item = item,
            onDismiss = vm::dismissDelete,
            onConfirm = vm::confirmDelete
        )
    }

    val filtered = query.isNotBlank() || (tab != 3 && tag != null) || groupFilter != GroupFilter.ALL
    val showGroupBadgeOnCard = groupFilter == GroupFilter.ALL

    // 底栏 4 枚标签在 Composable 作用域内解析（切换语言时随重组自然刷新）
    val tabLabels = listOf(
        stringResource(R.string.home_tab_accounts),
        stringResource(R.string.home_tab_ai),
        stringResource(R.string.home_tab_prompts),
        stringResource(R.string.home_tab_totp)
    )

    // 搜索态：底栏每个 Tab 挂实时命中角标（0 命中不挂，保持底栏清爽）
    val navTabs = remember(
        accountCount,
        aiCount,
        promptCount,
        totpCount,
        searchMatches,
        searching,
        tabLabels,
        isMarathon
    ) {
        fun matchBadgeAt(index: Int): Int? =
            if (searching) searchMatches.getOrElse(index) { 0 }.takeIf { it > 0 } else null
        listOf(
            BkNavTab(tabLabels[0], accountCount, matchBadgeAt(0)) { tint -> NavKeyGlyph(tint) },
            BkNavTab(tabLabels[1], aiCount, matchBadgeAt(1)) { tint -> NavAiGlyph(tint) },
            BkNavTab(tabLabels[2], promptCount, matchBadgeAt(2)) { tint -> NavPromptGlyph(tint) },
            BkNavTab(tabLabels[3], totpCount, matchBadgeAt(3)) { tint ->
                if (isMarathon) {
                    // 1:1 复刻 marathon-ui.html 手机底部导航栏：动态 2FA 遥测页签嵌入 orbit-4 四象限跃迁核
                    MarathonMicroMatrix(
                        variant = MicroMatrixVariant.ORBIT_4,
                        size = 17.dp,
                        color = tint,
                        shape = MicroMatrixShape.TRIANGLE,
                        speed = 1.0f
                    )
                } else {
                    NavTotpGlyph(tint)
                }
            }
        )
    }

    Scaffold(
        containerColor = if (isMarathon) Color.Transparent else c.background,
        snackbarHost = { BkAdaptiveSnackbarHost(snackbarHostState) },
        topBar = {
            AnimatedContent(
                targetState = selectionMode,
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 6 })
                        .togetherWith(fadeOut(tween(120)) + slideOutVertically(tween(160)) { -it / 8 })
                },
                label = "homeTopBar"
            ) { selecting ->
                if (selecting) {
                    SelectionTopBar(
                        count = selectedIds.size,
                        allSelected = allSelected,
                        onClose = vm::exitSelectionMode,
                        onToggleAll = { vm.selectAll(currentIds) }
                    )
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (isMarathon) Color.Transparent else c.background)
                            .statusBarsPadding()
                            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isMarathon) 8.dp else 6.dp)
                        ) {
                            if (isMarathon) {
                                // 0 额外高度：直接将各 Tab 对应的活体磷光 CRT 点阵嵌入顶栏徽章，完全不挡列表视野
                                val (emblemVariant, emblemTone) = when (tab) {
                                    0 -> DotMatrixVariant.MEMORY to DotMatrixTone.COBALT
                                    1 -> DotMatrixVariant.BOOT_MESH to DotMatrixTone.EMERALD
                                    2 -> DotMatrixVariant.SHARD to DotMatrixTone.PRIMARY
                                    else -> {
                                        val remSec = 30 - ((nowMs / 1000L) % 30L).toInt()
                                        DotMatrixVariant.DITHER_RING to if (remSec <= 5) DotMatrixTone.DANGER else DotMatrixTone.PRIMARY
                                    }
                                }
                                MarathonTopCrtEmblem(
                                    variant = emblemVariant,
                                    tone = emblemTone,
                                    shape = DotMatrixShape.TRIANGLE,
                                    size = 28.dp
                                )
                            }
                            AnimatedContent(
                                targetState = sectionTitle,
                                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(110)) },
                                modifier = Modifier.weight(1f, fill = false),
                                label = "sectionTitle"
                            ) { title ->
                                if (isMarathon) {
                                    MarathonScrambleText(
                                        text = title,
                                        replayKey = tab,
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.6.sp,
                                        color = c.textPrimary
                                    )
                                } else {
                                    var titleSizeSp by remember(title) { mutableStateOf(20f) }
                                    Text(
                                        text = title,
                                        fontSize = titleSizeSp.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.3).sp,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { result ->
                                            if (result.hasVisualOverflow && titleSizeSp > 15f) {
                                                titleSizeSp = (titleSizeSp - 1.5f).coerceAtLeast(15f)
                                            }
                                        }
                                    )
                                }
                            }
                            if (currentTotalCount > 0) {
                                if (isMarathon) {
                                    MarathonKeycap(
                                        label = "%02d".format(currentTotalCount),
                                        highlighted = false
                                    )
                                } else {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(c.surfaceMuted)
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "$currentTotalCount",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = c.monoFamily,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        // 局域网工作台：统一 34dp 紧凑图标位，给左侧标题留出充裕空间
                        LanWorkbenchTopButton(
                            running = lanState.running,
                            onClick = { nav.navigate("lan/transfer") }
                        )
                        Spacer(Modifier.width(5.dp))
                        // 回收站一级入口：随时一键直达，有已删除条目时挂清晰数字角标
                        Box {
                            TopActionIcon(
                                icon = Icons.Filled.Delete,
                                contentDescription = trashDescription,
                                tint = if (trashCount > 0) c.warn else c.textSecondary,
                                onClick = { nav.navigate("trash") }
                            )
                            if (trashCount > 0) {
                                val badgeShape = RoundedCornerShape(if (isMarathon) 0.dp else 999.dp)
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-4).dp)
                                        .height(16.dp)
                                        .widthIn(min = 16.dp)
                                        .clip(badgeShape)
                                        .background(c.warn)
                                        .border(1.2.dp, c.background, badgeShape)
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (trashCount > 99) "99+" else "$trashCount",
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = c.monoFamily,
                                        color = if (isMarathon) Color(0xFF090A0D) else Color.White,
                                        lineHeight = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(5.dp))
                        TopActionIcon(
                            icon = Icons.Filled.Lock,
                            contentDescription = lockDescription,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                app.container.vaultManager.lock()
                            }
                        )
                        Spacer(Modifier.width(5.dp))
                        // 设置入口：右上角挂一枚克制的琥珀色小点，提示自动备份已逾期
                        Box {
                            TopActionIcon(
                                icon = Icons.Filled.Settings,
                                contentDescription = settingsDescription,
                                onClick = { nav.navigate("settings") }
                            )
                            if (backupOverdue) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 1.dp, y = (-1).dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(c.warn)
                                        .border(1.2.dp, c.background, CircleShape)
                                )
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !selectionMode,
                enter = scaleIn(BkMotion.smooth()) + fadeIn(tween(160)),
                exit = scaleOut(BkMotion.smooth()) + fadeOut(tween(120))
            ) {
                if (tab == 3) {
                    // 2FA 专属双操作 FAB：一键直达扫码 + 次级手动录入
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isMarathon) {
                            MarathonActionSlab(
                                onClick = { nav.navigate("totp/edit") },
                                backgroundColor = c.surfaceElevated,
                                borderColor = c.borderStrong,
                                burstColor = c.accent,
                                burstVariant = BurstVariant.RETICLE,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = addTotpManualDescription,
                                    tint = c.textPrimary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            MarathonActionSlab(
                                onClick = { nav.navigate("totp/scan?fromHome=true") },
                                backgroundColor = c.accent,
                                borderColor = c.accent,
                                burstColor = c.onAccent,
                                burstVariant = BurstVariant.SHARDS
                            ) {
                                Row(
                                    Modifier
                                        .height(50.dp)
                                        .padding(horizontal = if (fabExpanded) 18.dp else 15.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BkQrGlyph(tint = c.onAccent, modifier = Modifier.size(19.dp))
                                    AnimatedVisibility(
                                        visible = fabExpanded,
                                        enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                                        exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                scanAddLabel,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.5.sp,
                                                color = c.onAccent
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(15.dp),
                                color = c.surface,
                                border = BorderStroke(0.75.dp, c.borderStrong),
                                shadowElevation = if (c.isDark) 2.dp else 4.dp,
                                modifier = Modifier
                                    .size(48.dp)
                                    .tactileClickable(pressedScale = 0.92f, haptic = true) {
                                        nav.navigate("totp/edit")
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.Add,
                                        contentDescription = addTotpManualDescription,
                                        tint = c.textPrimary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = c.accent,
                                contentColor = c.onAccent,
                                shadowElevation = if (c.isDark) 4.dp else 6.dp,
                                modifier = Modifier.tactileClickable(pressedScale = 0.94f, haptic = true) {
                                    nav.navigate("totp/scan?fromHome=true")
                                }
                            ) {
                                Row(
                                    Modifier
                                        .height(52.dp)
                                        .padding(horizontal = if (fabExpanded) 18.dp else 15.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BkQrGlyph(tint = c.onAccent, modifier = Modifier.size(20.dp))
                                    AnimatedVisibility(
                                        visible = fabExpanded,
                                        enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                                        exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Spacer(Modifier.width(8.dp))
                                            Text(scanAddLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (isMarathon) {
                    MarathonActionSlab(
                        onClick = {
                            nav.navigate(
                                when (tab) {
                                    0 -> "account/edit"
                                    1 -> "ai/edit"
                                    else -> "prompt/edit"
                                }
                            )
                        },
                        backgroundColor = c.accent,
                        borderColor = c.accent,
                        burstColor = c.onAccent,
                        burstVariant = BurstVariant.SHARDS
                    ) {
                        Row(
                            Modifier
                                .height(50.dp)
                                .padding(horizontal = if (fabExpanded) 18.dp else 15.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = addDescription,
                                tint = c.onAccent,
                                modifier = Modifier.size(21.dp)
                            )
                            AnimatedVisibility(
                                visible = fabExpanded,
                                enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                                exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Spacer(Modifier.width(7.dp))
                                    AnimatedContent(
                                        targetState = fabNewLabel,
                                        transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
                                        label = "mFabLabel"
                                    ) { labelText ->
                                        Text(
                                            labelText,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.5.sp,
                                            color = c.onAccent
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = c.accent,
                        contentColor = c.onAccent,
                        shadowElevation = if (c.isDark) 4.dp else 6.dp,
                        modifier = Modifier.tactileClickable(pressedScale = 0.94f, haptic = true) {
                            nav.navigate(
                                when (tab) {
                                    0 -> "account/edit"
                                    1 -> "ai/edit"
                                    else -> "prompt/edit"
                                }
                            )
                        }
                    ) {
                        Row(
                            Modifier
                                .height(52.dp)
                                .padding(horizontal = if (fabExpanded) 18.dp else 15.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = addDescription, modifier = Modifier.size(22.dp))
                            AnimatedVisibility(
                                visible = fabExpanded,
                                enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                                exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Spacer(Modifier.width(7.dp))
                                    AnimatedContent(
                                        targetState = fabNewLabel,
                                        transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
                                        label = "fabLabel"
                                    ) { labelText ->
                                        Text(labelText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            AnimatedContent(
                targetState = selectionMode,
                transitionSpec = {
                    (slideInVertically(BkMotion.smooth()) { it / 2 } + fadeIn(tween(160)))
                        .togetherWith(slideOutVertically(tween(140)) { it / 2 } + fadeOut(tween(110)))
                },
                label = "homeBottomBar"
            ) { selecting ->
                if (selecting) {
                    BatchSelectionBar(
                        count = selectedIds.size,
                        enabled = selectedIds.isNotEmpty(),
                        onMoveGroup = { batchSheetOpen = true },
                        onDelete = { batchDeleteConfirmOpen = true }
                    )
                } else {
                    BkBottomNavBar(
                        tabs = navTabs,
                        selected = tab,
                        onSelect = { index ->
                            vm.setTab(index)
                            // 搜索态下点底栏不是「什么都没变」：把聚合结果同步收敛到该域
                            if (searching) vm.setSearchScope(searchScopeForTab(index))
                        }
                    )
                }
            }
        }
    ) { inner ->
        Column(
            Modifier
                .padding(inner)
                .fillMaxSize()
        ) {
            // 搜索栏（内嵌轻量 # 标签筛选触发器，省掉一整行冗余高度）
            Box(Modifier.padding(horizontal = 16.dp)) {
                BkSearchField(
                    value = query,
                    onValueChange = vm::setQuery,
                    placeholder = searchPlaceholder,
                    // 全局聚合搜索横跨四个域、不受标签筛选影响：搜索态收起标签触发器，
                    // 避免「标签亮着却按全局口径出结果」的误导；清空搜索后标签筛选原样恢复。
                    trailing = if (!searching && tab != 3 && tags.isNotEmpty()) {
                        {
                            TagSearchTrigger(
                                activeTag = tag,
                                onOpenSheet = { showTagSheet = true },
                                onClear = { vm.setTag(null) }
                            )
                        }
                    } else null
                )
            }

            // 搜索态：分组筛选栏整体让位给跨 4 域分类条（全部 / 账号 / AI / 提示词 / 2FA）
            if (searching && !selectionMode) {
                GlobalSearchScopeBar(
                    scope = searchScope,
                    results = globalSearch,
                    onSelect = vm::setSearchScope
                )
            } else {
                // 分组筛选栏：绝大部分宽度留给分组大胶囊横向滑动，排序/管理分组/多选统一收进右侧下拉选择器
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(start = 16.dp, end = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item(key = "group_all") {
                                BkFilterPill(
                                    label = groupAllLabel,
                                    selected = groupFilter == GroupFilter.ALL,
                                    onClick = { vm.setGroupFilter(GroupFilter.ALL) }
                                )
                            }
                            items(groups, key = { "group_${it.id}" }) { g ->
                                BkFilterPill(
                                    label = g.name,
                                    selected = groupFilter == g.id,
                                    onClick = { vm.setGroupFilter(g.id) }
                                )
                            }
                            if (groups.isNotEmpty()) {
                                item(key = "group_unassigned") {
                                    BkFilterPill(
                                        label = groupUngroupedLabel,
                                        selected = groupFilter == GroupFilter.UNGROUPED,
                                        onClick = { vm.setGroupFilter(GroupFilter.UNGROUPED) }
                                    )
                                }
                            }
                        }
                        // 右缘柔和淡出：视觉暗示分组可继续横向滑动，与右侧下拉按钮丝滑衔接
                        Box(
                            Modifier
                                .align(Alignment.CenterEnd)
                                .width(20.dp)
                                .height(40.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Transparent, c.background)
                                    )
                                )
                        )
                    }

                    // 右侧唯一紧凑下拉选择器按钮（40dp）：展开后内含排序单选、分组管理与批量选择
                    Box(Modifier.padding(start = 2.dp, end = 16.dp)) {
                        GroupToolbarDropdownButton(
                            expanded = showGroupToolsMenu,
                            sortOrder = sortOrder,
                            hasGroups = groups.isNotEmpty(),
                            groupCount = groups.size,
                            canSelect = currentIds.isNotEmpty() && !selectionMode,
                            onToggle = { showGroupToolsMenu = !showGroupToolsMenu },
                            onDismiss = { showGroupToolsMenu = false },
                            onSelectSort = { order ->
                                vm.setSortOrder(order)
                                showGroupToolsMenu = false
                            },
                            onManageGroups = {
                                showGroupToolsMenu = false
                                showGroupSheet = true
                            },
                            onEnterSelection = {
                                showGroupToolsMenu = false
                                vm.enterSelectionMode()
                            },
                            // 账号 Tab 且确有账号时，才露出「密码安全体检」快捷入口
                            onOpenAudit = if (tab == 0 && accountCount > 0) {
                                {
                                    showGroupToolsMenu = false
                                    nav.navigate("security/audit")
                                }
                            } else null,
                            // 账号 Tab 专属：同平台多账号折叠合并开关
                            groupSamePlatform = if (tab == 0) groupSamePlatform else null,
                            onToggleGroupSamePlatform = if (tab == 0) {
                                {
                                    vm.setGroupSamePlatformAccounts(!groupSamePlatform)
                                    showGroupToolsMenu = false
                                }
                            } else null
                        )
                    }
                }
            }

            // 自动备份逾期提醒：轻量柔和的一条，可直达设置也可随手收起。
            // 生物识别解锁不会自动触发备份，因此副标题明确说明，并提供「去备份」直达设置手动执行。
            AnimatedVisibility(
                visible = backupOverdue && !overdueDismissed && !selectionMode,
                enter = fadeIn(tween(180)) + expandVertically(BkMotion.smooth()),
                exit = fadeOut(tween(120)) + shrinkVertically(BkMotion.smooth())
            ) {
                val bannerShape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(bannerShape)
                        .background(c.warnSoft)
                        .border(if (isMarathon) 1.dp else 0.5.dp, c.warn.copy(alpha = if (isMarathon) 0.6f else 0.28f), bannerShape)
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = backupOverdueTitle,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.warn,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = backupOverdueDesc,
                            fontSize = 11.sp,
                            color = c.warn.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = backupOverdueAction,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.warn,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .tactileClickable(pressedScale = 0.92f, haptic = true) { nav.navigate("settings") }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .tactileClickable(pressedScale = 0.88f, haptic = true) { overdueDismissed = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = dismissBackupDescription,
                            tint = c.warn.copy(alpha = 0.7f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // 内容区：搜索态（非多选）切到跨 4 域聚合页，其余状态沿用原有 Tab 列表
            // Marathon 模式使用 1:1 `.mui-reveal--wipe`（3dp 酸性伏特荧光激光前沿左→右硬切展开）
            AnimatedContent(
                targetState = if (searching && !selectionMode) HOME_SEARCH_PANE else tab,
                transitionSpec = {
                    if (isMarathon) {
                        fadeIn(tween(70)) togetherWith fadeOut(tween(60))
                    } else if (initialState == HOME_SEARCH_PANE || targetState == HOME_SEARCH_PANE) {
                        fadeIn(tween(200)) togetherWith fadeOut(tween(120))
                    } else {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(220)) { dir * it / 8 } + fadeIn(tween(180)))
                            .togetherWith(slideOutHorizontally(tween(180)) { -dir * it / 10 } + fadeOut(tween(130)))
                    }
                },
                label = "homeTabContent",
                modifier = Modifier.weight(1f)
            ) { currentTab ->
                val tabBody: @Composable () -> Unit = {
                    when (currentTab) {
                        HOME_SEARCH_PANE -> {
                            GlobalSearchBody(
                                results = globalSearch,
                                scope = searchScope,
                                nowMs = nowMs,
                                vm = vm,
                                app = app,
                                nav = nav,
                                onLongPress = { actionTarget = it },
                                onClearSearch = { vm.setQuery("") },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        0 -> AccountTabContent(
                            items = (list as? HomeList.Accounts)?.items.orEmpty(),
                            groupSamePlatform = groupSamePlatform,
                            filtered = filtered,
                            query = query,
                            searchMatches = searchMatches,
                            showGroupBadgeOnCard = showGroupBadgeOnCard,
                            groupMap = groupMap,
                            selectionMode = selectionMode,
                            selectedIds = selectedIds,
                            listState = accountListState,
                            vm = vm,
                            app = app,
                            nav = nav,
                            onLongClick = { actionTarget = it }
                        )

                        1 -> AiTabContent(
                            items = (list as? HomeList.Ai)?.items.orEmpty(),
                            filtered = filtered,
                            query = query,
                            searchMatches = searchMatches,
                            showGroupBadgeOnCard = showGroupBadgeOnCard,
                            groupMap = groupMap,
                            selectionMode = selectionMode,
                            selectedIds = selectedIds,
                            listState = aiListState,
                            vm = vm,
                            app = app,
                            nav = nav,
                            onLongClick = { actionTarget = it }
                        )

                        2 -> PromptTabContent(
                            items = (list as? HomeList.Prompts)?.items.orEmpty(),
                            filtered = filtered,
                            query = query,
                            searchMatches = searchMatches,
                            showGroupBadgeOnCard = showGroupBadgeOnCard,
                            groupMap = groupMap,
                            selectionMode = selectionMode,
                            selectedIds = selectedIds,
                            listState = promptListState,
                            vm = vm,
                            nav = nav,
                            onLongClick = { actionTarget = it }
                        )

                        else -> TotpTabContent(
                            items = (list as? HomeList.Totps)?.items.orEmpty(),
                            filtered = filtered,
                            query = query,
                            searchMatches = searchMatches,
                            showGroupBadgeOnCard = showGroupBadgeOnCard,
                            groupMap = groupMap,
                            selectionMode = selectionMode,
                            selectedIds = selectedIds,
                            nowMs = nowMs,
                            listState = totpListState,
                            vm = vm,
                            app = app,
                            nav = nav,
                            onLongClick = { actionTarget = it }
                        )
                    }
                }
                if (isMarathon) {
                    MarathonReveal(
                        mode = if (currentTab == HOME_SEARCH_PANE) MarathonRevealMode.SHUTTER else MarathonRevealMode.WIPE,
                        replayKey = currentTab,
                        durationMs = 340,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        tabBody()
                    }
                } else {
                    tabBody()
                }
            }
        }
    }
}
