package com.boxkey.vault.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.data.AccountListRow
import com.boxkey.vault.data.AccountPlatformGrouper
import com.boxkey.vault.data.db.AccountWithTags
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.PromptSummary
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkQrGlyph
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BurstVariant
import com.boxkey.vault.ui.theme.MarathonActionSlab
import com.boxkey.vault.ui.theme.tactileClickable

/* ============ 四个 Tab 的列表主体（空态 + LazyColumn，卡片复用 HomeListCards） ============ */

@Composable
internal fun AccountTabContent(
    items: List<AccountWithTags>,
    groupSamePlatform: Boolean,
    filtered: Boolean,
    query: String,
    searchMatches: List<Int>,
    showGroupBadgeOnCard: Boolean,
    groupMap: Map<Long, String>,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    listState: LazyListState,
    vm: HomeViewModel,
    app: BoxKeyApp,
    nav: NavController,
    onLongClick: (ActionTarget) -> Unit
) {
    val clipPasswordLabel = stringResource(R.string.home_clip_password)
    val clipUsernameLabel = stringResource(R.string.home_clip_username)
    // 批量多选态自动展平为逐条卡片，保证多选勾选语义清晰；返回常态自动恢复折叠记忆。
    val rows = remember(items, groupSamePlatform, selectionMode) {
        AccountPlatformGrouper.buildListRows(
            sortedItems = items,
            enabled = groupSamePlatform && !selectionMode
        )
    }
    var expandedKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }

    fun toActionTarget(w: AccountWithTags) = ActionTarget(
        target = HomeViewModel.DeleteTarget.ACCOUNT,
        id = w.entry.id,
        title = w.entry.title,
        subtitle = w.entry.username.takeIf { it.isNotBlank() } ?: w.entry.email,
        pinned = w.entry.pinned
    )

    if (items.isEmpty()) {
        BkEmpty(
            icon = Icons.Filled.Search,
            title = if (!filtered) {
                stringResource(R.string.home_empty_accounts_title)
            } else {
                stringResource(R.string.home_empty_accounts_filtered)
            },
            desc = if (!filtered) {
                stringResource(R.string.home_empty_accounts_desc)
            } else {
                stringResource(R.string.home_empty_filtered_desc)
            },
            action = if (filtered) {
                {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (query.isNotBlank()) {
                            CrossTabMatchHints(
                                currentTab = 0,
                                matches = searchMatches,
                                onJumpTab = vm::setTab
                            )
                        }
                        ResetFiltersButton(vm::clearAllFilters)
                    }
                }
            } else null
        )
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(rows, key = { it.stableKey }) { row ->
                Box(Modifier.animateItem()) {
                    when (row) {
                        is AccountListRow.Single -> {
                            val w = row.item
                            AccountCard(
                                w = w,
                                groupName = if (showGroupBadgeOnCard) w.entry.groupId?.let { groupMap[it] } else null,
                                selectionMode = selectionMode,
                                selected = w.entry.id in selectedIds,
                                onToggleSelect = { vm.toggleSelect(w.entry.id) },
                                onOpen = { nav.navigate("account/detail/${w.entry.id}") },
                                // 复制后保持条目原有位置，不刷新 lastUsedAt 避免卡片跳到顶部打断节奏
                                onCopyPassword = {
                                    copyToClipboard(app, clipPasswordLabel, w.entry.password)
                                },
                                onLongClick = { onLongClick(toActionTarget(w)) }
                            )
                        }

                        is AccountListRow.PlatformGroup -> {
                            val isExpanded = row.groupKey in expandedKeys
                            AccountPlatformGroupCard(
                                group = row,
                                expanded = isExpanded,
                                showGroupBadgeOnCard = showGroupBadgeOnCard,
                                groupMap = groupMap,
                                onToggleExpand = {
                                    expandedKeys = if (isExpanded) {
                                        expandedKeys - row.groupKey
                                    } else {
                                        expandedKeys + row.groupKey
                                    }
                                },
                                onOpenAccount = { id -> nav.navigate("account/detail/$id") },
                                // 同平台多账号行内快抄刻意不刷新 lastUsedAt：
                                // 保持组内顺序稳定，方便用户按顺序逐个复制多个账号而不会突然跳到第一行打断节奏。
                                onCopyUsername = { _, value ->
                                    copyToClipboard(app, clipUsernameLabel, value, sensitive = false)
                                },
                                onCopyPassword = { w ->
                                    copyToClipboard(app, clipPasswordLabel, w.entry.password)
                                },
                                onLongClickAccount = { w -> onLongClick(toActionTarget(w)) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AiTabContent(
    items: List<AiConfigWithTags>,
    filtered: Boolean,
    query: String,
    searchMatches: List<Int>,
    showGroupBadgeOnCard: Boolean,
    groupMap: Map<Long, String>,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    listState: LazyListState,
    vm: HomeViewModel,
    app: BoxKeyApp,
    nav: NavController,
    onLongClick: (ActionTarget) -> Unit
) {
    val clipApiKeyLabel = stringResource(R.string.home_clip_api_key)
    if (items.isEmpty()) {
        BkEmpty(
            icon = Icons.Filled.Search,
            title = if (!filtered) {
                stringResource(R.string.home_empty_ai_title)
            } else {
                stringResource(R.string.home_empty_ai_filtered)
            },
            desc = if (!filtered) {
                stringResource(R.string.home_empty_ai_desc)
            } else {
                stringResource(R.string.home_empty_filtered_desc)
            },
            action = if (filtered) {
                {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (query.isNotBlank()) {
                            CrossTabMatchHints(
                                currentTab = 1,
                                matches = searchMatches,
                                onJumpTab = vm::setTab
                            )
                        }
                        ResetFiltersButton(vm::clearAllFilters)
                    }
                }
            } else null
        )
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { it.entry.id }) { w ->
                Box(Modifier.animateItem()) {
                    AiConfigCard(
                        w = w,
                        groupName = if (showGroupBadgeOnCard) w.entry.groupId?.let { groupMap[it] } else null,
                        selectionMode = selectionMode,
                        selected = w.entry.id in selectedIds,
                        onToggleSelect = { vm.toggleSelect(w.entry.id) },
                        onOpen = { nav.navigate("ai/detail/${w.entry.id}") },
                        // 复制后保持条目原有位置，不刷新 lastUsedAt
                        onCopyFirstKey = w.keys.firstOrNull()?.apiKey?.takeIf { it.isNotBlank() }?.let { key ->
                            {
                                copyToClipboard(app, clipApiKeyLabel, key)
                            }
                        },
                        onLongClick = {
                            onLongClick(
                                ActionTarget(
                                    target = HomeViewModel.DeleteTarget.AI,
                                    id = w.entry.id,
                                    title = w.entry.title,
                                    subtitle = w.entry.baseUrl.removePrefix("https://").removePrefix("http://"),
                                    pinned = w.entry.pinned
                                )
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun PromptTabContent(
    items: List<PromptSummary>,
    filtered: Boolean,
    query: String,
    searchMatches: List<Int>,
    showGroupBadgeOnCard: Boolean,
    groupMap: Map<Long, String>,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    listState: LazyListState,
    vm: HomeViewModel,
    nav: NavController,
    onLongClick: (ActionTarget) -> Unit
) {
    // 长按回调不是 Composable：先把三种提示词类型的副标题解析成普通字符串
    val promptSubtitles = promptTypeSubtitles()
    if (items.isEmpty()) {
        BkEmpty(
            icon = Icons.AutoMirrored.Filled.List,
            title = if (!filtered) {
                stringResource(R.string.home_empty_prompts_title)
            } else {
                stringResource(R.string.home_empty_prompts_filtered)
            },
            desc = if (!filtered) {
                stringResource(R.string.home_empty_prompts_desc)
            } else {
                stringResource(R.string.home_empty_filtered_desc)
            },
            action = if (filtered) {
                {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (query.isNotBlank()) {
                            CrossTabMatchHints(
                                currentTab = 2,
                                matches = searchMatches,
                                onJumpTab = vm::setTab
                            )
                        }
                        ResetFiltersButton(vm::clearAllFilters)
                    }
                }
            } else null
        )
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { it.entry.id }) { w ->
                Box(Modifier.animateItem()) {
                    PromptCard(
                        w = w,
                        groupName = if (showGroupBadgeOnCard) w.entry.groupId?.let { groupMap[it] } else null,
                        selectionMode = selectionMode,
                        selected = w.entry.id in selectedIds,
                        onToggleSelect = { vm.toggleSelect(w.entry.id) },
                        onOpen = { nav.navigate("prompt/detail/${w.entry.id}") },
                        onLongClick = {
                            onLongClick(
                                ActionTarget(
                                    target = HomeViewModel.DeleteTarget.PROMPT,
                                    id = w.entry.id,
                                    title = w.entry.title,
                                    subtitle = promptSubtitles.of(PromptType.from(w.entry.type)),
                                    pinned = w.entry.pinned
                                )
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun TotpTabContent(
    items: List<TotpEntry>,
    filtered: Boolean,
    query: String,
    searchMatches: List<Int>,
    showGroupBadgeOnCard: Boolean,
    groupMap: Map<Long, String>,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    nowMs: Long,
    listState: LazyListState,
    vm: HomeViewModel,
    app: BoxKeyApp,
    nav: NavController,
    onLongClick: (ActionTarget) -> Unit
) {
    val c = BkTheme.colors
    val clipCodeLabel = stringResource(R.string.home_clip_code)
    val untitledTotp = stringResource(R.string.home_totp_untitled)
    if (items.isEmpty()) {
        BkEmpty(
            icon = Icons.Filled.Lock,
            title = if (!filtered) {
                stringResource(R.string.home_empty_totp_title)
            } else {
                stringResource(R.string.home_empty_totp_filtered)
            },
            desc = if (!filtered) {
                stringResource(R.string.home_empty_totp_desc)
            } else {
                stringResource(R.string.home_empty_filtered_desc)
            },
            action = if (filtered) {
                {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (query.isNotBlank()) {
                            CrossTabMatchHints(
                                currentTab = 3,
                                matches = searchMatches,
                                onJumpTab = vm::setTab
                            )
                        }
                        ResetFiltersButton(vm::clearAllFilters)
                    }
                }
            } else {
                {
                    val isMarathon = BkTheme.isMarathon
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isMarathon) {
                            MarathonActionSlab(
                                onClick = { nav.navigate("totp/scan?fromHome=true") },
                                backgroundColor = c.accent,
                                borderColor = c.accent,
                                burstColor = c.onAccent,
                                burstVariant = BurstVariant.SHARDS
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    BkQrGlyph(tint = c.onAccent, modifier = Modifier.size(16.dp))
                                    Text(
                                        stringResource(R.string.home_totp_scan_qr),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.onAccent
                                    )
                                }
                            }
                            MarathonActionSlab(
                                onClick = { nav.navigate("totp/edit") },
                                backgroundColor = c.surfaceElevated,
                                borderColor = c.borderStrong,
                                burstColor = c.accent,
                                burstVariant = BurstVariant.RETICLE
                            ) {
                                Text(
                                    stringResource(R.string.home_totp_manual_input),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        } else {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(c.accent)
                                    .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                        nav.navigate("totp/scan?fromHome=true")
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                BkQrGlyph(tint = c.onAccent, modifier = Modifier.size(16.dp))
                                Text(
                                    stringResource(R.string.home_totp_scan_qr),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.onAccent
                                )
                            }
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(c.surface)
                                    .border(0.75.dp, c.borderStrong, RoundedCornerShape(12.dp))
                                    .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                        nav.navigate("totp/edit")
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(R.string.home_totp_manual_input),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textPrimary
                                )
                            }
                        }
                    }
                }
            }
        )
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { it.id }) { entry ->
                Box(Modifier.animateItem()) {
                    TotpCard(
                        entry = entry,
                        groupName = if (showGroupBadgeOnCard) entry.groupId?.let { groupMap[it] } else null,
                        nowMs = nowMs,
                        selectionMode = selectionMode,
                        selected = entry.id in selectedIds,
                        onToggleSelect = { vm.toggleSelect(entry.id) },
                        // 复制后保持条目原有位置，不刷新 lastUsedAt
                        onCopy = {
                            copyToClipboard(app, clipCodeLabel, it)
                        },
                        onMenu = {
                            onLongClick(
                                ActionTarget(
                                    target = HomeViewModel.DeleteTarget.TOTP,
                                    id = entry.id,
                                    title = entry.issuer.ifBlank { untitledTotp },
                                    subtitle = entry.account.takeIf { it.isNotBlank() },
                                    pinned = entry.pinned,
                                    totpEntry = entry
                                )
                            )
                        }
                    )
                }
            }
        }
    }
}
