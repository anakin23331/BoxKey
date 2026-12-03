package com.boxkey.vault.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable

/** [SearchScope] → 分类展示名资源（不改动 SettingsStore / HomeViewModel 中的枚举定义）。 */
@StringRes
internal fun searchScopeLabelRes(scope: SearchScope): Int = when (scope) {
    SearchScope.ALL -> R.string.home_scope_all
    SearchScope.ACCOUNT -> R.string.home_scope_accounts
    SearchScope.AI -> R.string.home_scope_ai
    SearchScope.PROMPT -> R.string.home_scope_prompts
    SearchScope.TOTP -> R.string.home_scope_totp
}

/** 三种 [PromptType] 的副标题文案打包，供非 Composable 回调（onLongClick）安全取用。 */
internal data class PromptTypeSubtitles(
    val image: String,
    val custom: String,
    val regular: String
) {
    fun of(type: PromptType): String = when (type) {
        PromptType.IMAGEGEN -> image
        PromptType.CUSTOM -> custom
        PromptType.REGULAR -> regular
    }
}

/** 在 Composable 作用域内一次性解析三种类型的副标题，避免在 onClick / onLongClick 里调用 stringResource。 */
@Composable
internal fun promptTypeSubtitles(): PromptTypeSubtitles = PromptTypeSubtitles(
    image = stringResource(R.string.home_prompt_subtitle_image),
    custom = stringResource(R.string.home_prompt_subtitle_custom),
    regular = stringResource(R.string.home_prompt_subtitle_regular)
)

/* ============ 搜索态跨 4 域分类条（全部 / 账号 / AI / 提示词 / 2FA） ============ */

/**
 * 搜索态分类条：与分组筛选栏同高同位置，直接把「几个域各命中多少」摊开给用户。
 *
 * 0 命中的分类默认收起（除非正被选中），避免一排「(0)」把真正有结果的分区挤出屏幕。
 */
@Composable
internal fun GlobalSearchScopeBar(
    scope: SearchScope,
    results: GlobalSearchResults,
    onSelect: (SearchScope) -> Unit
) {
    val counts = listOf(
        SearchScope.ACCOUNT to results.accounts.size,
        SearchScope.AI to results.aiConfigs.size,
        SearchScope.PROMPT to results.prompts.size,
        SearchScope.TOTP to results.totps.size
    )
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 8.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "scope_all") {
            BkFilterPill(
                label = stringResource(R.string.home_scope_all_count, results.totalCount),
                selected = scope == SearchScope.ALL,
                onClick = { onSelect(SearchScope.ALL) }
            )
        }
        items(
            counts.filter { it.second > 0 || it.first == scope },
            key = { "scope_${it.first.name}" }
        ) { (itemScope, count) ->
            BkFilterPill(
                label = "${stringResource(searchScopeLabelRes(itemScope))} ($count)",
                selected = scope == itemScope,
                onClick = { onSelect(itemScope) }
            )
        }
    }
}

/* ============ 搜索态跨 4 域聚合列表（分区 + 复用现有卡片） ============ */

/**
 * 全局聚合结果：按 [SearchScope] 决定展示哪些分区，分区头带命中数。
 *
 * 四类卡片全部复用首页既有组件（账号卡 / AI 卡 / 提示词卡 / 实时 2FA 卡），
 * 因此点按进详情、一键复制密码 / Key / 验证码、长按操作菜单的行为与 Tab 列表完全一致。
 */
