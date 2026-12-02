package com.boxkey.vault.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpCode
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.AccountRepository
import com.boxkey.vault.data.AiConfigRepository
import com.boxkey.vault.data.AiKeyInput
import com.boxkey.vault.data.CustomFieldInput
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.GroupRepository
import com.boxkey.vault.data.HomeSortOrder
import com.boxkey.vault.data.PromptRepository
import com.boxkey.vault.data.SettingsStore
import com.boxkey.vault.data.TagRepository
import com.boxkey.vault.data.TotpRepository
import com.boxkey.vault.data.TrashItemType
import com.boxkey.vault.data.TrashRepository
import com.boxkey.vault.data.db.AccountWithTags
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.PromptSummary
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.data.db.Tag
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.data.db.VaultGroup
import com.boxkey.vault.di.AppContainer
import com.boxkey.vault.ui.components.BatchGroupSheet
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkBottomNavBar
import com.boxkey.vault.ui.components.BkCopyButton
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkLanWorkbenchGlyph
import com.boxkey.vault.ui.components.BkNavTab
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkQrGlyph
import com.boxkey.vault.ui.components.BkSearchField
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.BkSheetAction
import com.boxkey.vault.ui.components.EntryActionSheet
import com.boxkey.vault.ui.components.GroupManageSheet
import com.boxkey.vault.ui.components.GroupPill
import com.boxkey.vault.ui.components.PasswordGeneratorSheet
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.ui.theme.tactileCombinedClickable
import com.boxkey.vault.ui.totp.TotpQrDialog
import com.boxkey.vault.util.PinyinSearch
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface HomeList {
    data class Accounts(val items: List<AccountWithTags>) : HomeList
    data class Ai(val items: List<AiConfigWithTags>) : HomeList
    data class Prompts(val items: List<PromptSummary>) : HomeList
    data class Totps(val items: List<TotpEntry>) : HomeList
}

/** Tab → 分组域：账号 / AI / 提示词 / 2FA 四个域完全隔离，分组绝不串组。 */
private fun scopeForTab(tab: Int): GroupScope = when (tab) {
    0 -> GroupScope.ACCOUNT
    1 -> GroupScope.AI
    2 -> GroupScope.PROMPT
    else -> GroupScope.TOTP
}

/** Tab → 全局搜索分类：搜索态点底栏 Tab 时，把聚合结果直接收敛到该域。 */
private fun searchScopeForTab(tab: Int): SearchScope = when (tab) {
    0 -> SearchScope.ACCOUNT
    1 -> SearchScope.AI
    2 -> SearchScope.PROMPT
    else -> SearchScope.TOTP
}

/**
 * 搜索态的跨域分类筛选：默认「全部」一屏看全 4 个域，点某一类只看该域命中。
 *
 * 与底部 4 个 Tab 的**从属关系不同**：Tab 决定当前操作域，[SearchScope] 只决定搜索结果的展示范围，
 * 搜索词清空时自动回到 [ALL]，不会残留一个「空的分类视图」。
 */
enum class SearchScope(val label: String) {
    ALL("全部"),
    ACCOUNT("账号"),
    AI("AI"),
    PROMPT("提示词"),
    TOTP("2FA")
}

/**
 * 搜索态 4 域聚合结果（离线拼音 + SQL 正文命中）。
 *
 * [accounts] / [aiConfigs] / [prompts] / [totps] 均已按相关度排好序，UI 直接分区渲染即可；
 * [isEmpty] 让空态判断只依赖一次遍历，不必在 Composable 里重复拼装。
 */
data class GlobalSearchResults(
    val accounts: List<AccountWithTags> = emptyList(),
    val aiConfigs: List<AiConfigWithTags> = emptyList(),
    val prompts: List<PromptSummary> = emptyList(),
    val totps: List<TotpEntry> = emptyList()
) {
    val totalCount: Int get() = accounts.size + aiConfigs.size + prompts.size + totps.size
    val isEmpty: Boolean get() = totalCount == 0
}

/** 首页内容区里的「搜索聚合页」虚拟页签：与 0..3 的 Tab 复用同一个 [AnimatedContent] 容器。 */
private const val HOME_SEARCH_PANE = -1

