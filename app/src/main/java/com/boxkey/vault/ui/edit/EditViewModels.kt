package com.boxkey.vault.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.boxkey.vault.data.AccountRepository
import com.boxkey.vault.data.AiConfigRepository
import com.boxkey.vault.data.AiKeyInput
import com.boxkey.vault.data.CustomFieldInput
import com.boxkey.vault.data.GroupRepository
import com.boxkey.vault.data.TagRepository
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.ai.AiSnippetGenerator
import com.boxkey.vault.ai.ConnectivityTester
import com.boxkey.vault.data.db.AiConfigEntry
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.VaultGroup
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 账号编辑的可复用动态行（ADR-005 v2 / v10）。
 *
 * [sensitive] 为 true 时，编辑页的值输入框按密码语义处理（Password 键盘 + 默认遮挡），
 * 详情页也会默认遮蔽该字段，复制时按敏感内容写入剪贴板。
 */
data class RowItem(
    val name: String = "",
    val value: String = "",
    val sensitive: Boolean = false
)

class AccountEditViewModel(
    private val accounts: AccountRepository,
    tags: TagRepository,
    private val groups: GroupRepository
) : ViewModel() {

    data class Ui(
        val id: Long? = null,
        val title: String = "",
        val username: String = "",
        val password: String = "",
        val email: String = "",
        val phone: String = "",
        val website: String = "",
        val notes: String = "",
        val fields: List<RowItem> = emptyList(),
        val tags: Set<String> = emptySet(),
        val allTags: List<String> = emptyList(),
        val groupId: Long? = null,
        val allGroups: List<VaultGroup> = emptyList(),
        val loaded: Boolean = false,
        val titleError: Boolean = false,
        val fieldError: Boolean = false,
        val saved: Boolean = false,
        /** 是否存在未保存的用户改动（由 ViewModel 在每次状态变更后重算）。 */
        val hasUnsavedChanges: Boolean = false
    )

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    /** 可编辑字段快照：只用于「是否有未保存改动」判定，不参与业务逻辑。 */
    private data class Snapshot(
        val title: String,
        val username: String,
        val password: String,
        val email: String,
        val phone: String,
        val website: String,
        val notes: String,
        val fields: List<RowItem>,
        val tags: Set<String>,
        val groupId: Long?
    )

    private fun Ui.snapshot() = Snapshot(
        title = title,
        username = username,
        password = password,
        email = email,
        phone = phone,
        website = website,
        notes = notes,
        fields = fields,
        tags = tags,
        groupId = groupId
    )

    /** 基线：新建时为空表单，编辑时为载入的既有数据。 */
    private var initialSnapshot = Ui().snapshot()

    /**
     * 唯一的落库入口：写入后立刻重算 [Ui.hasUnsavedChanges]，
     * 任何 setter / 动态行 / 标签 / 分组变更都不会漏算。
     */
    private fun MutableStateFlow<Ui>.update(block: (Ui) -> Ui) {
        while (true) {
            val cur = value
            val next = block(cur).let { it.copy(hasUnsavedChanges = it.snapshot() != initialSnapshot) }
            if (compareAndSet(cur, next)) return
        }
    }

    /** 载入既有数据 / 新建初始化完成后记录基线：此刻不算「未保存改动」。 */
    private fun markClean() {
        initialSnapshot = _ui.value.snapshot()
        _ui.update { it.copy(hasUnsavedChanges = false) }
    }

    init {
        viewModelScope.launch {
            tags.observeAll().collect { list ->
                _ui.update { it.copy(allTags = list.map { t -> t.name }) }
            }
        }
        viewModelScope.launch {
            // 账号域分组：只展示 ACCOUNT 作用域的分组，避免与 AI / 提示词域互相污染
            groups.observeByScope(GroupScope.ACCOUNT).collect { list ->
                _ui.update { it.copy(allGroups = list) }
            }
        }
    }

    fun load(id: Long?) {
        if (id == null || _ui.value.loaded) return
        viewModelScope.launch {
            val w = accounts.observeFullById(id).first()
            _ui.update {
                if (w == null) it.copy(loaded = true)
                else it.copy(
                    id = id,
                    title = w.entry.title,
                    username = w.entry.username,
                    password = w.entry.password,
                    email = w.entry.email.orEmpty(),
                    phone = w.entry.phone.orEmpty(),
                    website = w.entry.websiteUrl.orEmpty(),
                    notes = w.entry.notes.orEmpty(),
                    fields = w.customFields.map { f -> RowItem(f.name, f.value, f.sensitive) },
                    tags = w.tags.map { t -> t.name }.toSet(),
                    groupId = w.entry.groupId,
                    loaded = true
                )
            }
            // 既有数据载入完成即为基线，随后的编辑才算未保存改动
            markClean()
        }
    }

    fun setGroupId(id: Long?) = _ui.update { it.copy(groupId = id) }

    /** 新建分组并自动选中；名称为空或失败时保持原选择。 */
    fun createGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val newId = groups.create(GroupScope.ACCOUNT, trimmed)
            if (newId != null) _ui.update { it.copy(groupId = newId) }
        }
    }

    fun setTitle(v: String) = _ui.update { it.copy(title = v, titleError = false) }
    fun setUsername(v: String) = _ui.update { it.copy(username = v) }
    fun setPassword(v: String) = _ui.update { it.copy(password = v) }
    fun setEmail(v: String) = _ui.update { it.copy(email = v) }
    fun setPhone(v: String) = _ui.update { it.copy(phone = v) }
    fun setWebsite(v: String) = _ui.update { it.copy(website = v) }
    fun setNotes(v: String) = _ui.update { it.copy(notes = v) }

    fun addField() = _ui.update { it.copy(fields = it.fields + RowItem(), fieldError = false) }
    fun removeField(index: Int) = _ui.update { it.copy(fields = it.fields.filterIndexed { i, _ -> i != index }) }
    fun updateField(index: Int, row: RowItem) = _ui.update {
        it.copy(fields = it.fields.mapIndexed { i, r -> if (i == index) row else r }, fieldError = false)
    }

    fun toggleTag(name: String) = _ui.update {
        it.copy(tags = it.tags.toMutableSet().apply { if (!add(name)) remove(name) })
    }

    fun addTag(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        _ui.update { it.copy(tags = it.tags + n, allTags = (it.allTags + n).distinct()) }
    }

    fun save() {
        val s = _ui.value
        if (s.title.isBlank()) {
            _ui.update { it.copy(titleError = true) }
            return
        }
        // 自定义字段不允许半空行（名称或值只填了一半）
        if (s.fields.any { (it.name.isBlank()) != (it.value.isBlank()) }) {
            _ui.update { it.copy(fieldError = true) }
            return
        }
        viewModelScope.launch {
            accounts.saveWithFields(
                AccountEntry(
                    id = s.id ?: 0L,
                    title = s.title.trim(),
                    username = s.username,
                    password = s.password,
                    email = s.email.trim().ifEmpty { null },
                    phone = s.phone.trim().ifEmpty { null },
                    websiteUrl = s.website.trim().ifEmpty { null },
                    notes = s.notes.ifBlank { null },
                    groupId = s.groupId
                ),
                s.fields.map { CustomFieldInput(it.name, it.value, it.sensitive) },
                s.tags.toList()
            )
            _ui.update { it.copy(saved = true) }
        }
    }

    companion object {
        fun factory(vault: VaultSession) = viewModelFactory {
            initializer { AccountEditViewModel(vault.accounts, vault.tags, vault.groups) }
        }
    }
}

