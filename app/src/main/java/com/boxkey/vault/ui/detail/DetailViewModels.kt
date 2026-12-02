package com.boxkey.vault.ui.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.boxkey.vault.ai.AiProtocol
import com.boxkey.vault.ai.AiSnippetGenerator
import com.boxkey.vault.data.AccountRepository
import com.boxkey.vault.data.AiConfigRepository
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.GroupRepository
import com.boxkey.vault.data.TotpRepository
import com.boxkey.vault.data.db.AccountFull
import com.boxkey.vault.data.db.AiConfigFull
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ai.ConnectivityTester
import com.boxkey.vault.autofill.AutofillMatcher
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AccountDetailViewModel(
    private val app: Application,
    private val accounts: AccountRepository,
    private val groups: GroupRepository,
    private val totps: TotpRepository
) : AndroidViewModel(app) {

    data class Ui(
        val data: AccountFull? = null,
        val deleted: Boolean = false,
        val groupName: String? = null,
        /** 与该账号关联的 2FA 条目（最多 3 条），用于详情页内嵌实时验证码。 */
        val linkedTotps: List<TotpEntry> = emptyList()
    )

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    private var currentId: Long = -1

    fun load(id: Long) {
        if (currentId == id && _ui.value.data != null) return
        currentId = id
        viewModelScope.launch {
            accounts.touch(id) // 查看详情计入最近使用（PRD 3.3）
            combine(
                accounts.observeFullById(id),
                groups.observeByScope(GroupScope.ACCOUNT),
                totps.observeAll("", GroupFilter.ALL)
            ) { w, allGroups, allTotps ->
                // 分组名实时跟随分组重命名 / 删除（删除后返回 null，不再展示 GroupPill）
                Triple(w, allGroups.firstOrNull { it.id == w?.entry?.groupId }?.name, matchLinkedTotps(w, allTotps))
            }.collect { (w, groupName, linked) ->
                _ui.update { it.copy(data = w, groupName = groupName, linkedTotps = linked) }
            }
        }
    }

    /** 内嵌 2FA 的复制：写剪贴板并同时记录 2FA / 账号的最近使用时间。 */
    fun copyTotp(code: String, totpId: Long) {
        copyToClipboard(app, "验证码", code)
        viewModelScope.launch {
            totps.touch(totpId)
            accounts.touch(currentId)
        }
    }

    fun copy(label: String, value: String, sensitive: Boolean = true) {
        copyToClipboard(app, label, value, sensitive)
        viewModelScope.launch { accounts.touch(currentId) }
    }

    /** 删除单条历史密码（v10）：删完由 observeFullById 自动回流刷新列表。 */
    fun deletePasswordHistory(historyId: Long) {
        viewModelScope.launch { accounts.deletePasswordHistory(historyId) }
    }

    /** 清空该账号的全部历史密码（v10）：仅作用于当前查看的账号。 */
    fun clearPasswordHistory() {
        viewModelScope.launch { accounts.clearPasswordHistory(currentId) }
    }

    fun togglePin() {
        val d = _ui.value.data ?: return
        viewModelScope.launch { accounts.setPinned(d.entry.id, !d.entry.pinned) }
    }

    fun delete() {
        viewModelScope.launch {
            accounts.delete(currentId)
            _ui.update { it.copy(deleted = true) }
        }
    }

    companion object {
        fun factory(vault: VaultSession) = viewModelFactory {
            initializer {
                AccountDetailViewModel(
                    app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    accounts = vault.accounts,
                    groups = vault.groups,
                    totps = vault.totps
                )
            }
        }
    }
}

/**
 * 找出与该账号关联的 2FA 条目（最多 3 条，按相关度排序）。
 *
 * 两段式匹配：
 * 1. 主匹配复用 [AutofillMatcher.matchTotps]（与自动填充同一套防钓鱼隔离规则）：
 *    - `androidapp://<pkg>` → 按包名精确匹配原生 App；
 *    - 其它网址 → 取主机名按注册域 / 品牌词匹配。
 * 2. 兜底：账号只填了标题（「GitHub」）没填网址时，用 `issuer` 与标题做温和的双向包含，
 *    补足候选但绝不跨站猜测（标题 / issuer 都至少 2 个字符才参与）。
 *
 * 最后按 id 去重；若 `account` 与账号的用户名 / 邮箱一致（忽略大小写、非空）则排到最前，
 * 因为那通常就是「这个账号自己的那条 2FA」。
 */