@Composable
internal fun GlobalSearchBody(
    results: GlobalSearchResults,
    scope: SearchScope,
    nowMs: Long,
    vm: HomeViewModel,
    app: BoxKeyApp,
    nav: NavController,
    onLongPress: (ActionTarget) -> Unit,
    onClearSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showAccounts = results.accounts.isNotEmpty() &&
        (scope == SearchScope.ALL || scope == SearchScope.ACCOUNT)
    val showAi = results.aiConfigs.isNotEmpty() &&
        (scope == SearchScope.ALL || scope == SearchScope.AI)
    val showPrompts = results.prompts.isNotEmpty() &&
        (scope == SearchScope.ALL || scope == SearchScope.PROMPT)
    val showTotps = results.totps.isNotEmpty() &&
        (scope == SearchScope.ALL || scope == SearchScope.TOTP)

    // 非 Composable 回调（剪贴板标签 / 空态动作）所需文案统一提前解析
    val clipPasswordLabel = stringResource(R.string.home_clip_password)
    val clipApiKeyLabel = stringResource(R.string.home_clip_api_key)
    val clipCodeLabel = stringResource(R.string.home_clip_code)
    val emptyTitle = if (results.isEmpty) {
        stringResource(R.string.home_search_empty_title)
    } else {
        stringResource(R.string.home_search_scope_empty_title, stringResource(searchScopeLabelRes(scope)))
    }
    val emptyDesc = if (results.isEmpty) {
        stringResource(R.string.home_search_empty_desc)
    } else {
        stringResource(R.string.home_search_scope_empty_desc)
    }
    val untitledTotp = stringResource(R.string.home_totp_untitled)
    val sectionAccounts = stringResource(R.string.home_search_section_accounts, results.accounts.size)
    val sectionAi = stringResource(R.string.home_search_section_ai, results.aiConfigs.size)
    val sectionPrompts = stringResource(R.string.home_search_section_prompts, results.prompts.size)
    val sectionTotp = stringResource(R.string.home_search_section_totp, results.totps.size)
    val promptSubtitles = promptTypeSubtitles()

    if (!showAccounts && !showAi && !showPrompts && !showTotps) {
        BkEmpty(
            icon = Icons.Filled.Search,
            title = emptyTitle,
            desc = emptyDesc,
            modifier = modifier,
            action = if (results.isEmpty) {
                {
                    ResetFiltersButton(
                        onClick = onClearSearch,
                        label = stringResource(R.string.home_search_clear)
                    )
                }
            } else {
                {
                    ResetFiltersButton(
                        onClick = { vm.setSearchScope(SearchScope.ALL) },
                        label = stringResource(R.string.home_search_view_all, results.totalCount)
                    )
                }
            }
        )
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showAccounts) {
            item(key = "search_section_account") {
                BkSectionLabel(sectionAccounts)
            }
            items(results.accounts, key = { "search_account_${it.entry.id}" }) { w ->
                AccountCard(
                    w = w,
                    groupName = null,
                    onOpen = { nav.navigate("account/detail/${w.entry.id}") },
                    onCopyPassword = {
                        copyToClipboard(app, clipPasswordLabel, w.entry.password)
                        vm.touchAccount(w.entry.id)
                    },
                    onLongClick = {
                        onLongPress(
                            ActionTarget(
                                target = HomeViewModel.DeleteTarget.ACCOUNT,
                                id = w.entry.id,
                                title = w.entry.title,
                                subtitle = w.entry.username.takeIf { it.isNotBlank() } ?: w.entry.email,
                                pinned = w.entry.pinned
                            )
                        )
                    }
                )
            }
        }

        if (showAi) {
            item(key = "search_section_ai") {
                BkSectionLabel(sectionAi)
            }
            items(results.aiConfigs, key = { "search_ai_${it.entry.id}" }) { w ->
                AiConfigCard(
                    w = w,
                    groupName = null,
                    onOpen = { nav.navigate("ai/detail/${w.entry.id}") },
                    onCopyFirstKey = w.keys.firstOrNull()?.apiKey?.takeIf { it.isNotBlank() }?.let { key ->
                        {
                            copyToClipboard(app, clipApiKeyLabel, key)
                            vm.touchAi(w.entry.id)
                        }
                    },
                    onLongClick = {
                        onLongPress(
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

        if (showPrompts) {
            item(key = "search_section_prompt") {
                BkSectionLabel(sectionPrompts)
            }
            items(results.prompts, key = { "search_prompt_${it.entry.id}" }) { w ->
                PromptCard(
                    w = w,
                    groupName = null,
                    onOpen = { nav.navigate("prompt/detail/${w.entry.id}") },
                    onLongClick = {
                        onLongPress(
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

        if (showTotps) {
            item(key = "search_section_totp") {
                BkSectionLabel(sectionTotp)
            }
            items(results.totps, key = { "search_totp_${it.id}" }) { entry ->
                TotpCard(
                    entry = entry,
                    groupName = null,
                    nowMs = nowMs,
                    onCopy = {
                        copyToClipboard(app, clipCodeLabel, it)
                        vm.touchTotp(entry.id)
                    },
                    // 聚合页点卡片进「详情 / 编辑」，码的复制仍交给卡片右侧的一键复制按钮
                    onOpen = { nav.navigate("totp/edit?totpId=${entry.id}") },
                    onMenu = {
                        onLongPress(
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

/**
 * 空态跨 Tab 提示：当前 Tab 关键词落空、但别的 Tab 有命中时，给一组一键直达的胶囊。
 *
 * 跳转只切 Tab、不清搜索词，切过去即可看到结果，避免用户重新输一遍关键词。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CrossTabMatchHints(
    currentTab: Int,
    matches: List<Int>,
    onJumpTab: (Int) -> Unit
) {
    val c = BkTheme.colors
    val labels = listOf(
        stringResource(R.string.home_scope_accounts),
        stringResource(R.string.home_scope_ai),
        stringResource(R.string.home_scope_prompts),
        stringResource(R.string.home_scope_totp)
    )
    val others = matches.indices
        .filter { it != currentTab && matches.getOrElse(it) { 0 } > 0 }
        .map { it to matches.getOrElse(it) { 0 } }
    if (others.isEmpty()) return

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.home_search_other_matches),
            fontSize = 12.sp,
            color = c.textTertiary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            others.forEach { (index, count) ->
                val label = labels.getOrElse(index) { "" }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.accentSoft)
                        .tactileClickable(pressedScale = 0.94f, haptic = true) { onJumpTab(index) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.home_search_view_scope, label, count),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.accent,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