class AiConfigEditViewModel(
    private val aiConfigs: AiConfigRepository,
    tags: TagRepository,
    private val groups: GroupRepository
) : ViewModel() {

    /** Key 行：用途 + Key 值 + 捆绑模型（ADR-005 v3）。 */
    data class KeyRow(
        val name: String = "",
        val apiKey: String = "",
        val models: List<String> = emptyList()
    )

    data class Ui(
        val id: Long? = null,
        val title: String = "",
        val baseUrl: String = "",
        val keys: List<KeyRow> = listOf(KeyRow()),
        val notes: String = "",
        val tags: Set<String> = emptySet(),
        val allTags: List<String> = emptyList(),
        val groupId: Long? = null,
        val allGroups: List<VaultGroup> = emptyList(),
        val loaded: Boolean = false,
        val titleError: Boolean = false,
        val baseUrlError: Boolean = false,
        val keysError: Boolean = false,
        val saved: Boolean = false,
        /** 正在为第几个 Key 拉取模型（-1 无）。 */
        val fetchingKeyIndex: Int = -1,
        val fetchMessage: String? = null,
        /** 是否存在未保存的用户改动（由 ViewModel 在每次状态变更后重算）。 */
        val hasUnsavedChanges: Boolean = false
    )

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    /** 可编辑字段快照：只用于「是否有未保存改动」判定，不参与业务逻辑。 */
    private data class Snapshot(
        val title: String,
        val baseUrl: String,
        val keys: List<KeyRow>,
        val notes: String,
        val tags: Set<String>,
        val groupId: Long?
    )

    private fun Ui.snapshot() = Snapshot(
        title = title,
        baseUrl = baseUrl,
        keys = keys,
        notes = notes,
        tags = tags,
        groupId = groupId
    )

    /** 基线：新建时为空表单，编辑时为载入的既有数据。 */
    private var initialSnapshot = Ui().snapshot()

    private fun MutableStateFlow<Ui>.update(block: (Ui) -> Ui) {
        while (true) {
            val cur = value
            val next = block(cur).let { it.copy(hasUnsavedChanges = it.snapshot() != initialSnapshot) }
            if (compareAndSet(cur, next)) return
        }
    }

    /** 载入既有数据 / 新建初始化完成后记录基线：此刻不算「未保存改动」。 */
    private fun markClean() {
        initialSnapshot = _ui.value.snapshot()
        _ui.update { it.copy(hasUnsavedChanges = false) }
    }

    init {
        viewModelScope.launch {
            tags.observeAll().collect { list ->
                _ui.update { it.copy(allTags = list.map { t -> t.name }) }
            }
        }
        viewModelScope.launch {
            // AI 配置域分组：与账号域完全隔离
            groups.observeByScope(GroupScope.AI).collect { list ->
                _ui.update { it.copy(allGroups = list) }
            }
        }
    }

    fun load(id: Long?) {
        if (id == null || _ui.value.loaded) return
        viewModelScope.launch {
            val w = aiConfigs.observeFullById(id).first()
            _ui.update {
                if (w == null) it.copy(loaded = true)
                else it.copy(
                    id = id,
                    title = w.entry.title,
                    baseUrl = w.entry.baseUrl,
                    keys = w.keys.map { k -> KeyRow(k.name, k.apiKey, k.models) },
                    notes = w.entry.notes.orEmpty(),
                    tags = w.tags.map { t -> t.name }.toSet(),
                    groupId = w.entry.groupId,
                    loaded = true
                )
            }
            // 既有数据载入完成即为基线，随后的编辑才算未保存改动
            markClean()
        }
    }

    fun setGroupId(id: Long?) = _ui.update { it.copy(groupId = id) }

    /** 新建分组并自动选中；名称为空或失败时保持原选择。 */
    fun createGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val newId = groups.create(GroupScope.AI, trimmed)
            if (newId != null) _ui.update { it.copy(groupId = newId) }
        }
    }

    fun setTitle(v: String) = _ui.update { it.copy(title = v, titleError = false) }
    fun setBaseUrl(v: String) = _ui.update { it.copy(baseUrl = v, baseUrlError = false) }
    fun setNotes(v: String) = _ui.update { it.copy(notes = v) }

    fun addKey() = _ui.update { it.copy(keys = it.keys + KeyRow(), keysError = false) }
    fun removeKey(index: Int) = _ui.update { it.copy(keys = it.keys.filterIndexed { i, _ -> i != index }) }
    fun updateKey(index: Int, row: KeyRow) = _ui.update {
        it.copy(keys = it.keys.mapIndexed { i, r -> if (i == index) row else r }, keysError = false)
    }

    fun addKeyModel(keyIndex: Int) = _ui.update { st ->
        st.copy(keys = st.keys.mapIndexed { i, r ->
            if (i == keyIndex) r.copy(models = r.models + "") else r
        })
    }

    fun removeKeyModel(keyIndex: Int, modelIndex: Int) = _ui.update { st ->
        st.copy(keys = st.keys.mapIndexed { i, r ->
            if (i == keyIndex) r.copy(models = r.models.filterIndexed { j, _ -> j != modelIndex }) else r
        })
    }

    fun updateKeyModel(keyIndex: Int, modelIndex: Int, v: String) = _ui.update { st ->
        st.copy(keys = st.keys.mapIndexed { i, r ->
            if (i == keyIndex) r.copy(models = r.models.mapIndexed { j, m -> if (j == modelIndex) v else m }) else r
        })
    }

    /** 「从 /models 获取」：用该 Key 请求 /v1/models，合并去重（手动添加的不丢失）。 */
    fun fetchModelsForKey(keyIndex: Int) {
        val st = _ui.value
        val key = st.keys.getOrNull(keyIndex) ?: return
        if (st.fetchingKeyIndex != -1) return
        if (key.apiKey.isBlank()) {
            _ui.update { it.copy(fetchMessage = "请先填写该 Key 的值") }
            return
        }
        if (st.baseUrl.isBlank()) {
            _ui.update { it.copy(fetchMessage = "请先填写 BaseURL") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(fetchingKeyIndex = keyIndex, fetchMessage = null) }
            val protocol = AiSnippetGenerator.detectProtocol(
                st.baseUrl,
                key.models.firstOrNull { it.isNotBlank() }
            )
            when (val r = ConnectivityTester.fetchModels(st.baseUrl, key.apiKey, protocol)) {
                is ConnectivityTester.FetchResult.Ok -> {
                    _ui.update { cur ->
                        val merged = (cur.keys.getOrNull(keyIndex)?.models ?: emptyList())
                            .map { it.trim() }.filter { it.isNotEmpty() }
                            .let { existing -> existing + r.models.filter { it !in existing } }
                        cur.copy(
                            fetchingKeyIndex = -1,
                            fetchMessage = "已获取 ${r.models.size} 个模型（合并后 ${merged.size} 个）",
                            keys = cur.keys.mapIndexed { i, row ->
                                if (i == keyIndex) row.copy(models = merged) else row
                            }
                        )
                    }
                }

                is ConnectivityTester.FetchResult.Fail -> {
                    _ui.update { cur ->
                        cur.copy(
                            fetchingKeyIndex = -1,
                            fetchMessage = "获取失败：${r.code?.let { "HTTP $it · " } ?: ""}${r.reason}"
                        )
                    }
                }
            }
        }
    }

    fun clearFetchMessage() = _ui.update { it.copy(fetchMessage = null) }

    fun toggleTag(name: String) = _ui.update {
        it.copy(tags = it.tags.toMutableSet().apply { if (!add(name)) remove(name) })
    }

    fun addTag(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        _ui.update { it.copy(tags = it.tags + n, allTags = (it.allTags + n).distinct()) }
    }

    fun save() {
        val s = _ui.value
        if (s.title.isBlank()) {
            _ui.update { it.copy(titleError = true) }
            return
        }
        if (s.baseUrl.isBlank()) {
            _ui.update { it.copy(baseUrlError = true) }
            return
        }
        val keys = s.keys
        // 半空行（name 或 key 只填一半）不允许
        if (keys.any { (it.name.isBlank()) != (it.apiKey.isBlank()) }) {
            _ui.update { it.copy(keysError = true) }
            return
        }
        if (keys.none { it.apiKey.isNotBlank() }) {
            _ui.update { it.copy(keysError = true) }
            return
        }
        viewModelScope.launch {
            aiConfigs.save(
                AiConfigEntry(
                    id = s.id ?: 0L,
                    title = s.title.trim(),
                    baseUrl = s.baseUrl.trim().trimEnd('/'),
                    notes = s.notes.ifBlank { null },
                    groupId = s.groupId
                ),
                keys.map { AiKeyInput(it.name, it.apiKey, it.models) },
                s.tags.toList()
            )
            _ui.update { it.copy(saved = true) }
        }
    }

    companion object {
        fun factory(vault: VaultSession) = viewModelFactory {
            initializer { AiConfigEditViewModel(vault.aiConfigs, vault.tags, vault.groups) }
        }
    }
}
