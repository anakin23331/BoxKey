package com.boxkey.vault.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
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
import com.boxkey.vault.data.db.Tag
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.data.db.VaultGroup
import com.boxkey.vault.util.PinyinSearch
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
internal fun scopeForTab(tab: Int): GroupScope = when (tab) {
    0 -> GroupScope.ACCOUNT
    1 -> GroupScope.AI
    2 -> GroupScope.PROMPT
    else -> GroupScope.TOTP
}

/** Tab → 全局搜索分类：搜索态点底栏 Tab 时，把聚合结果直接收敛到该域。 */
internal fun searchScopeForTab(tab: Int): SearchScope = when (tab) {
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

    /** 账号列表是否按同平台折叠聚合（持久化在 [SettingsStore]，默认开启）。 */
    val groupSamePlatformAccounts: StateFlow<Boolean> = settings.groupSamePlatformAccounts

    fun setGroupSamePlatformAccounts(enabled: Boolean) =
        settings.setGroupSamePlatformAccounts(enabled)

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