private fun matchLinkedTotps(w: AccountFull?, allTotps: List<TotpEntry>): List<TotpEntry> {
    if (w == null || allTotps.isEmpty()) return emptyList()

    val rawUrl = w.entry.websiteUrl?.trim().orEmpty()
    val isAndroidApp = rawUrl.startsWith("androidapp://", ignoreCase = true)
    val pkg = if (isAndroidApp) {
        rawUrl.substringAfter("://").trim().takeIf { it.isNotEmpty() }
    } else {
        null
    }
    val domain = if (isAndroidApp) null else AutofillMatcher.extractHost(rawUrl)

    val merged = LinkedHashMap<Long, TotpEntry>()
    AutofillMatcher.matchTotps(
        entries = allTotps,
        webDomain = domain,
        webScheme = if (domain != null) "https" else null,
        appPackage = pkg,
        appLabel = w.entry.title
    ).forEach { merged[it.id] = it }

    // 兜底：没填网址、只填了标题（如「GitHub」）的账号，用平台标题温和补足候选。
    if (merged.size < LINKED_TOTP_LIMIT) {
        val title = w.entry.title.trim()
        if (title.isNotEmpty()) {
            allTotps.asSequence()
                .filter { it.id !in merged }
                // 回收站里的条目不再展示验证码（与 AutofillMatcher 的过滤保持一致）
                .filter { it.deletedAt == null }
                .filter { e ->
                    val issuer = e.issuer.trim()
                    issuer.isNotEmpty() && (
                        issuer.equals(title, ignoreCase = true) ||
                            (issuer.length >= 2 && title.contains(issuer, ignoreCase = true)) ||
                            (title.length >= 2 && issuer.contains(title, ignoreCase = true))
                        )
                }
                .take(LINKED_TOTP_LIMIT - merged.size)
                .forEach { merged[it.id] = it }
        }
    }

    val username = w.entry.username.trim()
    val email = w.entry.email?.trim().orEmpty()
    // 同一账号名下常常有多条 2FA（工作号 / 小号），把 account 匹配的那条提前最实用。
    fun isOwnAccount(entry: TotpEntry): Boolean {
        val account = entry.account.trim()
        if (account.isEmpty()) return false
        return (username.isNotEmpty() && account.equals(username, ignoreCase = true)) ||
            (email.isNotEmpty() && account.equals(email, ignoreCase = true))
    }

    return merged.values
        .sortedWith(compareByDescending<TotpEntry> { isOwnAccount(it) })
        .take(LINKED_TOTP_LIMIT)
}

/** 详情页最多内嵌展示的 2FA 条数。 */
private const val LINKED_TOTP_LIMIT = 3