class HomeViewModel(
    private val accounts: AccountRepository,
    private val ai: AiConfigRepository,
    private val prompts: PromptRepository,
    private val groupRepo: GroupRepository,
    private val totps: TotpRepository,
    private val tagRepo: TagRepository,
    private val trash: TrashRepository,
    private val settings: SettingsStore
) : ViewModel() {

    val tab = MutableStateFlow(0)
    val query = MutableStateFlow("")
    val tag = MutableStateFlow<String?>(null)

    /** 首页排序偏好（持久化在 [SettingsStore]，切换后列表流直接重排，不重新查库）。 */
    val sortOrder: StateFlow<HomeSortOrder> = settings.homeSortOrder

    fun setSortOrder(order: HomeSortOrder) = settings.setHomeSortOrder(order)

    /** 搜索态分类筛选（全部 / 账号 / AI / 提示词 / 2FA）；搜索词清空时自动回到「全部」。 */
    val searchScope = MutableStateFlow(SearchScope.ALL)

    fun setSearchScope(scope: SearchScope) { searchScope.value = scope }

    /** 每个 Tab 独立记忆自己选中的分组（含「全部」/「未分组」），切 Tab 不互相污染。 */
    private val groupFiltersByTab = MutableStateFlow(mapOf<Int, Long>())

    val groupFilter: StateFlow<Long> =
        combine(tab, groupFiltersByTab) { t, m -> m[t] ?: GroupFilter.ALL }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GroupFilter.ALL)

    // ---------- 批量多选 ----------
    val selectionMode = MutableStateFlow(false)
    val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val batchFeedback = MutableStateFlow<String?>(null)

    /** 标签实体流（含 id，供重命名 / 删除使用），标签筛选与管理面板共用同一数据源。 */
    val allTagEntities: StateFlow<List<Tag>> = tagRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTags: StateFlow<List<String>> = allTagEntities
        .map { list -> list.map { it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 分组流随 Tab 联动：只暴露当前 Tab 所属域的分组。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val groups: StateFlow<List<VaultGroup>> = tab
        .flatMapLatest { groupRepo.observeByScope(scopeForTab(it)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val allAccountsFlow = accounts.observeAll("", null)
    private val allAiFlow = ai.observeAll("", null)
    /** 首页只拉轻量投影（条目 + 三个子表计数），绝不把参考图 BLOB 解密读进内存。 */
    private val allPromptsFlow = prompts.observeSummaries("", null)
    private val allTotpsFlow = totps.observeAll("", GroupFilter.ALL)

    /**
     * 搜索态跨 4 域全局聚合结果：离线拼音（全拼 / 首字母 / 多词 AND）+ 提示词正文 SQL 命中。
     *
     * 一条 `query` 驱动五条流：四份**全量轻量投影** + 一条仅在有关键词时才订阅的
     * `observeSummaries(q, null)`（只取 id 集合判断正文/字段是否命中，绝不加载 `prompt_images` BLOB）。
     * 拼音打分与排序都复用下面的纯函数，保证单 Tab 列表与聚合视图口径完全一致。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val globalSearch: StateFlow<GlobalSearchResults> = query
        .flatMapLatest { q ->
            if (q.isBlank()) {
                flowOf(GlobalSearchResults())
            } else {
                combine(
                    allAccountsFlow,
                    allAiFlow,
                    allPromptsFlow,
                    allTotpsFlow,
                    prompts.observeSummaries(q, null)
                ) { allAccounts, allAi, allPrompts, allTotps, promptSqlHits ->
                    GlobalSearchResults(
                        accounts = rankAccounts(q, allAccounts),
                        aiConfigs = rankAi(q, allAi),
                        prompts = rankPrompts(
                            q,
                            allPrompts,
                            promptSqlHits.map { it.entry.id }.toHashSet()
                        ),
                        totps = rankTotps(q, allTotps)
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GlobalSearchResults())

    /** 底栏 4 个 Tab 的实时命中数：直接由聚合结果派生，拼音命中也计入角标，且不再重复查库。 */
    val searchMatches: StateFlow<List<Int>> = globalSearch
        .map { listOf(it.accounts.size, it.aiConfigs.size, it.prompts.size, it.totps.size) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), listOf(0, 0, 0, 0))

    val accountCount: StateFlow<Int> = allAccountsFlow
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val aiCount: StateFlow<Int> = allAiFlow
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val promptCount: StateFlow<Int> = allPromptsFlow
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totpCount: StateFlow<Int> = allTotpsFlow
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** 回收站总条目数：驱动首页顶栏回收站入口的实时计数徽标。 */
    val trashCount: StateFlow<Int> = trash.observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** 当前 Tab 所属域各分组的条目数，供分组管理面板展示。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val groupCounts: StateFlow<Map<Long, Int>> = tab
        .flatMapLatest { t ->
            when (t) {
                0 -> allAccountsFlow.map { items -> items.mapNotNull { it.entry.groupId }.groupingBy { it }.eachCount() }
                1 -> allAiFlow.map { items -> items.mapNotNull { it.entry.groupId }.groupingBy { it }.eachCount() }
                2 -> allPromptsFlow.map { items -> items.mapNotNull { it.entry.groupId }.groupingBy { it }.eachCount() }
                else -> allTotpsFlow.map { items -> items.mapNotNull { it.groupId }.groupingBy { it }.eachCount() }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** 删除目标类型（四态防误删）。 */
    enum class DeleteTarget { ACCOUNT, AI, PROMPT, TOTP }

    data class PendingDelete(val target: DeleteTarget, val id: Long, val title: String)

    private val _pendingDelete = MutableStateFlow<PendingDelete?>(null)
    val pendingDelete: StateFlow<PendingDelete?> = _pendingDelete.asStateFlow()

    fun requestDelete(item: PendingDelete) {
        _pendingDelete.value = item
    }

    fun dismissDelete() {
        _pendingDelete.value = null
    }

    /** 撤销一次软删除所需的最小上下文：目标类型 + 条目 id + Snackbar 文案。 */
    data class UndoDelete(
        val target: DeleteTarget,
        val ids: List<Long>,
        val message: String
    )

    private val _undoDelete = MutableStateFlow<UndoDelete?>(null)
    val undoDelete: StateFlow<UndoDelete?> = _undoDelete.asStateFlow()

    /** 统一的轻量反馈出口（复制密码等一次性提示复用批次反馈 Snackbar 通道）。 */
    fun showFeedback(msg: String) {
        batchFeedback.value = msg
    }

    fun clearUndoDelete() {
        _undoDelete.value = null
    }

    fun undoLastDelete() {
        val pending = _undoDelete.value ?: return
        _undoDelete.value = null
        viewModelScope.launch {
            val trashType = when (pending.target) {
                DeleteTarget.ACCOUNT -> TrashItemType.ACCOUNT
                DeleteTarget.AI -> TrashItemType.AI
                DeleteTarget.PROMPT -> TrashItemType.PROMPT
                DeleteTarget.TOTP -> TrashItemType.TOTP
            }
            trash.restoreIds(trashType, pending.ids)
            batchFeedback.value = if (pending.ids.size == 1) "已撤销移入回收站" else "已恢复 ${pending.ids.size} 项"
        }
    }

    fun confirmDelete() {
        val item = _pendingDelete.value ?: return
        viewModelScope.launch {
            when (item.target) {
                DeleteTarget.ACCOUNT -> accounts.delete(item.id)
                DeleteTarget.AI -> ai.delete(item.id)
                DeleteTarget.PROMPT -> prompts.delete(item.id)
                DeleteTarget.TOTP -> totps.delete(item.id)
            }
            _pendingDelete.value = null
            _undoDelete.value = UndoDelete(item.target, listOf(item.id), "已将「${item.title}」移入回收站")
        }
    }

    /**
     * 首页「复制一份」：按条目类型完整克隆一份新条目（含自定义字段 / API Keys / 提示词图片 / 标签）。
     *
     * 新条目一律 `id = 0`、不置顶、不进回收站、使用记录清零，标题在原名后追加「（副本）」，
     * 分组沿用原条目；整个操作兜底异常，失败时只给一条轻量提示，绝不把半成品抛给 UI。
     */
    fun duplicateEntry(target: DeleteTarget, id: Long) {
        viewModelScope.launch {
            runCatching {
                when (target) {
                    DeleteTarget.ACCOUNT -> {
                        val full = accounts.observeFullById(id).first() ?: return@launch
                        val copy = full.entry.copy(
                            id = 0L,
                            title = "${full.entry.title}（副本）",
                            pinned = false,
                            lastUsedAt = 0L,
                            deletedAt = null
                        )
                        accounts.saveWithFields(
                            copy,
                            full.customFields.map {
                                CustomFieldInput(it.name, it.value, it.sensitive)
                            },
                            full.tags.map { it.name }
                        )
                        batchFeedback.value = "已复制账号「${full.entry.title}」"
                    }

                    DeleteTarget.AI -> {
                        val full = ai.observeFullById(id).first() ?: return@launch
                        val copy = full.entry.copy(
                            id = 0L,
                            title = "${full.entry.title}（副本）",
                            pinned = false,
                            lastUsedAt = 0L,
                            lastTestedAt = null,
                            lastTestStatus = null,
                            deletedAt = null
                        )
                        val keys = full.keys.map { AiKeyInput(it.name, it.apiKey, it.models) }
                        ai.save(copy, keys, full.tags.map { it.name })
                        batchFeedback.value = "已复制配置「${full.entry.title}」"
                    }

                    DeleteTarget.PROMPT -> {
                        val full = prompts.observeFullById(id).first() ?: return@launch
                        val copy = full.entry.copy(
                            id = 0L,
                            title = "${full.entry.title}（副本）",
                            pinned = false,
                            lastUsedAt = 0L,
                            deletedAt = null
                        )
                        prompts.save(
                            PromptRepository.PromptSave(
                                entry = copy,
                                items = full.items.map { it.name to it.content },
                                fields = full.fields.map { it.name to it.value },
                                images = full.images.sortedBy { it.sort }.map { it.image.copyOf() },
                                tags = full.tags.map { it.name }
                            )
                        )
                        batchFeedback.value = "已复制提示词「${full.entry.title}」"
                    }

                    DeleteTarget.TOTP -> {
                        val entry = totps.getById(id) ?: return@launch
                        val newIssuer = if (entry.issuer.isNotBlank()) {
                            "${entry.issuer}（副本）"
                        } else {
                            "未命名 2FA（副本）"
                        }
                        totps.save(
                            entry.copy(
                                id = 0L,
                                issuer = newIssuer,
                                pinned = false,
                                lastUsedAt = 0L,
                                deletedAt = null
                            )
                        )
                        batchFeedback.value = "已复制 2FA「${entry.issuer.ifBlank { "未命名 2FA" }}」"
                    }
                }
            }.onFailure {
                batchFeedback.value = "复制失败，请重试"
            }
        }
    }

    fun touchAccount(id: Long) { viewModelScope.launch { accounts.touch(id) } }
    fun touchAi(id: Long) { viewModelScope.launch { ai.touch(id) } }
    fun touchTotp(id: Long) { viewModelScope.launch { totps.touch(id) } }

    fun toggleAccountPin(id: Long, pinned: Boolean) { viewModelScope.launch { accounts.setPinned(id, pinned) } }
    fun toggleAiPin(id: Long, pinned: Boolean) { viewModelScope.launch { ai.setPinned(id, pinned) } }
    fun togglePromptPin(id: Long, pinned: Boolean) { viewModelScope.launch { prompts.setPinned(id, pinned) } }
    fun toggleTotpPin(id: Long, pinned: Boolean) { viewModelScope.launch { totps.setPinned(id, pinned) } }

    // ---------- 分组筛选与管理 ----------

    fun setGroupFilter(id: Long) {
        val t = tab.value
        val current = groupFiltersByTab.value[t] ?: GroupFilter.ALL
        val next = if (id != GroupFilter.ALL && current == id) GroupFilter.ALL else id
        groupFiltersByTab.value = if (next == GroupFilter.ALL) {
            groupFiltersByTab.value - t
        } else {
            groupFiltersByTab.value + (t to next)
        }
    }

    fun clearAllFilters() {
        query.value = ""
        searchScope.value = SearchScope.ALL
        tag.value = null
        groupFiltersByTab.value = groupFiltersByTab.value - tab.value
    }

    fun createGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { groupRepo.create(scopeForTab(tab.value), trimmed) }
    }

    fun renameGroup(id: Long, newName: String) {
        if (newName.trim().isEmpty()) return
        viewModelScope.launch { groupRepo.rename(id, newName) }
    }

    fun deleteGroup(id: Long) {
        viewModelScope.launch {
            groupRepo.delete(id)
            groupFiltersByTab.value = groupFiltersByTab.value.mapValues { (_, v) ->
                if (v == id) GroupFilter.ALL else v
            }
        }
    }

    /** 分组拖拽排序：按新顺序写回 sort（同一事务，未传入的分组保持不变）。 */
    fun reorderGroups(orderedIds: List<Long>) {
        if (orderedIds.isEmpty()) return
        viewModelScope.launch { groupRepo.reorder(orderedIds) }
    }

    // ---------- 标签管理（只改标签本身，绝不动任何条目） ----------

    fun renameTag(id: Long, oldName: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == oldName) return
        viewModelScope.launch {
            val ok = tagRepo.rename(id, trimmed)
            if (ok) {
                // 当前正按旧名筛选时，同步切到新名，筛选不中断
                if (tag.value == oldName) tag.value = trimmed
            } else {
                batchFeedback.value = "已存在同名标签"
            }
        }
    }

    fun deleteTag(id: Long, name: String) {
        viewModelScope.launch {
            tagRepo.deleteTag(id)
            if (tag.value == name) tag.value = null
        }
    }

    // ---------- 单条快捷移至分组 & 批量多选 ----------

    fun moveSingleToGroup(id: Long, groupId: Long?, groupLabel: String) {
        val currentTab = tab.value
        viewModelScope.launch {
            applyGroupForTab(currentTab, listOf(id), groupId)
            batchFeedback.value = if (groupId == null) "已移出分组" else "已移至「$groupLabel」"
        }
    }

    fun createGroupAndMoveSingle(id: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val currentTab = tab.value
        viewModelScope.launch {
            val newId = groupRepo.create(scopeForTab(currentTab), trimmed) ?: return@launch
            applyGroupForTab(currentTab, listOf(id), newId)
            batchFeedback.value = "已新建「$trimmed」并移入"
        }
    }

    fun enterSelectionMode(initialId: Long? = null) {
        selectionMode.value = true
        selectedIds.value = initialId?.let { setOf(it) } ?: emptySet()
    }

    fun exitSelectionMode() {
        selectionMode.value = false
        selectedIds.value = emptySet()
    }

    fun toggleSelect(id: Long) {
        val cur = selectedIds.value
        selectedIds.value = if (id in cur) cur - id else cur + id
    }

    fun selectAll(ids: List<Long>) {
        val all = ids.toSet()
        val cur = selectedIds.value
        selectedIds.value = if (all.isNotEmpty() && cur.containsAll(all)) emptySet() else all
    }

    fun clearBatchFeedback() {
        batchFeedback.value = null
    }

    fun batchMoveToGroup(groupId: Long?, groupLabel: String) {
        val ids = selectedIds.value
        if (ids.isEmpty()) return
        val currentTab = tab.value
        viewModelScope.launch {
            applyGroupForTab(currentTab, ids, groupId)
            val count = ids.size
            exitSelectionMode()
            batchFeedback.value = if (groupId == null) {
                "已将 $count 项移出分组"
            } else {
                "已将 $count 项移至「$groupLabel」"
            }
        }
    }

    fun batchCreateAndMove(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val ids = selectedIds.value
        if (ids.isEmpty()) return
        val currentTab = tab.value
        viewModelScope.launch {
            val newId = groupRepo.create(scopeForTab(currentTab), trimmed) ?: return@launch
            applyGroupForTab(currentTab, ids, newId)
            val count = ids.size
            exitSelectionMode()
            batchFeedback.value = "已新建「$trimmed」并移入 $count 项"
        }
    }

    private suspend fun applyGroupForTab(tabIndex: Int, ids: Collection<Long>, groupId: Long?) {
        when (tabIndex) {
            0 -> accounts.setGroupForIds(ids, groupId)
            1 -> ai.setGroupForIds(ids, groupId)
            2 -> prompts.setGroupForIds(ids, groupId)
            else -> totps.setGroupForIds(ids, groupId)
        }
    }

    /** 批量删除当前 Tab 已勾选条目（软删除进回收站，单事务分片执行），完成后退出多选并提供一键撤销。 */
    fun batchDeleteSelected() {
        val ids = selectedIds.value
        if (ids.isEmpty()) return
        val currentTab = tab.value
        val count = ids.size
        val targetForTab = when (currentTab) {
            0 -> DeleteTarget.ACCOUNT
            1 -> DeleteTarget.AI
            2 -> DeleteTarget.PROMPT
            else -> DeleteTarget.TOTP
        }
        viewModelScope.launch {
            when (currentTab) {
                0 -> accounts.deleteByIds(ids)
                1 -> ai.deleteByIds(ids)
                2 -> prompts.deleteByIds(ids)
                else -> totps.deleteByIds(ids)
            }
            exitSelectionMode()
            _undoDelete.value = UndoDelete(
                targetForTab,
                ids.toList(),
                "已将 $count 项${scopeForTab(currentTab).label}移入回收站"
            )
        }
    }

    private data class ListParams(
        val tab: Int,
        val query: String,
        val tag: String?,
        val groupFilter: Long
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val rawList: Flow<HomeList> =
        combine(tab, query, tag, groupFilter) { t, q, g, gf -> ListParams(t, q, g, gf) }
            .flatMapLatest { p ->
                if (p.query.isBlank()) {
                    when (p.tab) {
                        0 -> accounts.observeAll(p.query, p.tag, p.groupFilter).map { HomeList.Accounts(it) }
                        1 -> ai.observeAll(p.query, p.tag, p.groupFilter).map { HomeList.Ai(it) }
                        2 -> prompts.observeSummaries(p.query, p.tag, p.groupFilter).map { HomeList.Prompts(it) }
                        else -> totps.observeAll(p.query, p.groupFilter).map { HomeList.Totps(it) }
                    }
                } else {
                    // 有关键词时改在本地全量轻量流上做拼音 / 首字母打分：不再重复一次 SQL LIKE，
                    // 且 `zfb` / `txy` / `ds` 这类首字母输入也能命中（与全局聚合视图完全同口径）。
                    when (p.tab) {
                        0 -> allAccountsFlow.map { items ->
                            HomeList.Accounts(
                                rankAccounts(
                                    p.query,
                                    items.filter { w ->
                                        matchesGroupFilter(w.entry.groupId, p.groupFilter) &&
                                            (p.tag.isNullOrBlank() || w.tags.any { it.name == p.tag })
                                    }
                                )
                            )
                        }

                        1 -> allAiFlow.map { items ->
                            HomeList.Ai(
                                rankAi(
                                    p.query,
                                    items.filter { w ->
                                        matchesGroupFilter(w.entry.groupId, p.groupFilter) &&
                                            (p.tag.isNullOrBlank() || w.tags.any { it.name == p.tag })
                                    }
                                )
                            )
                        }

                        2 -> {
                            // 轻量投影不带标签：标签筛选交给 SQL 只做一次投影查询，依然不触碰 BLOB
                            val base = if (p.tag.isNullOrBlank()) {
                                allPromptsFlow
                            } else {
                                prompts.observeSummaries("", p.tag)
                            }
                            base.map { items ->
                                HomeList.Prompts(
                                    rankPrompts(
                                        p.query,
                                        items.filter { matchesGroupFilter(it.entry.groupId, p.groupFilter) }
                                    )
                                )
                            }
                        }

                        else -> allTotpsFlow.map { items ->
                            HomeList.Totps(
                                rankTotps(
                                    p.query,
                                    items.filter { matchesGroupFilter(it.groupId, p.groupFilter) }
                                )
                            )
                        }
                    }
                }
            }

    /**
     * 展示列表 = 原始查询流 × 排序偏好。
     *
     * 与 [rawList] 做 `combine` 而不是把排序塞进 DAO：切换排序时零数据库重复查询，
     * 配合 `LazyColumn` 的 `animateItem()` 可以直接丝滑重排。
     */
    val list: StateFlow<HomeList> =
        combine(rawList, sortOrder) { homeList, order ->
            when (homeList) {
                is HomeList.Accounts -> HomeList.Accounts(HomeListSorter.sortAccounts(homeList.items, order))
                is HomeList.Ai -> HomeList.Ai(HomeListSorter.sortAi(homeList.items, order))
                is HomeList.Prompts -> HomeList.Prompts(HomeListSorter.sortPrompts(homeList.items, order))
                is HomeList.Totps -> HomeList.Totps(HomeListSorter.sortTotps(homeList.items, order))
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeList.Accounts(emptyList()))

    fun setTab(i: Int) {
        if (tab.value != i) exitSelectionMode()
        tab.value = i
    }
    fun setQuery(q: String) {
        query.value = q
        // 搜索词一空，分类筛选立即归位「全部」，下次搜索永远从完整视图开始
        if (q.isBlank()) searchScope.value = SearchScope.ALL
    }
    fun setTag(t: String?) { tag.value = if (tag.value == t) null else t }

    companion object {
        fun factory(vault: VaultSession, settings: SettingsStore) = viewModelFactory {
            initializer {
                HomeViewModel(
                    vault.accounts,
                    vault.aiConfigs,
                    vault.prompts,
                    vault.groups,
                    vault.totps,
                    vault.tags,
                    vault.trash,
                    settings
                )
            }
        }
    }
}

/* ============ 离线拼音打分与相关度排序（全局聚合与单 Tab 列表共用一套口径） ============ */

/** 账号域得分：名称 / 用户名 / 邮箱 / 手机 / 网址 / 备注 + 标签名，全拼与首字母都能命中。 */
private fun accountScore(query: String, item: AccountWithTags): Int = PinyinSearch.matchScore(
    query,
    item.entry.title,
    item.entry.username,
    item.entry.email,
    item.entry.phone,
    item.entry.websiteUrl,
    item.entry.notes,
    *item.tags.map { it.name }.toTypedArray()
)

/**
 * AI 配置得分：平台名 / BaseURL / 备注 + 各 Key 的名称与模型 + 标签名。
 *
 * `apiKey` 本体只作为**末尾兜底字段**：用户明确粘贴 Key 前缀时能命中，但完整 Key 不会抢占标题权重。
 */
private fun aiScore(query: String, item: AiConfigWithTags): Int {
    val fields = buildList<String?> {
        add(item.entry.title)
        add(item.entry.baseUrl)
        add(item.entry.notes)
        item.keys.forEach { key ->
            add(key.name)
            addAll(key.models)
        }
        item.tags.forEach { add(it.name) }
        item.keys.forEach { add(it.apiKey) }
    }
    return PinyinSearch.matchScore(query, *fields.toTypedArray())
}

/** 提示词得分：标题 / 备注直接打分；正文或字段内容命中（SQL 已筛出的 id）给 35 分保底。 */
private fun promptScore(query: String, item: PromptSummary, sqlMatchedIds: Set<Long>): Int {
    val byField = PinyinSearch.matchScore(query, item.entry.title, item.entry.notes)
    return when {
        byField > 0 -> byField
        item.entry.id in sqlMatchedIds -> 35
        else -> 0
    }
}

/** 2FA 得分：服务商 / 账号 / 备注。 */
private fun totpScore(query: String, entry: TotpEntry): Int =
    PinyinSearch.matchScore(query, entry.issuer, entry.account, entry.notes)

/** 分组筛选的内存等价实现（与仓库层 [GroupFilter] 语义一致）。 */
private fun matchesGroupFilter(groupId: Long?, filter: Long): Boolean = when (filter) {
    GroupFilter.ALL -> true
    GroupFilter.UNGROUPED -> groupId == null
    else -> groupId == filter
}

/** 账号：得分降序 → 置顶 → 最近使用 → id 兜底，保证同分时顺序稳定不跳动。 */
private fun rankAccounts(query: String, items: List<AccountWithTags>): List<AccountWithTags> =
    items.mapNotNull { item ->
        val score = accountScore(query, item)
        if (score > 0) item to score else null
    }.sortedWith(
        compareByDescending<Pair<AccountWithTags, Int>> { it.second }
            .thenByDescending { it.first.entry.pinned }
            .thenByDescending { it.first.entry.lastUsedAt }
            .thenBy { it.first.entry.id }
    ).map { it.first }

/** AI 配置：得分降序 → 置顶 → 最近使用 → id 兜底。 */
private fun rankAi(query: String, items: List<AiConfigWithTags>): List<AiConfigWithTags> =
    items.mapNotNull { item ->
        val score = aiScore(query, item)
        if (score > 0) item to score else null
    }.sortedWith(
        compareByDescending<Pair<AiConfigWithTags, Int>> { it.second }
            .thenByDescending { it.first.entry.pinned }
            .thenByDescending { it.first.entry.lastUsedAt }
            .thenBy { it.first.entry.id }
    ).map { it.first }

/** 提示词：得分降序 → 置顶 → 最近使用 → id 兜底（正文命中给保底分）。 */
private fun rankPrompts(
    query: String,
    items: List<PromptSummary>,
    sqlMatchedIds: Set<Long> = emptySet()
): List<PromptSummary> =
    items.mapNotNull { item ->
        val score = promptScore(query, item, sqlMatchedIds)
        if (score > 0) item to score else null
    }.sortedWith(
        compareByDescending<Pair<PromptSummary, Int>> { it.second }
            .thenByDescending { it.first.entry.pinned }
            .thenByDescending { it.first.entry.lastUsedAt }
            .thenBy { it.first.entry.id }
    ).map { it.first }

/** 2FA：得分降序 → 置顶 → 最近使用 → id 兜底。 */
private fun rankTotps(query: String, items: List<TotpEntry>): List<TotpEntry> =
    items.mapNotNull { entry ->
        val score = totpScore(query, entry)
        if (score > 0) entry to score else null
    }.sortedWith(
        compareByDescending<Pair<TotpEntry, Int>> { it.second }
            .thenByDescending { it.first.pinned }
            .thenByDescending { it.first.lastUsedAt }
            .thenBy { it.first.id }
    ).map { it.first }

private data class ActionTarget(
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
    val sectionTitle = when (tab) {
        0 -> "账号"
        1 -> "AI 配置"
        2 -> "提示词"
        else -> "2FA 验证"
    }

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
            actionLabel = "撤销",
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
            scopeLabel = scopeForTab(tab).label,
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
        BatchGroupSheet(
            scopeLabel = scopeForTab(tab).label,
            selectedCount = selectedIds.size,
            groups = groups,
            onDismiss = { batchSheetOpen = false },
            onApplyGroup = { gid ->
                val label = groups.firstOrNull { it.id == gid }?.name.orEmpty()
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
        BatchGroupSheet(
            scopeLabel = scopeForTab(tab).label,
            selectedCount = 1,
            groups = groups,
            onDismiss = { singleMoveId = null },
            onApplyGroup = { gid ->
                val label = groups.firstOrNull { it.id == gid }?.name.orEmpty()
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
        EntryActionSheet(
            title = target.title,
            subtitle = target.subtitle,
            actions = buildList {
                add(
                    BkSheetAction(
                        label = if (target.pinned) "取消置顶" else "置顶",
                        icon = Icons.Filled.Star,
                        onClick = {
                            when (target.target) {
                                HomeViewModel.DeleteTarget.ACCOUNT -> vm.toggleAccountPin(target.id, !target.pinned)
                                HomeViewModel.DeleteTarget.AI -> vm.toggleAiPin(target.id, !target.pinned)
                                HomeViewModel.DeleteTarget.PROMPT -> vm.togglePromptPin(target.id, !target.pinned)
                                HomeViewModel.DeleteTarget.TOTP -> vm.toggleTotpPin(target.id, !target.pinned)
                            }
                        }
                    )
                )
                add(
                    BkSheetAction(
                        label = "移至分组",
                        icon = Icons.AutoMirrored.Filled.List,
                        onClick = { singleMoveId = target.id }
                    )
                )
                add(
                    BkSheetAction(
                        label = "进入批量选择",
                        icon = Icons.Filled.Check,
                        onClick = { vm.enterSelectionMode(initialId = target.id) }
                    )
                )
                add(
                    BkSheetAction(
                        label = "编辑",
                        icon = Icons.Filled.Edit,
                        onClick = {
                            nav.navigate(
                                when (target.target) {
                                    HomeViewModel.DeleteTarget.ACCOUNT -> "account/edit?accountId=${target.id}"
                                    HomeViewModel.DeleteTarget.AI -> "ai/edit?aiConfigId=${target.id}"
                                    HomeViewModel.DeleteTarget.PROMPT -> "prompt/edit?promptId=${target.id}"
                                    HomeViewModel.DeleteTarget.TOTP -> "totp/edit?totpId=${target.id}"
                                }
                            )
                        }
                    )
                )
                // 编辑之后、导出二维码 / 删除之前：一键完整克隆
                add(
                    BkSheetAction(
                        label = "复制一份",
                        customIcon = { tint ->
                            Icon(
                                painter = painterResource(R.drawable.ic_copy),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = { vm.duplicateEntry(target.target, target.id) }
                    )
                )
                // 仅 2FA 条目：编辑之后、删除之前插入「导出二维码」
                val totpTarget = target.totpEntry
                if (totpTarget != null) {
                    add(
                        BkSheetAction(
                            label = "导出二维码",
                            customIcon = { tint -> BkQrGlyph(tint = tint, modifier = Modifier.size(19.dp)) },
                            onClick = { qrExportEntry = totpTarget }
                        )
                    )
                }
                add(
                    BkSheetAction(
                        label = "删除",
                        icon = Icons.Filled.Delete,
                        danger = true,
                        onClick = {
                            vm.requestDelete(
                                HomeViewModel.PendingDelete(target.target, target.id, target.title)
                            )
                        }
                    )
                )
            },
            onDismiss = { actionTarget = null }
        )
    }

    qrExportEntry?.let { entry ->
        TotpQrDialog(
            issuer = entry.issuer,
            account = entry.account,
            secret = entry.secret,
            algorithm = TotpAlgorithm.from(entry.algorithm),
            digits = if (entry.digits == 8) 8 else 6,
            period = entry.period.coerceAtLeast(1),
            onDismiss = { qrExportEntry = null }
        )
    }

    // 桌面快捷方式「生成密码」：不落库、直达生成面板，采用后直接复制到剪贴板
    if (showQuickPwGen) {
        PasswordGeneratorSheet(
            onDismiss = { showQuickPwGen = false },
            onUse = { pw ->
                copyToClipboard(app, "生成的密码", pw)
                showQuickPwGen = false
                vm.showFeedback("已复制生成的密码")
            }
        )
    }

    if (batchDeleteConfirmOpen && selectedIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { batchDeleteConfirmOpen = false },
            containerColor = c.surface,
            title = {
                Text(
                    text = "移入回收站？",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
            },
            text = {
                Text(
                    text = buildString {
                        append("已选的 ${selectedIds.size} 项${scopeForTab(tab).label}将移入回收站保留 30 天，期间可随时恢复。")
                        if (tab == 3) {
                            append("\n平台侧的两步验证绑定不受影响。")
                        }
                    },
                    fontSize = 14.sp,
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        batchDeleteConfirmOpen = false
                        vm.batchDeleteSelected()
                    }
                ) {
                    Text(
                        text = "移入回收站（${selectedIds.size}）",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { batchDeleteConfirmOpen = false }) {
                    Text("取消", fontSize = 14.sp, color = c.textSecondary)
                }
            }
        )
    }

    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { vm.dismissDelete() },
            containerColor = c.surface,
            title = { Text("移入回收站？", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Text(
                    "「${item.title}」将移入回收站保留 30 天，期间可在首页顶栏或设置中的「回收站」恢复。",
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.confirmDelete() }) {
                    Text("移入回收站", color = c.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissDelete() }) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    val filtered = query.isNotBlank() || (tab != 3 && tag != null) || groupFilter != GroupFilter.ALL
    val showGroupBadgeOnCard = groupFilter == GroupFilter.ALL

    // 搜索态：底栏每个 Tab 挂实时命中角标（0 命中不挂，保持底栏清爽）
    val navTabs = remember(accountCount, aiCount, promptCount, totpCount, searchMatches, searching) {
        fun matchBadgeAt(index: Int): Int? =
            if (searching) searchMatches.getOrElse(index) { 0 }.takeIf { it > 0 } else null
        listOf(
            BkNavTab("账号", accountCount, matchBadgeAt(0)) { tint -> NavKeyGlyph(tint) },
            BkNavTab("AI", aiCount, matchBadgeAt(1)) { tint -> NavAiGlyph(tint) },
            BkNavTab("提示词", promptCount, matchBadgeAt(2)) { tint -> NavPromptGlyph(tint) },
            BkNavTab("2FA", totpCount, matchBadgeAt(3)) { tint -> NavTotpGlyph(tint) }
        )
    }

    Scaffold(
        containerColor = c.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
                            .background(c.background)
                            .statusBarsPadding()
                            .padding(start = 18.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            AnimatedContent(
                                targetState = sectionTitle,
                                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(110)) },
                                modifier = Modifier.weight(1f, fill = false),
                                label = "sectionTitle"
                            ) { title ->
                                Text(
                                    text = title,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.5).sp,
                                    color = c.textPrimary,
                                    // 顶栏常驻工作台入口后，标题必须单行收敛，360dp 窄屏与大字号下都不许换行挤压
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (currentTotalCount > 0) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(c.surfaceMuted)
                                        .padding(horizontal = 8.5.dp, vertical = 2.5.dp)
                                ) {
                                    Text(
                                        text = "$currentTotalCount",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = c.monoFamily,
                                        color = c.textSecondary
                                    )
                                }
                            }
                        }

                        // 局域网工作台：右侧第一枚、跨 4 个 Tab 常驻的最高优先级入口，一眼可见一键直达
                        LanWorkbenchTopButton(
                            running = lanState.running,
                            onClick = { nav.navigate("lan/transfer") }
                        )
                        Spacer(Modifier.width(6.dp))
                        // 回收站一级入口：随时一键直达，有已删除条目时挂清晰数字角标
                        Box {
                            TopActionIcon(
                                icon = Icons.Filled.Delete,
                                contentDescription = if (trashCount > 0) "回收站（$trashCount 项）" else "回收站",
                                tint = if (trashCount > 0) c.warn else c.textSecondary,
                                onClick = { nav.navigate("trash") }
                            )
                            if (trashCount > 0) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-4).dp)
                                        .height(16.dp)
                                        .widthIn(min = 16.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(c.warn)
                                        .border(1.2.dp, c.background, RoundedCornerShape(999.dp))
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (trashCount > 99) "99+" else "$trashCount",
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = c.monoFamily,
                                        color = Color.White,
                                        lineHeight = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        TopActionIcon(
                            icon = Icons.Filled.Lock,
                            contentDescription = "立即锁定",
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                app.container.vaultManager.lock()
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        // 设置入口：右上角挂一枚克制的琥珀色小点，提示自动备份已逾期
                        Box {
                            TopActionIcon(
                                icon = Icons.Filled.Settings,
                                contentDescription = "设置",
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
                                    contentDescription = "手动添加 2FA",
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
                                        Text("扫码添加", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                            Icon(Icons.Filled.Add, contentDescription = "新增", modifier = Modifier.size(22.dp))
                            AnimatedVisibility(
                                visible = fabExpanded,
                                enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                                exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Spacer(Modifier.width(7.dp))
                                    AnimatedContent(
                                        targetState = when (tab) {
                                            0 -> "新建账号"
                                            1 -> "新建配置"
                                            else -> "新建提示词"
                                        },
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
                    placeholder = "搜索名称、账号、模型或拼音首字母（如 zfb）",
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
                                    label = "全部",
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
                                        label = "未分组",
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
                            } else null
                        )
                    }
                }
            }

            // 自动备份逾期提醒：轻量柔和的一条，可直达设置也可随手收起
            AnimatedVisibility(
                visible = backupOverdue && !overdueDismissed && !selectionMode,
                enter = fadeIn(tween(180)) + expandVertically(BkMotion.smooth()),
                exit = fadeOut(tween(120)) + shrinkVertically(BkMotion.smooth())
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.warnSoft)
                        .border(0.5.dp, c.warn.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "自动备份已超过 7 天未更新",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.warn,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "去备份",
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
                            contentDescription = "收起备份提醒",
                            tint = c.warn.copy(alpha = 0.7f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // 内容区：搜索态（非多选）切到跨 4 域聚合页，其余状态沿用原有 Tab 列表
            AnimatedContent(
                targetState = if (searching && !selectionMode) HOME_SEARCH_PANE else tab,
                transitionSpec = {
                    if (initialState == HOME_SEARCH_PANE || targetState == HOME_SEARCH_PANE) {
                        // 进出搜索聚合页用柔和淡入淡出，避免与 Tab 左右滑动方向互相打架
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

                    0 -> {
                        val items = (list as? HomeList.Accounts)?.items.orEmpty()
                        if (items.isEmpty()) {
                            BkEmpty(
                                icon = Icons.Filled.Search,
                                title = if (!filtered) "还没有账号" else "没有匹配的账号",
                                desc = if (!filtered)
                                    "将散落各处的网站账号与密码收进本地加密金库，随查随用。"
                                else "换个关键词，或清除当前筛选条件查看全部条目。",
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
                                state = accountListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(items, key = { it.entry.id }) { w ->
                                    Box(Modifier.animateItem()) {
                                        AccountCard(
                                            w = w,
                                            groupName = if (showGroupBadgeOnCard) w.entry.groupId?.let { groupMap[it] } else null,
                                            selectionMode = selectionMode,
                                            selected = w.entry.id in selectedIds,
                                            onToggleSelect = { vm.toggleSelect(w.entry.id) },
                                            onOpen = { nav.navigate("account/detail/${w.entry.id}") },
                                            onCopyPassword = {
                                                copyToClipboard(app, "密码", w.entry.password)
                                                vm.touchAccount(w.entry.id)
                                            },
                                            onLongClick = {
                                                actionTarget = ActionTarget(
                                                    target = HomeViewModel.DeleteTarget.ACCOUNT,
                                                    id = w.entry.id,
                                                    title = w.entry.title,
                                                    subtitle = w.entry.username.takeIf { it.isNotBlank() } ?: w.entry.email,
                                                    pinned = w.entry.pinned
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        val items = (list as? HomeList.Ai)?.items.orEmpty()
                        if (items.isEmpty()) {
                            BkEmpty(
                                icon = Icons.Filled.Search,
                                title = if (!filtered) "还没有 AI 配置" else "没有匹配的配置",
                                desc = if (!filtered)
                                    "集中管理各平台 API Key、BaseURL 与模型 ID，并支持一键连通性测试。"
                                else "换个关键词，或清除当前筛选条件查看全部条目。",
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
                                state = aiListState,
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
                                            onCopyFirstKey = w.keys.firstOrNull()?.apiKey?.takeIf { it.isNotBlank() }?.let { key ->
                                                {
                                                    copyToClipboard(app, "API Key", key)
                                                    vm.touchAi(w.entry.id)
                                                }
                                            },
                                            onLongClick = {
                                                actionTarget = ActionTarget(
                                                    target = HomeViewModel.DeleteTarget.AI,
                                                    id = w.entry.id,
                                                    title = w.entry.title,
                                                    subtitle = w.entry.baseUrl.removePrefix("https://").removePrefix("http://"),
                                                    pinned = w.entry.pinned
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        val items = (list as? HomeList.Prompts)?.items.orEmpty()
                        if (items.isEmpty()) {
                            BkEmpty(
                                icon = Icons.AutoMirrored.Filled.List,
                                title = if (!filtered) "还没有提示词" else "没有匹配的提示词",
                                desc = if (!filtered)
                                    "收藏常用的对话模板、生图咒语与参考图，随时取用。"
                                else "换个关键词，或清除当前筛选条件查看全部条目。",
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
                                state = promptListState,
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
                                                actionTarget = ActionTarget(
                                                    target = HomeViewModel.DeleteTarget.PROMPT,
                                                    id = w.entry.id,
                                                    title = w.entry.title,
                                                    subtitle = when (PromptType.from(w.entry.type)) {
                                                        PromptType.IMAGEGEN -> "生图提示词"
                                                        PromptType.CUSTOM -> "自定义提示词"
                                                        PromptType.REGULAR -> "常规提示词"
                                                    },
                                                    pinned = w.entry.pinned
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        val items = (list as? HomeList.Totps)?.items.orEmpty()
                        if (items.isEmpty()) {
                            BkEmpty(
                                icon = Icons.Filled.Lock,
                                title = if (!filtered) "还没有 2FA 验证" else "没有匹配的 2FA",
                                desc = if (!filtered)
                                    "扫描网站两步验证二维码，离线实时生成 6 位动态码，点击即复制。"
                                else "换个关键词，或清除当前筛选条件查看全部条目。",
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
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                                Text("扫描二维码", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = c.onAccent)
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
                                                Text("手动输入", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = c.textPrimary)
                                            }
                                        }
                                    }
                                }
                            )
                        } else {
                            LazyColumn(
                                state = totpListState,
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
                                            onCopy = {
                                                copyToClipboard(app, "验证码", it)
                                                vm.touchTotp(entry.id)
                                            },
                                            onMenu = {
                                                actionTarget = ActionTarget(
                                                    target = HomeViewModel.DeleteTarget.TOTP,
                                                    id = entry.id,
                                                    title = entry.issuer.ifBlank { "未命名 2FA" },
                                                    subtitle = entry.account.takeIf { it.isNotBlank() },
                                                    pinned = entry.pinned,
                                                    totpEntry = entry
                                                )
                                            }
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

/* ============ 搜索栏内嵌标签筛选按钮 + 弹窗 ============ */

@Composable
private fun TagSearchTrigger(
    activeTag: String?,
    onOpenSheet: () -> Unit,
    onClear: () -> Unit
) {
    val c = BkTheme.colors
    val active = activeTag != null
    Row(
        Modifier
            .padding(start = 4.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) c.accentSoft else c.surfaceMuted)
            .border(0.5.dp, if (active) c.accent.copy(alpha = 0.4f) else c.border, RoundedCornerShape(9.dp))
            .tactileClickable(pressedScale = 0.93f, haptic = true, onClick = onOpenSheet)
            .padding(start = 9.dp, end = if (active) 5.dp else 9.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = if (activeTag != null) "# $activeTag" else "# 标签",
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
                Icon(Icons.Filled.Close, contentDescription = "清除标签", tint = c.accent, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TagFilterSheet(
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

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (managing) "管理标签" else "按标签筛选",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (!managing && selected != null) {
                    Text(
                        text = "清除",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .tactileClickable(pressedScale = 0.92f) { onSelect(null) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                if (tagEntities.isNotEmpty() || managing) {
                    Text(
                        text = if (managing) "完成" else "管理",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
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
                        label = "全部标签",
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
                    text = "暂无标签",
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
                                text = "重命名",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tactileClickable(pressedScale = 0.92f, haptic = true) { renameTarget = t }
                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                            )
                            Text(
                                text = "删除",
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
                    text = "标签只用于分类，重命名或删除都不会动到任何条目本身。",
                    fontSize = 11.5.sp,
                    color = c.textTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    renameTarget?.let { t ->
        TagNameDialog(
            title = "重命名标签",
            initial = t.name,
            takenNames = tagEntities.filter { it.id != t.id }.map { it.name }.toSet(),
            confirmText = "保存",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                onRename(t.id, t.name, name)
                renameTarget = null
            }
        )
    }

    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = c.surface,
            title = {
                Text(
                    "删除标签「# ${t.name}」？",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
            },
            text = {
                Text(
                    "仅从各条目移除该标签，不删除条目本身。",
                    fontSize = 14.sp,
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { onDelete(t.id, t.name); deleteTarget = null }) {
                    Text("删除", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("取消", fontSize = 14.sp, color = c.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun TagNameDialog(
    title: String,
    initial: String,
    takenNames: Set<String> = emptySet(),
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val c = BkTheme.colors
    var name by remember { mutableStateOf(initial) }
    val trimmed = name.trim()
    val duplicated = trimmed.isNotEmpty() && trimmed in takenNames
    val canSave = trimmed.isNotEmpty() && !duplicated

    fun submit() {
        if (canSave) onConfirm(trimmed)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("标签名称", fontSize = 14.sp, color = c.textTertiary) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (duplicated) c.danger else c.accent,
                        unfocusedBorderColor = if (duplicated) c.danger else c.borderStrong
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth()
                )
                if (duplicated) {
                    Text("已存在同名标签", fontSize = 12.sp, color = c.danger)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, enabled = canSave) {
                Text(
                    confirmText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (canSave) c.accent else c.textTertiary
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", fontSize = 14.sp, color = c.textSecondary) }
        }
    )
}

/* ============ 顶栏与分组工具下拉选择器 ============ */

@Composable
private fun TopActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color? = null
) {
    val c = BkTheme.colors
    Box(
        Modifier
            .size(36.dp)
            .then(
                if (!c.isDark) Modifier.shadow(
                    elevation = 0.75.dp,
                    shape = RoundedCornerShape(11.dp),
                    ambientColor = Color(0x0F000000),
                    spotColor = Color(0x12000000)
                ) else Modifier
            )
            .clip(RoundedCornerShape(11.dp))
            .background(c.surface)
            .border(0.5.dp, c.border, RoundedCornerShape(11.dp))
            .tactileClickable(pressedScale = 0.9f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: c.textSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 首页顶栏「局域网工作台」胶囊入口：全站最显眼的一键直达位。
 *
 * 未运行 → 品牌色描边胶囊「工作台」+ 显示器图标，主动邀请点击；
 * 已运行 → 绿色胶囊「运行中」+ 实心圆点，离开首页也能一眼看到服务仍在跑。
 */
@Composable
private fun LanWorkbenchTopButton(running: Boolean, onClick: () -> Unit) {
    val c = BkTheme.colors
    val shape = RoundedCornerShape(11.dp)
    val bg by animateColorAsState(
        targetValue = if (running) c.okSoft else c.accentSoft,
        animationSpec = tween(160),
        label = "lanWorkbenchBg"
    )
    val stroke by animateColorAsState(
        targetValue = if (running) c.ok.copy(alpha = 0.35f) else c.accent.copy(alpha = 0.28f),
        animationSpec = tween(160),
        label = "lanWorkbenchStroke"
    )
    Row(
        Modifier
            .height(36.dp)
            .then(
                if (!c.isDark) Modifier.shadow(
                    elevation = 0.75.dp,
                    shape = shape,
                    ambientColor = Color(0x0F000000),
                    spotColor = Color(0x12000000)
                ) else Modifier
            )
            .clip(shape)
            .background(bg)
            .border(0.75.dp, stroke, shape)
            .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onClick)
            .padding(horizontal = 9.5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (running) {
            Box(
                Modifier
                    .size(6.5.dp)
                    .clip(CircleShape)
                    .background(c.ok)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "运行中",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.ok,
                maxLines = 1,
                softWrap = false
            )
        } else {
            BkLanWorkbenchGlyph(tint = c.accent, modifier = Modifier.size(14.5.dp))
            Spacer(Modifier.width(4.5.dp))
            Text(
                text = "工作台",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.accent,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 分组栏右侧紧凑下拉选择器：仅占 40×38dp，把 >85% 的水平空间让给分组标签滑动；
 * 展开后集中提供排序方式（单选直切）、分组管理（新建/拖拽排序）与批量选择。
 */
@Composable
private fun GroupToolbarDropdownButton(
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
    onOpenAudit: (() -> Unit)? = null
) {
    val c = BkTheme.colors
    val customSort = sortOrder != HomeSortOrder.RECENT_USED
    val highlighted = expanded || customSort
    val bg by animateColorAsState(
        targetValue = if (highlighted) c.accentSoft else c.surface,
        animationSpec = tween(160),
        label = "groupToolsBg"
    )
    val stroke by animateColorAsState(
        targetValue = if (highlighted) c.accent.copy(alpha = 0.45f) else c.borderStrong.copy(alpha = 0.8f),
        animationSpec = tween(160),
        label = "groupToolsBorder"
    )
    val iconTint by animateColorAsState(
        targetValue = if (highlighted) c.accent else c.textSecondary,
        animationSpec = tween(160),
        label = "groupToolsTint"
    )

    Box {
        Box(
            Modifier
                .width(42.dp)
                .height(38.dp)
                .then(
                    if (!c.isDark && !highlighted) Modifier.shadow(
                        elevation = 0.75.dp,
                        shape = RoundedCornerShape(12.dp),
                        ambientColor = Color(0x0F000000),
                        spotColor = Color(0x12000000)
                    ) else Modifier
                )
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .border(0.75.dp, stroke, RoundedCornerShape(12.dp))
                .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            TuneSlidersGlyph(tint = iconTint, modifier = Modifier.size(18.dp))
            if (customSort) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 6.dp)
                        .size(5.5.dp)
                        .clip(CircleShape)
                        .background(c.accent)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            offset = DpOffset(x = 0.dp, y = 6.dp),
            shape = RoundedCornerShape(16.dp),
            containerColor = c.surface,
            tonalElevation = 0.dp,
            shadowElevation = if (c.isDark) 4.dp else 10.dp,
            border = BorderStroke(0.5.dp, c.border),
            modifier = Modifier.width(224.dp)
        ) {
            Text(
                text = "排序方式（置顶优先）",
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
                        text = order.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) c.accent else c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "已选中",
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
                        text = if (hasGroups) "管理分组" else "新建分组",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.textPrimary
                    )
                    Text(
                        text = if (hasGroups) "共 $groupCount 个 · 重命名与拖拽排序" else "用分组清晰归类条目",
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
                        text = "批量选择",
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
                            text = "密码安全体检",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.textPrimary
                        )
                        Text(
                            text = "本地扫描弱密码、空密码与复用",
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
private fun TuneSlidersGlyph(tint: Color, modifier: Modifier = Modifier) {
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
private fun ResetFiltersButton(onClick: () -> Unit, label: String = "清除筛选条件") {
    val c = BkTheme.colors
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.accentSoft)
            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.accent)
    }
}

/* ============ 搜索态跨 4 域分类条（全部 / 账号 / AI / 提示词 / 2FA） ============ */

/**
 * 搜索态分类条：与分组筛选栏同高同位置，直接把「几个域各命中多少」摊开给用户。
 *
 * 0 命中的分类默认收起（除非正被选中），避免一排「(0)」把真正有结果的分区挤出屏幕。
 */
@Composable
private fun GlobalSearchScopeBar(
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
                label = "全部 (${results.totalCount})",
                selected = scope == SearchScope.ALL,
                onClick = { onSelect(SearchScope.ALL) }
            )
        }
        items(
            counts.filter { it.second > 0 || it.first == scope },
            key = { "scope_${it.first.name}" }
        ) { (itemScope, count) ->
            BkFilterPill(
                label = "${itemScope.label} ($count)",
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
private fun GlobalSearchBody(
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

    if (!showAccounts && !showAi && !showPrompts && !showTotps) {
        BkEmpty(
            icon = Icons.Filled.Search,
            title = if (results.isEmpty) "未找到匹配条目" else "「${scope.label}」下没有匹配",
            desc = if (results.isEmpty) {
                "支持名称、账号、模型与拼音首字母（如 zfb / txy / ds），换个关键词试试。"
            } else {
                "其他分类里还有命中结果，切回「全部」可以一次看全。"
            },
            modifier = modifier,
            action = if (results.isEmpty) {
                { ResetFiltersButton(onClick = onClearSearch, label = "清空搜索") }
            } else {
                {
                    ResetFiltersButton(
                        onClick = { vm.setSearchScope(SearchScope.ALL) },
                        label = "查看全部（${results.totalCount}）"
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
                BkSectionLabel("账号 · ${results.accounts.size}")
            }
            items(results.accounts, key = { "search_account_${it.entry.id}" }) { w ->
                AccountCard(
                    w = w,
                    groupName = null,
                    onOpen = { nav.navigate("account/detail/${w.entry.id}") },
                    onCopyPassword = {
                        copyToClipboard(app, "密码", w.entry.password)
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
                BkSectionLabel("AI 配置 · ${results.aiConfigs.size}")
            }
            items(results.aiConfigs, key = { "search_ai_${it.entry.id}" }) { w ->
                AiConfigCard(
                    w = w,
                    groupName = null,
                    onOpen = { nav.navigate("ai/detail/${w.entry.id}") },
                    onCopyFirstKey = w.keys.firstOrNull()?.apiKey?.takeIf { it.isNotBlank() }?.let { key ->
                        {
                            copyToClipboard(app, "API Key", key)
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
                BkSectionLabel("提示词 · ${results.prompts.size}")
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
                                subtitle = when (PromptType.from(w.entry.type)) {
                                    PromptType.IMAGEGEN -> "生图提示词"
                                    PromptType.CUSTOM -> "自定义提示词"
                                    PromptType.REGULAR -> "常规提示词"
                                },
                                pinned = w.entry.pinned
                            )
                        )
                    }
                )
            }
        }

        if (showTotps) {
            item(key = "search_section_totp") {
                BkSectionLabel("2FA · ${results.totps.size}")
            }
            items(results.totps, key = { "search_totp_${it.id}" }) { entry ->
                TotpCard(
                    entry = entry,
                    groupName = null,
                    nowMs = nowMs,
                    onCopy = {
                        copyToClipboard(app, "验证码", it)
                        vm.touchTotp(entry.id)
                    },
                    // 聚合页点卡片进「详情 / 编辑」，码的复制仍交给卡片右侧的一键复制按钮
                    onOpen = { nav.navigate("totp/edit?totpId=${entry.id}") },
                    onMenu = {
                        onLongPress(
                            ActionTarget(
                                target = HomeViewModel.DeleteTarget.TOTP,
                                id = entry.id,
                                title = entry.issuer.ifBlank { "未命名 2FA" },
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
private fun CrossTabMatchHints(
    currentTab: Int,
    matches: List<Int>,
    onJumpTab: (Int) -> Unit
) {
    val c = BkTheme.colors
    val labels = listOf("账号", "AI 配置", "提示词", "2FA")
    val others = matches.indices
        .filter { it != currentTab && matches.getOrElse(it) { 0 } > 0 }
        .map { it to matches.getOrElse(it) { 0 } }
    if (others.isEmpty()) return

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "其他分类有匹配结果",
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
                        text = "查看 $label（$count）",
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

@Composable
private fun SelectionTopBar(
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
            contentDescription = "退出多选",
            onClick = onClose
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = "已选 $count 项",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            color = c.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (allSelected) "取消全选" else "全选",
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
private fun BatchSelectionBar(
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
                        text = if (count > 0) "移至分组（$count）" else "请勾选条目",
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
                    text = "删除",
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
private fun SelectionIndicator(selected: Boolean) {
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
private fun NavKeyGlyph(tint: Color) {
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
private fun NavAiGlyph(tint: Color) {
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
private fun NavPromptGlyph(tint: Color) {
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
private fun NavTotpGlyph(tint: Color) {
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

/* ============ 2FA 卡片（整卡点击即复制 + 联动绿色态变反馈 + 显式菜单入口） ============ */

@Composable
private fun TotpCard(
    entry: TotpEntry,
    groupName: String?,
    nowMs: Long,
    onCopy: (String) -> Unit,
    onMenu: () -> Unit,
    /** 非空时整卡点按改为进入详情（聚合搜索页用），复制仍由卡内一键复制按钮承担。 */
    onOpen: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val period = entry.period.coerceAtLeast(1)
    val periodMs = period * 1000L
    // 与 TotpGenerator 完全一致的整数窗口计算：floorDiv / floorMod，跨窗口瞬间不抖动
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

    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }

    fun triggerCopy() {
        totp?.let {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCopy(it.code)
            copied = true
        }
    }

    val remainingMs = periodMs - elapsedMs
    val remaining = ((remainingMs + 999) / 1000L).toInt().coerceIn(1, period)
    val progress = remainingMs.toFloat() / periodMs.toFloat()
    val urgent = remaining <= 5

    // 只在最后 5 秒预览下一周期码：key 含 window + urgent，每个周期最多算 1 次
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

    var nextCopied by remember { mutableStateOf(false) }
    LaunchedEffect(nextCopied) {
        if (nextCopied) {
            delay(1400)
            nextCopied = false
        }
    }
    // 跨周期立刻收掉「已复制下一码」态，避免新码显示成旧的复制反馈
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
        label = "totpCodeColor"
    )

    val subtitle = entry.account.takeIf { it.isNotBlank() }
        ?: entry.notes?.takeIf { it.isNotBlank() }
        ?: "点击复制验证码"

    val marked = selectionMode && selected
    val cardBg by animateColorAsState(
        targetValue = when {
            marked -> c.accentSoft.copy(alpha = 0.25f)
            copied -> c.okSoft.copy(alpha = if (c.isDark) 0.22f else 0.45f)
            else -> c.surface
        },
        animationSpec = tween(200),
        label = "totpCardBg"
    )
    val cardBorder by animateColorAsState(
        targetValue = when {
            marked -> c.accent
            copied -> c.ok.copy(alpha = 0.55f)
            else -> c.border
        },
        animationSpec = tween(200),
        label = "totpCardBorder"
    )
    val cardBorderWidth by animateDpAsState(
        targetValue = if (marked || copied) 1.2.dp else 0.5.dp,
        animationSpec = tween(180),
        label = "totpCardBorderWidth"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        border = BorderStroke(cardBorderWidth, cardBorder),
        shadowElevation = if (c.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileCombinedClickable(
                onClick = {
                    if (selectionMode) {
                        onToggleSelect()
                    } else {
                        val open = onOpen
                        if (open != null) open() else triggerCopy()
                    }
                },
                onLongClick = if (selectionMode) null else onMenu
            )
    ) {
        Row(
            Modifier.padding(
                start = if (selectionMode) 11.dp else 14.dp,
                end = 8.dp,
                top = 13.dp,
                bottom = 13.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = selectionMode,
                enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SelectionIndicator(selected = selected)
                    Spacer(Modifier.width(10.dp))
                }
            }
            BkAvatar(name = entry.issuer.ifBlank { "2FA" }, size = 44.dp, pinned = entry.pinned)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = entry.issuer.ifBlank { "未命名 2FA" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (groupName != null) {
                        GroupPill(name = groupName, compact = true)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                AnimatedContent(
                    targetState = totp?.formatted ?: "— — —",
                    transitionSpec = {
                        (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(180)))
                            .togetherWith(slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "totpCode"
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
                                .then(
                                    if (selectionMode) {
                                        Modifier
                                    } else {
                                        // 多选态不可复制，避免误触卡片的当前码复制
                                        Modifier.tactileClickable(pressedScale = 0.94f) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onCopy(next.code)
                                            nextCopied = true
                                        }
                                    }
                                )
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
            CountdownRing(
                progress = progress,
                seconds = remaining,
                danger = urgent,
                diameter = 34.dp
            )
            AnimatedVisibility(
                visible = !selectionMode,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(120))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BkCopyButton(
                        onCopy = { triggerCopy() },
                        compact = true,
                        externalCopied = copied,
                        contentDescription = "复制验证码",
                        modifier = Modifier.padding(start = 2.dp)
                    )
                    Box(
                        Modifier
                            .padding(start = 2.dp)
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surfaceMuted.copy(alpha = 0.65f))
                            .tactileClickable(pressedScale = 0.88f, haptic = true, onClick = onMenu),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = "更多操作",
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountdownRing(
    progress: Float,
    seconds: Int,
    danger: Boolean,
    diameter: Dp = 36.dp
) {
    val c = BkTheme.colors
    val arcColor by animateColorAsState(
        targetValue = if (danger) c.danger else c.accent,
        animationSpec = tween(420),
        label = "totpRingColor"
    )
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(220, easing = LinearEasing),
        label = "totpRingProgress"
    )
    val secondsColor by animateColorAsState(
        targetValue = if (danger) c.danger else c.textSecondary,
        animationSpec = tween(420),
        label = "totpRingSeconds"
    )

    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = 2.8.dp.toPx()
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
            fontSize = (diameter.value * 0.31f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = c.monoFamily,
            color = secondsColor
        )
    }
}

/* ============ 通用条目卡片（账号 / AI / 提示词） ============ */

@Composable
private fun VaultEntryCard(
    avatarName: String,
    title: String,
    pinned: Boolean,
    subtitle: String,
    groupName: String? = null,
    monoSubtitle: Boolean = false,
    badge: (@Composable () -> Unit)? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val c = BkTheme.colors
    val marked = selectionMode && selected
    val cardBg by animateColorAsState(
        targetValue = if (marked) c.accentSoft.copy(alpha = 0.25f) else c.surface,
        animationSpec = tween(180),
        label = "entryCardBg"
    )
    val cardBorder by animateColorAsState(
        targetValue = if (marked) c.accent else c.border,
        animationSpec = tween(180),
        label = "entryCardBorder"
    )
    val cardBorderWidth by animateDpAsState(
        targetValue = if (marked) 1.2.dp else 0.5.dp,
        animationSpec = tween(180),
        label = "entryCardBorderWidth"
    )
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        border = BorderStroke(cardBorderWidth, cardBorder),
        shadowElevation = if (c.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileCombinedClickable(
                onClick = { if (selectionMode) onToggleSelect() else onClick() },
                onLongClick = if (selectionMode) null else onLongClick
            )
    ) {
        Row(
            Modifier.padding(
                start = if (selectionMode) 11.dp else 14.dp,
                end = 10.dp,
                top = 13.dp,
                bottom = 13.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = selectionMode,
                enter = expandHorizontally(BkMotion.smooth()) + fadeIn(tween(160)),
                exit = shrinkHorizontally(BkMotion.smooth()) + fadeOut(tween(120))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SelectionIndicator(selected = selected)
                    Spacer(Modifier.width(10.dp))
                }
            }
            BkAvatar(name = avatarName, size = 44.dp, pinned = pinned)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (badge != null) {
                        Spacer(Modifier.width(7.dp))
                        badge()
                    }
                }
                Spacer(Modifier.height(3.5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (groupName != null) {
                        GroupPill(name = groupName, compact = true)
                    }
                    Text(
                        text = subtitle,
                        fontSize = 13.sp,
                        fontFamily = if (monoSubtitle) c.monoFamily else null,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            if (trailingAction != null) {
                AnimatedVisibility(
                    visible = !selectionMode,
                    enter = fadeIn(tween(160)) + expandHorizontally(BkMotion.smooth()),
                    exit = fadeOut(tween(120)) + shrinkHorizontally(BkMotion.smooth())
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(4.dp))
                        trailingAction()
                    }
                }
            }
            if (trailingAction == null || selectionMode) {
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}

@Composable
private fun AccountCard(
    w: AccountWithTags,
    groupName: String?,
    onOpen: () -> Unit,
    onCopyPassword: () -> Unit,
    onLongClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val sub = listOfNotNull(
        w.entry.username.takeIf { it.isNotBlank() },
        w.entry.email?.takeIf { it.isNotBlank() && it != w.entry.username }
    ).joinToString(" · ").ifBlank { "未填写用户名" }

    VaultEntryCard(
        avatarName = w.entry.title,
        title = w.entry.title,
        pinned = w.entry.pinned,
        subtitle = sub,
        groupName = groupName,
        trailingAction = if (w.entry.password.isNotBlank()) {
            { BkCopyButton(onCopy = onCopyPassword, compact = true, contentDescription = "复制密码") }
        } else null,
        onClick = onOpen,
        onLongClick = onLongClick,
        selectionMode = selectionMode,
        selected = selected,
        onToggleSelect = onToggleSelect
    )
}

@Composable
private fun AiConfigCard(
    w: AiConfigWithTags,
    groupName: String?,
    onOpen: () -> Unit,
    onCopyFirstKey: (() -> Unit)?,
    onLongClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val status = w.entry.lastTestStatus
    val statusBadge: (@Composable () -> Unit)? = when {
        status == null -> null
        status == "OK" || status.startsWith("OK(") -> {
            { BkPill("可用", PillStyle.OK, withDot = true) }
        }
        else -> {
            { BkPill(status.removePrefix("HTTP_"), PillStyle.ERR, withDot = true) }
        }
    }
    val host = w.entry.baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
    val firstModel = w.keys.firstOrNull()?.models?.firstOrNull()
    val sub = if (firstModel != null) "$host · $firstModel" else "$host · ${w.keys.size} Key"

    VaultEntryCard(
        avatarName = w.entry.title,
        title = w.entry.title,
        pinned = w.entry.pinned,
        subtitle = sub,
        groupName = groupName,
        monoSubtitle = true,
        badge = statusBadge,
        trailingAction = onCopyFirstKey?.let { copy ->
            { BkCopyButton(onCopy = copy, compact = true, contentDescription = "复制首个 API Key") }
        },
        onClick = onOpen,
        onLongClick = onLongClick,
        selectionMode = selectionMode,
        selected = selected,
        onToggleSelect = onToggleSelect
    )
}

@Composable
private fun PromptCard(
    w: PromptSummary,
    groupName: String?,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {}
) {
    val type = PromptType.from(w.entry.type)
    val (typeLabel, pillStyle) = when (type) {
        PromptType.IMAGEGEN -> "生图" to PillStyle.BRAND
        PromptType.CUSTOM -> "自定义" to PillStyle.WARN
        PromptType.REGULAR -> "常规" to PillStyle.MUT
    }
    // 轻量投影：只读三个子表计数，不再触达 images / fields / items 实体
    val fallbackSub = when (type) {
        PromptType.IMAGEGEN -> "生图提示词" + if (w.imageCount > 0) " · ${w.imageCount} 张参考图" else ""
        PromptType.CUSTOM ->
            "${w.fieldCount} 个字段" + if (w.imageCount > 0) " · ${w.imageCount} 张参考图" else ""
        PromptType.REGULAR -> "${w.itemCount} 条提示词"
    }
    VaultEntryCard(
        avatarName = w.entry.title,
        title = w.entry.title,
        pinned = w.entry.pinned,
        subtitle = w.entry.notes?.takeIf { it.isNotBlank() } ?: fallbackSub,
        groupName = groupName,
        badge = { BkPill(typeLabel, pillStyle, withDot = false) },
        onClick = onOpen,
        onLongClick = onLongClick,
        selectionMode = selectionMode,
        selected = selected,
        onToggleSelect = onToggleSelect
    )
}