class AiConfigDetailViewModel(
    private val app: Application,
    private val aiConfigs: AiConfigRepository,
    private val groups: GroupRepository
) : AndroidViewModel(app) {

    data class Ui(
        val data: AiConfigFull? = null,
        val deleted: Boolean = false,
        val groupName: String? = null
    )

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    /** 连通性测试对话框状态（PRD 3.6：选 Key + 选模型 + 选端点 → 结果/详细原因）。 */
    data class TestState(
        val visible: Boolean = false,
        val selectedKeyIndex: Int = 0,
        val selectedModelIndex: Int = 0,
        val endpoint: ConnectivityTester.Endpoint = ConnectivityTester.Endpoint.MODELS,
        val running: Boolean = false,
        val result: ConnectivityTester.Result? = null
    )

    private val _test = MutableStateFlow(TestState())
    val test = _test.asStateFlow()

    private var currentId: Long = -1

    fun load(id: Long) {
        if (currentId == id && _ui.value.data != null) return
        currentId = id
        viewModelScope.launch {
            aiConfigs.touch(id)
            combine(aiConfigs.observeFullById(id), groups.observeByScope(GroupScope.AI)) { w, allGroups ->
                // 分组名实时跟随分组重命名 / 删除（删除后返回 null）
                w to allGroups.firstOrNull { it.id == w?.entry?.groupId }?.name
            }.collect { (w, groupName) ->
                _ui.update { it.copy(data = w, groupName = groupName) }
                _test.update { s ->
                    val keyCount = w?.keys?.size ?: 0
                    val keyModels = w?.keys?.getOrNull(s.selectedKeyIndex)?.models?.size ?: 0
                    s.copy(
                        selectedKeyIndex = if (keyCount > 0) s.selectedKeyIndex.coerceIn(0, keyCount - 1) else 0,
                        // Key 无模型时区间为空，直接归零（coerceIn 空区间会抛异常）
                        selectedModelIndex = if (keyModels > 0) s.selectedModelIndex.coerceIn(0, keyModels - 1) else 0
                    )
                }
            }
        }
    }

    /**
     * 打开测试对话框：按当前配置的 BaseURL / 首个模型自动推断协议，预选对应端点。
     * 预选仍然是「不耗额优先」：OpenAI → /v1/models，Gemini → /v1beta/models，
     * Anthropic 没有免额列表端点，只能落到 /v1/messages。
     */
    fun showTestDialog() {
        val d = _ui.value.data
        val firstModel = d?.keys?.firstOrNull()?.models?.firstOrNull()
        val initialEndpoint = when (
            AiSnippetGenerator.detectProtocol(d?.entry?.baseUrl.orEmpty(), firstModel)
        ) {
            AiProtocol.ANTHROPIC -> ConnectivityTester.Endpoint.ANTHROPIC_MESSAGES
            AiProtocol.GEMINI -> ConnectivityTester.Endpoint.GEMINI_MODELS
            AiProtocol.OPENAI -> ConnectivityTester.Endpoint.MODELS
        }
        _test.value = TestState(visible = true, endpoint = initialEndpoint)
    }

    fun hideTestDialog() {
        if (!_test.value.running) _test.value = TestState(visible = false)
    }

    /**
     * 切换 Key：同时把模型下标归零并清空上次结果。
     * 不同 Key 捆绑的模型数量不同，沿用旧下标会越界（按钮点不动、界面像卡死），
     * 旧结果也不应误导为当前 Key 的测试结论。
     */
    fun selectKey(index: Int) = _test.update {
        it.copy(selectedKeyIndex = index, selectedModelIndex = 0, result = null)
    }

    fun selectModel(index: Int) = _test.update { it.copy(selectedModelIndex = index) }
    fun selectEndpoint(endpoint: ConnectivityTester.Endpoint) =
        _test.update { it.copy(endpoint = endpoint, result = null) }

    fun startTest() {
        val d = _ui.value.data ?: return
        val s = _test.value
        if (s.running) return
        val key = d.keys.getOrNull(s.selectedKeyIndex) ?: return
        // 列表类端点（/v1/models、/v1beta/models）不需要模型 ID：0 模型 Key 也能直接测连通性
        val model = if (!s.endpoint.requiresModel) {
            key.models.getOrNull(s.selectedModelIndex).orEmpty()
        } else {
            // chat / responses / messages / generateContent 必须带模型，没选中时不发请求
            key.models.getOrNull(s.selectedModelIndex) ?: return
        }
        _test.update { it.copy(running = true, result = null) }
        viewModelScope.launch {
            val result = ConnectivityTester.run(d.entry.baseUrl, key.apiKey, model, s.endpoint)
            _test.update { it.copy(running = false, result = result) }
            val status = when (result) {
                is ConnectivityTester.Result.Success -> "OK(${result.latencyMs}ms)"
                is ConnectivityTester.Result.Failure ->
                    result.code?.let { "HTTP_$it" } ?: "NETWORK_ERROR"
            }
            aiConfigs.recordTest(currentId, status)
        }
    }

    fun copy(label: String, value: String) {
        copyToClipboard(app, label, value)
        viewModelScope.launch { aiConfigs.touch(currentId) }
    }

    fun togglePin() {
        val d = _ui.value.data ?: return
        viewModelScope.launch { aiConfigs.setPinned(d.entry.id, !d.entry.pinned) }
    }

    fun delete() {
        viewModelScope.launch {
            aiConfigs.delete(currentId)
            _ui.update { it.copy(deleted = true) }
        }
    }

    companion object {
        fun factory(vault: VaultSession) = viewModelFactory {
            initializer {
                AiConfigDetailViewModel(
                    app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    aiConfigs = vault.aiConfigs,
                    groups = vault.groups
                )
            }
        }
    }
}
