package com.boxkey.vault.data

import androidx.room.withTransaction
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AccountFull
import com.boxkey.vault.data.db.AccountTagRef
import com.boxkey.vault.data.db.AccountWithTags
import com.boxkey.vault.data.db.AiConfigEntry
import com.boxkey.vault.data.db.AiConfigFull
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.AiKey
import com.boxkey.vault.data.db.AiTagRef
import com.boxkey.vault.data.db.BackupConfig
import com.boxkey.vault.data.db.BoxKeyDatabase
import com.boxkey.vault.data.db.CustomField
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.PasswordHistory
import com.boxkey.vault.data.db.PromptEntry
import com.boxkey.vault.data.db.PromptField
import com.boxkey.vault.data.db.PromptFull
import com.boxkey.vault.data.db.PromptImage
import com.boxkey.vault.data.db.PromptItem
import com.boxkey.vault.data.db.PromptSummary
import com.boxkey.vault.data.db.PromptTagRef
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.data.db.Tag
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.data.db.VaultGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** 分组筛选常量：ALL=不筛选，UNGROUPED=仅未分组，>0=指定分组 ID。 */
object GroupFilter {
    const val ALL: Long = -1L
    const val UNGROUPED: Long = 0L
}

/** 按 [GroupFilter] 规则过滤列表流（仓库层统一实现，UI 只传 groupId）。 */
private fun <T> Flow<List<T>>.filterByGroup(
    groupFilter: Long,
    groupIdOf: (T) -> Long?
): Flow<List<T>> = when (groupFilter) {
    GroupFilter.ALL -> this
    GroupFilter.UNGROUPED -> map { list -> list.filter { groupIdOf(it) == null } }
    else -> map { list -> list.filter { groupIdOf(it) == groupFilter } }
}

/**
 * 转义 SQL `LIKE` 的通配符（v8）：`\` → `\\`、`%` → `\%`、`_` → `\_`。
 * 与 DAO 里统一加的 `ESCAPE '\'` 配合，用户搜 `%` / `_` 时按字面量匹配而不是全部命中。
 */
private fun escapeLike(raw: String): String = raw.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

/** 账号编辑页提交的自定义字段输入（v10）：值 + 是否敏感。 */
data class CustomFieldInput(val name: String, val value: String, val sensitive: Boolean = false)

/** 账号条目仓库：CRUD + 标签/自定义字段（ADR-005 v2）。 */
class AccountRepository(private val db: BoxKeyDatabase) {

    private val dao = db.accountDao()
    private val fieldDao = db.customFieldDao()
    private val tagDao = db.tagDao()
    private val historyDao = db.passwordHistoryDao()

    companion object {
        /** 每个账号最多保留的历史密码条数（v10）。 */
        const val MAX_PASSWORD_HISTORY = 10
    }

    /**
     * 列表流。[groupFilter] 默认 [GroupFilter.ALL]，老调用 `observeAll("", null)` 行为不变。
     */
    fun observeAll(
        query: String,
        tag: String?,
        groupFilter: Long = GroupFilter.ALL
    ): Flow<List<AccountWithTags>> {
        val base = if (tag.isNullOrBlank()) dao.observeAll(escapeLike(query))
        else dao.observeAllByTag(tag.trim(), escapeLike(query))
        return base.filterByGroup(groupFilter) { it.entry.groupId }
    }

    fun observeFullById(id: Long): Flow<AccountFull?> = dao.observeFullById(id)

    suspend fun getEntry(id: Long): AccountEntry? = dao.getById(id)

    /**
     * 保存条目 + 标签 + 自定义字段。自定义字段与标签联接在事务内全删重插；
     * 编辑时保留原 createdAt/pinned/lastUsedAt。
     *
     * v10：密码变化时把旧密码写入 `password_history` 并裁剪到 [MAX_PASSWORD_HISTORY]；
     * 自定义字段保留 `sensitive` 标记。
     */
    suspend fun saveWithFields(
        entry: AccountEntry,
        customFields: List<CustomFieldInput>,
        tags: List<String>
    ): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val existing = if (entry.id != 0L) dao.getById(entry.id) else null
        // AccountDao.upsert 使用 INSERT OR REPLACE，会触发 password_history 的 FK CASCADE；
        // 先缓存既有历史，待 upsert 后恢复，避免每次编辑都清空历史。
        val previousHistory = existing?.let { historyDao.allOf(it.id) } ?: emptyList()
        val merged = existing?.let {
            entry.copy(createdAt = it.createdAt, pinned = it.pinned, lastUsedAt = it.lastUsedAt)
        } ?: entry.copy(createdAt = now)
        val id = dao.upsert(merged.copy(updatedAt = now))

        if (previousHistory.isNotEmpty()) {
            // 级联已删除时此句为空操作；未级联时先清掉再按原 id 重建，避免主键冲突。
            historyDao.deleteForAccount(id)
            historyDao.insertAll(previousHistory.map { it.copy(accountId = id) })
        }

        // 历史密码：只在已有密码确实被改掉时记录上一版，并只保留最近 N 条。
        if (existing != null && existing.password.isNotEmpty() && existing.password != entry.password) {
            historyDao.insert(
                PasswordHistory(
                    accountId = id,
                    password = existing.password,
                    changedAt = now
                )
            )
            historyDao.trimExcess(id, MAX_PASSWORD_HISTORY)
        }

        val names = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val refs = names.map { name ->
            tagDao.insert(Tag(name = name))
            AccountTagRef(id, tagDao.getByName(name)!!.id)
        }
        dao.clearRefs(id)
        dao.addRefs(refs)

        fieldDao.deleteForAccount(id)
        val fields = customFields
            .map { it.copy(name = it.name.trim()) }
            .filter { it.name.isNotEmpty() && it.value.isNotEmpty() }
        if (fields.isNotEmpty()) {
            fieldDao.insertAll(
                fields.map {
                    CustomField(
                        accountId = id,
                        name = it.name,
                        value = it.value,
                        sensitive = it.sensitive
                    )
                }
            )
        }
        // 保存后清理不再被任何条目引用的孤儿标签（v8）
        tagDao.deleteUnused()
        id
    }

    /**
     * 兼容旧调用方的保存入口：自定义字段不带敏感标记（语义等同 v9 行为）。
     */
    suspend fun save(
        entry: AccountEntry,
        customFields: List<Pair<String, String>>,
        tags: List<String>
    ): Long = saveWithFields(
        entry = entry,
        customFields = customFields.map { CustomFieldInput(it.first, it.second, false) },
        tags = tags
    )

    /** 删除单条历史密码（v10）。 */
    suspend fun deletePasswordHistory(historyId: Long) = historyDao.delete(historyId)

    /** 清空某账号的全部历史密码（v10）。 */
    suspend fun clearPasswordHistory(accountId: Long) = historyDao.deleteForAccount(accountId)

    /**
     * 删除（v9）：改为**软删除**进回收站——只写 `deletedAt`，
     * 标签引用 / 自定义字段 / 主行全部保留，恢复后 100% 无损。
     * 物理删除由 [TrashRepository] 的彻底删除 / 清空回收站 / 过期清除完成。
     */
    suspend fun delete(id: Long) = dao.softDelete(id, System.currentTimeMillis())

    /** 批量软删除账号（单一事务内按 500 条分片，避免超出 SQLite 绑定变量上限）。 */
    suspend fun deleteByIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            val now = System.currentTimeMillis()
            ids.toList().chunked(500).forEach { chunk -> dao.softDeleteByIds(chunk, now) }
        }
    }

    /** 从回收站恢复单条账号。 */
    suspend fun restore(id: Long) = dao.restore(id)

    /** 从回收站批量恢复账号（单一事务内按 500 条分片）。 */
    suspend fun restoreByIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            ids.toList().chunked(500).forEach { chunk -> dao.restoreByIds(chunk) }
        }
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = dao.setPinned(id, pinned)

    suspend fun touch(id: Long) = dao.touch(id, System.currentTimeMillis())

    /** 批量改分组（v7）：空集合直接返回；groupId = null 表示移出分组。 */
    suspend fun setGroupForIds(ids: Collection<Long>, groupId: Long?) {
        if (ids.isEmpty()) return
        dao.setGroupForIds(ids.toList(), groupId, System.currentTimeMillis())
    }
}

/** 编辑页提交的 Key 输入：用途 + Key 值 + 捆绑模型（ADR-005 v3）。 */
data class AiKeyInput(val name: String, val apiKey: String, val models: List<String> = emptyList())

/** AI 配置仓库：CRUD + 多 Key（各自捆绑模型）+ 标签（ADR-005 v3）。 */
class AiConfigRepository(private val db: BoxKeyDatabase) {

    private val dao = db.aiConfigDao()
    private val keyDao = db.aiKeyDao()
    private val tagDao = db.tagDao()

    /**
     * 列表流。[groupFilter] 默认 [GroupFilter.ALL]，老调用 `observeAll("", null)` 行为不变。
     */
    fun observeAll(
        query: String,
        tag: String?,
        groupFilter: Long = GroupFilter.ALL
    ): Flow<List<AiConfigWithTags>> {
        val base = if (tag.isNullOrBlank()) dao.observeAll(escapeLike(query))
        else dao.observeAllByTag(tag.trim(), escapeLike(query))
        return base.filterByGroup(groupFilter) { it.entry.groupId }
    }

    fun observeFullById(id: Long): Flow<AiConfigFull?> = dao.observeFullById(id)

    suspend fun getEntry(id: Long): AiConfigEntry? = dao.getById(id)

    /**
     * 保存配置 + Keys + 模型 + 标签。Keys 全删重插；编辑时保留
     * createdAt/pinned/lastUsedAt/lastTest* 。
     */
    suspend fun save(
        entry: AiConfigEntry,
        keys: List<AiKeyInput>,
        tags: List<String>
    ): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val existing = if (entry.id != 0L) dao.getById(entry.id) else null
        val merged = existing?.let {
            entry.copy(
                createdAt = it.createdAt,
                pinned = it.pinned,
                lastUsedAt = it.lastUsedAt,
                lastTestedAt = it.lastTestedAt,
                lastTestStatus = it.lastTestStatus
            )
        } ?: entry.copy(createdAt = now)
        val id = dao.upsert(merged.copy(updatedAt = now))

        val names = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val refs = names.map { name ->
            tagDao.insert(Tag(name = name))
            AiTagRef(id, tagDao.getByName(name)!!.id)
        }
        dao.clearRefs(id)
        dao.addRefs(refs)

        keyDao.deleteForConfig(id)
        val validKeys = keys
            .map { AiKeyInput(it.name.trim(), it.apiKey.trim(), it.models.map { m -> m.trim() }.filter { m -> m.isNotEmpty() }) }
            .filter { it.apiKey.isNotEmpty() }
        if (validKeys.isNotEmpty()) {
            keyDao.insertAll(validKeys.map {
                AiKey(aiConfigId = id, name = it.name.ifBlank { "默认" }, apiKey = it.apiKey, models = it.models)
            })
        }
        // 保存后清理不再被任何条目引用的孤儿标签（v8）
        tagDao.deleteUnused()
        id
    }

    /**
     * 删除（v9）：改为**软删除**进回收站——只写 `deletedAt`，
     * 标签引用 / API Keys / 主行全部保留，恢复后 100% 无损。
     */
    suspend fun delete(id: Long) = dao.softDelete(id, System.currentTimeMillis())

    /** 批量软删除 AI 配置（单一事务内按 500 条分片）。 */
    suspend fun deleteByIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            val now = System.currentTimeMillis()
            ids.toList().chunked(500).forEach { chunk -> dao.softDeleteByIds(chunk, now) }
        }
    }

    /** 从回收站恢复单条配置。 */
    suspend fun restore(id: Long) = dao.restore(id)

    /** 从回收站批量恢复配置（单一事务内按 500 条分片）。 */
    suspend fun restoreByIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            ids.toList().chunked(500).forEach { chunk -> dao.restoreByIds(chunk) }
        }
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = dao.setPinned(id, pinned)

    suspend fun touch(id: Long) = dao.touch(id, System.currentTimeMillis())

    /** 批量改分组（v7）：空集合直接返回；groupId = null 表示移出分组。 */
    suspend fun setGroupForIds(ids: Collection<Long>, groupId: Long?) {
        if (ids.isEmpty()) return
        dao.setGroupForIds(ids.toList(), groupId, System.currentTimeMillis())
    }

    suspend fun recordTest(id: Long, status: String) =
        dao.recordTest(id, System.currentTimeMillis(), status)

    fun observeTags(): Flow<List<Tag>> = tagDao.observeAll()
    suspend fun allTags(): List<Tag> = tagDao.getAll()
}

/** 标签仓库：独立管理（重命名/删除时清理无引用标签）。 */
class TagRepository(private val db: BoxKeyDatabase) {
    private val tagDao = db.tagDao()

    fun observeAll(): Flow<List<Tag>> = tagDao.observeAll()

    /**
     * 重命名（v8）：trim 后为空返回 false；已有**其他**同名标签返回 false（防唯一索引崩溃）；
     * 标签不存在返回 false；否则更新并返回 true。
     */
    suspend fun rename(id: Long, newName: String): Boolean = db.withTransaction {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return@withTransaction false
        val tag = tagDao.getById(id) ?: return@withTransaction false
        val clash = tagDao.getByName(trimmed)
        if (clash != null && clash.id != id) return@withTransaction false
        tagDao.update(tag.copy(name = trimmed))
        true
    }

    /** 删除标签（v8）：同一事务内先清掉三张联接表的引用，再删标签本身。 */
    suspend fun deleteTag(id: Long) = db.withTransaction {
        tagDao.deleteAccountRefs(id)
        tagDao.deleteAiRefs(id)
        tagDao.deletePromptRefs(id)
        tagDao.delete(id)
    }

    suspend fun deleteIfUnused(id: Long) {
        if (tagDao.accountRefCount(id) == 0 && tagDao.aiRefCount(id) == 0 && tagDao.promptRefCount(id) == 0) {
            tagDao.delete(id)
        }
    }
}


/** 提示词仓库：三型 CRUD + 标签 + 图片（ADR-007）。 */
class PromptRepository(private val db: BoxKeyDatabase) {

    private val dao = db.promptDao()
    private val tagDao = db.tagDao()

    /**
     * 列表流。[groupFilter] 默认 [GroupFilter.ALL]，老调用 `observeAll("", null)` 行为不变。
     */
    fun observeAll(
        query: String,
        tag: String?,
        groupFilter: Long = GroupFilter.ALL
    ): Flow<List<PromptFull>> {
        val base = if (tag.isNullOrBlank()) dao.observeAll(escapeLike(query))
        else dao.observeAllByTag(tag.trim(), escapeLike(query))
        return base.filterByGroup(groupFilter) { it.entry.groupId }
    }

    /**
     * 轻量列表流（v8，首页用）：不加载图片 BLOB，只带三个子表计数。
     * 逻辑与 [observeAll] 一致（标签筛选 + 分组筛选），只是换成投影查询。
     */
    fun observeSummaries(
        query: String,
        tag: String?,
        groupFilter: Long = GroupFilter.ALL
    ): Flow<List<PromptSummary>> {
        val base = if (tag.isNullOrBlank()) dao.observeSummaries(escapeLike(query))
        else dao.observeSummariesByTag(tag.trim(), escapeLike(query))
        return base.filterByGroup(groupFilter) { it.entry.groupId }
    }

    fun observeFullById(id: Long): Flow<PromptFull?> = dao.observeFullById(id)

    suspend fun getEntry(id: Long): PromptEntry? = dao.getById(id)

    data class PromptSave(
        val entry: PromptEntry,
        val items: List<Pair<String, String>>,   // 常规：名字→内容
        val fields: List<Pair<String, String>>,  // 自定义：字段名→值
        val images: List<ByteArray>?,            // 生图/自定义：图片 BLOB；null=不变更，空=清空，非空=替换
        val tags: List<String>
    )

    suspend fun save(save: PromptSave): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val e = save.entry
        val existing = if (e.id != 0L) dao.getById(e.id) else null
        val merged = existing?.let {
            e.copy(createdAt = it.createdAt, pinned = it.pinned, lastUsedAt = it.lastUsedAt)
        } ?: e.copy(createdAt = now)
        val id = dao.upsert(merged.copy(updatedAt = now))

        val names = save.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val refs = names.map { name ->
            tagDao.insert(Tag(name = name))
            PromptTagRef(id, tagDao.getByName(name)!!.id)
        }
        dao.clearRefs(id)
        dao.addRefs(refs)

        // 常规：items 全删重插（过滤半空行）
        dao.clearItems(id)
        val items = save.items
            .map { it.first.trim() to it.second }
            .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
        if (items.isNotEmpty()) {
            dao.insertItems(items.map { PromptItem(promptId = id, name = it.first, content = it.second) })
        }

        // 自定义：fields 全删重插
        dao.clearFields(id)
        val fields = save.fields
            .map { it.first.trim() to it.second }
            .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
        if (fields.isNotEmpty()) {
            dao.insertFields(fields.map { PromptField(promptId = id, name = it.first, value = it.second) })
        }

        // 图片：只在传入非空列表时全删重插（null 表示不变更，保留现有图）
        if (save.images != null) {
            dao.clearImagesFrom(id, 0)
            if (save.images.isNotEmpty()) {
                dao.insertImages(save.images.mapIndexed { i, bytes -> PromptImage(promptId = id, image = bytes, sort = i) })
            }
        }

        // 保存后清理不再被任何条目引用的孤儿标签（v8）
        tagDao.deleteUnused()
        id
    }

    /**
     * 删除（v9）：改为**软删除**进回收站——只写 `deletedAt`，
     * 标签引用 / items / fields / images / 主行全部保留，恢复后 100% 无损。
     */
    suspend fun delete(id: Long) = dao.softDelete(id, System.currentTimeMillis())

    /** 批量软删除提示词（单一事务内按 500 条分片）。 */
    suspend fun deleteByIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            val now = System.currentTimeMillis()
            ids.toList().chunked(500).forEach { chunk -> dao.softDeleteByIds(chunk, now) }
        }
    }

    /** 从回收站恢复单条提示词。 */
    suspend fun restore(id: Long) = dao.restore(id)

    /** 从回收站批量恢复提示词（单一事务内按 500 条分片）。 */
    suspend fun restoreByIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            ids.toList().chunked(500).forEach { chunk -> dao.restoreByIds(chunk) }
        }
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = dao.setPinned(id, pinned)

    suspend fun touch(id: Long) = dao.touch(id, System.currentTimeMillis())

    /** 批量改分组（v7）：空集合直接返回；groupId = null 表示移出分组。 */
    suspend fun setGroupForIds(ids: Collection<Long>, groupId: Long?) {
        if (ids.isEmpty()) return
        dao.setGroupForIds(ids.toList(), groupId, System.currentTimeMillis())
    }
}

/**
 * 分组仓库（v7，分域）：账号 / AI 配置 / 提示词 / 2FA 各自拥有一套完全独立的分组，
 * `(scope, name)` 唯一——不同域可以有同名分组且互不影响。
 *
 * 删除分组时把组内账号 / 配置 / 提示词 / TOTP 全部置为未分组，绝不级联删除用户数据。
 * 清理固定对四张表都执行：既覆盖分组自身所在域，也顺手清掉历史脏引用（幂等无害）。
 */
class GroupRepository(private val db: BoxKeyDatabase) {

    private val dao = db.groupDao()

    fun observeAll(): Flow<List<VaultGroup>> = dao.observeAll()

    /** 单域分组流：各页面只订阅自己域的分组。 */
    fun observeByScope(scope: GroupScope): Flow<List<VaultGroup>> = dao.observeByScope(scope.name)

    suspend fun getByScope(scope: GroupScope): List<VaultGroup> = dao.getByScope(scope.name)

    /**
     * 在某域新建分组：名称 trim 后为空返回 null；该域已存在同名分组直接返回既有 id；
     * 否则插入并返回新 id（唯一索引冲突时回读既有 id）。
     *
     * v8：sort 取该域当前最大值 + 1，让新分组顺排在末尾，而不是全部挤在 0 上。
     */
    suspend fun create(scope: GroupScope, name: String): Long? = db.withTransaction {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withTransaction null
        dao.getByScopeAndName(scope.name, trimmed)?.let { return@withTransaction it.id }
        val nextSort = (dao.maxSort(scope.name) ?: -1) + 1
        val id = dao.insert(
            VaultGroup(
                scope = scope.name,
                name = trimmed,
                sort = nextSort,
                createdAt = System.currentTimeMillis()
            )
        )
        if (id > 0L) id else dao.getByScopeAndName(scope.name, trimmed)?.id // IGNORE 冲突时回读
    }

    /**
     * 自定义拖拽排序（v8）：按列表下标写回 sort（0..n-1），同一事务内完成。
     * 只影响传入的分组，未传入的保持原 sort 不变。
     */
    suspend fun reorder(orderedIds: List<Long>) = db.withTransaction {
        orderedIds.forEachIndexed { idx, id -> dao.updateSort(id, idx) }
    }

    /**
     * 重命名：空名返回 false；**同域内**与其他分组重名返回 false（防唯一索引崩溃）；
     * 分组不存在返回 false；否则更新并返回 true。跨域同名允许。
     */
    suspend fun rename(id: Long, newName: String): Boolean = db.withTransaction {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return@withTransaction false
        val group = dao.getById(id) ?: return@withTransaction false
        val clash = dao.getByScopeAndName(group.scope, trimmed)
        if (clash != null && clash.id != id) return@withTransaction false
        dao.update(group.copy(name = trimmed))
        true
    }

    /** 删除分组：先把四类条目的 groupId 清空，再删分组（同一事务）。 */
    suspend fun delete(id: Long) = db.withTransaction {
        db.accountDao().clearGroup(id)
        db.aiConfigDao().clearGroup(id)
        db.promptDao().clearGroup(id)
        db.totpDao().clearGroup(id)
        dao.delete(id)
    }
}

/** TOTP 仓库（v6）：CRUD + 分组筛选 + 置顶/使用记录。 */
class TotpRepository(private val db: BoxKeyDatabase) {

    private val dao = db.totpDao()

    fun observeAll(query: String, groupFilter: Long = GroupFilter.ALL): Flow<List<TotpEntry>> =
        dao.observeAll(escapeLike(query)).filterByGroup(groupFilter) { it.groupId }

    fun observeById(id: Long): Flow<TotpEntry?> = dao.observeById(id)

    suspend fun getById(id: Long): TotpEntry? = dao.getById(id)

    /** 保存：编辑时保留 createdAt / pinned / lastUsedAt，刷新 updatedAt；groupId 原样保留。 */
    suspend fun save(entry: TotpEntry): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val existing = if (entry.id != 0L) dao.getById(entry.id) else null
        val merged = existing?.let {
            entry.copy(createdAt = it.createdAt, pinned = it.pinned, lastUsedAt = it.lastUsedAt)
        } ?: entry.copy(createdAt = now)
        dao.upsert(merged.copy(updatedAt = now))
    }

    /** 更新备用恢复码 JSON（v10）：只写该列，刷新 updatedAt。 */
    suspend fun updateRecoveryCodes(id: Long, recoveryCodesJson: String) =
        dao.updateRecoveryCodes(id, recoveryCodesJson, System.currentTimeMillis())

    /** 删除（v9）：改为**软删除**进回收站——只写 `deletedAt`，主行与全部字段保留，恢复即无损。 */
    suspend fun delete(id: Long) = dao.softDelete(id, System.currentTimeMillis())

    /** 批量软删除 TOTP（单一事务内按 500 条分片，避免超出 SQLite 绑定变量上限）。 */
    suspend fun deleteByIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            val now = System.currentTimeMillis()
            ids.toList().chunked(500).forEach { chunk -> dao.softDeleteByIds(chunk, now) }
        }
    }

    /** 从回收站恢复单条 TOTP。 */
    suspend fun restore(id: Long) = dao.restore(id)

    /** 从回收站批量恢复 TOTP（单一事务内按 500 条分片）。 */
    suspend fun restoreByIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            ids.toList().chunked(500).forEach { chunk -> dao.restoreByIds(chunk) }
        }
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = dao.setPinned(id, pinned)

    suspend fun touch(id: Long) = dao.touch(id, System.currentTimeMillis())

    /** 批量改分组（v7）：空集合直接返回；groupId = null 表示移出分组。 */
    suspend fun setGroupForIds(ids: Collection<Long>, groupId: Long?) {
        if (ids.isEmpty()) return
        dao.setGroupForIds(ids.toList(), groupId, System.currentTimeMillis())
    }
}

/**
 * 自动备份配置仓库（ADR-008）。单行表，读写全走这里。
 *
 * 约定：`lastSuccessAt` 只记录**本地备份成功**的时间，作为 7 天周期的基准；
 * 上传失败不改它，只写 `lastError`（配合设置页的「重试上传」，不自动重试、不重新加密）。
 */
class BackupConfigRepository(db: BoxKeyDatabase) {

    private val dao = db.backupConfigDao()

    suspend fun get(): BackupConfig = dao.get() ?: BackupConfig()

    /** 写回配置（开关 / 服务器地址 / 令牌）。 */
    suspend fun save(config: BackupConfig) = dao.put(config.copy(id = 1))

    suspend fun setAutoEnabled(enabled: Boolean) = save(get().copy(autoEnabled = enabled))

    suspend fun setServer(url: String?, token: String?) =
        save(get().copy(serverUrl = url?.trim()?.ifEmpty { null }, serverToken = token?.trim()?.ifEmpty { null }))

    suspend fun recordSuccess(at: Long, file: String) = dao.recordSuccess(at, file)

    suspend fun recordFailure(at: Long, error: String) = dao.recordFailure(at, error.take(500))

    /** 重试上传成功：清掉上次上传失败残留的 lastError（不动本地成功时间与文件名）。 */
    suspend fun recordUploadSuccess(at: Long) = dao.recordUploadSuccess(at)
}


/* ============ 回收站（v9） ============ */

/**
 * 回收站保留策略：软删除后保留 [RETENTION_DAYS] 天，到期由 [TrashRepository.purgeExpired] 彻底清除。
 *
 * 纯 JDK object（不含 `android.*`）：[TrashRepository]、UI 的剩余天数展示与纯 JVM 单测共用同一套
 * 边界计算，避免三处各写一遍时间算术后慢慢漂移。
 */
object TrashPolicy {
    const val RETENTION_DAYS: Int = 30
    const val DAY_MS: Long = 24L * 60L * 60L * 1000L
    const val RETENTION_MS: Long = RETENTION_DAYS * DAY_MS

    /** 截止时间戳：deletedAt <= cutoffMs 的条目已超过 30 天，应彻底清除。 */
    fun expireCutoff(nowMs: Long): Long = nowMs - RETENTION_MS

    /** 是否已过 30 天保留期。 */
    fun isExpired(deletedAt: Long, nowMs: Long): Boolean = deletedAt <= expireCutoff(nowMs)

    /** 距离自动彻底删除的剩余天数（1..30；已到期返回 0）。 */
    fun remainingDays(deletedAt: Long, nowMs: Long): Int {
        val leftMs = (deletedAt + RETENTION_MS) - nowMs
        if (leftMs <= 0L) return 0
        return ((leftMs + DAY_MS - 1L) / DAY_MS).toInt().coerceIn(1, RETENTION_DAYS)
    }
}

/** 回收站条目类型（四类独立回收，与 [GroupScope] 的分域一一对应）。 */
enum class TrashItemType(val label: String) {
    ACCOUNT("账号"),
    AI("AI 配置"),
    PROMPT("提示词"),
    TOTP("2FA")
}

/** 回收站列表项：跨四张表统一成同一行视图（`deletedAt` 非空）。 */
data class TrashItem(
    val type: TrashItemType,
    val id: Long,
    val title: String,
    val subtitle: String,
    val deletedAt: Long
)

/**
 * 回收站仓库（v9）：软删除条目的统一入口——列表 / 恢复 / 彻底删除 / 清空 / 过期清理。
 *
 * 设计要点：
 * - 列表只查主实体（**不碰提示词图片 BLOB**），四路 `observeTrashed()` 用 [combine] 合成一条流；
 * - 恢复 = 把 `deletedAt` 置回 NULL，标签与全部子表数据都还在，因此 100% 无损；
 * - 彻底删除才清标签联接行并物理删主行，之后统一回收孤儿标签（`tagDao.deleteUnused()`）；
 * - 过期清理按 [TrashPolicy.expireCutoff] 算截止时间，`deletedAt <= cutoff` 即满 30 天。
 */
class TrashRepository(private val db: BoxKeyDatabase) {

    /** 四类回收站条目的统一列表流，按删除时间倒序（最新删除的在最上面）。 */
    fun observeAll(): Flow<List<TrashItem>> = combine(
        db.accountDao().observeTrashed(),
        db.aiConfigDao().observeTrashed(),
        db.promptDao().observeTrashed(),
        db.totpDao().observeTrashed()
    ) { accounts, aiConfigs, prompts, totps ->
        val items = ArrayList<TrashItem>(accounts.size + aiConfigs.size + prompts.size + totps.size)
        accounts.forEach { e ->
            toTrashItem(TrashItemType.ACCOUNT, e.id, e.title, e.username.ifBlank { e.email.orEmpty() }, e.deletedAt)
                ?.let(items::add)
        }
        aiConfigs.forEach { e ->
            toTrashItem(TrashItemType.AI, e.id, e.title, e.baseUrl, e.deletedAt)?.let(items::add)
        }
        prompts.forEach { e ->
            val typeLabel = when (PromptType.from(e.type)) {
                PromptType.REGULAR -> "常规"
                PromptType.IMAGEGEN -> "生图"
                PromptType.CUSTOM -> "自定义"
            }
            val subtitle = e.notes?.takeIf { it.isNotBlank() } ?: typeLabel
            toTrashItem(TrashItemType.PROMPT, e.id, e.title, subtitle, e.deletedAt)?.let(items::add)
        }
        totps.forEach { e ->
            toTrashItem(TrashItemType.TOTP, e.id, e.issuer, e.account, e.deletedAt)?.let(items::add)
        }
        items.sortByDescending { it.deletedAt }
        items
    }

    /** 回收站条目总数（首页/设置页角标用）。 */
    fun observeCount(): Flow<Int> = observeAll().map { it.size }

    /** 从回收站恢复单条。 */
    suspend fun restore(type: TrashItemType, id: Long) = db.withTransaction {
        when (type) {
            TrashItemType.ACCOUNT -> db.accountDao().restore(id)
            TrashItemType.AI -> db.aiConfigDao().restore(id)
            TrashItemType.PROMPT -> db.promptDao().restore(id)
            TrashItemType.TOTP -> db.totpDao().restore(id)
        }
    }

    /** 批量恢复（单一事务内按 500 条分片）。 */
    suspend fun restoreIds(type: TrashItemType, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            ids.toList().chunked(500).forEach { chunk ->
                when (type) {
                    TrashItemType.ACCOUNT -> db.accountDao().restoreByIds(chunk)
                    TrashItemType.AI -> db.aiConfigDao().restoreByIds(chunk)
                    TrashItemType.PROMPT -> db.promptDao().restoreByIds(chunk)
                    TrashItemType.TOTP -> db.totpDao().restoreByIds(chunk)
                }
            }
        }
    }

    /** 恢复全部：四张表把 `deletedAt` 一次性清回 NULL。 */
    suspend fun restoreAll() = db.withTransaction {
        db.accountDao().restoreAllTrashed()
        db.aiConfigDao().restoreAllTrashed()
        db.promptDao().restoreAllTrashed()
        db.totpDao().restoreAllTrashed()
    }

    /** 彻底删除单条：先清标签联接行，再物理删主行（子表由 FK CASCADE 清理），最后回收孤儿标签。 */
    suspend fun hardDelete(type: TrashItemType, id: Long) = db.withTransaction {
        when (type) {
            TrashItemType.ACCOUNT -> {
                db.accountDao().clearRefs(id)
                db.accountDao().delete(id) // custom_fields 由 FK CASCADE 清理
            }
            TrashItemType.AI -> {
                db.aiConfigDao().clearRefs(id)
                db.aiConfigDao().delete(id) // ai_keys 由 FK CASCADE 清理
            }
            TrashItemType.PROMPT -> {
                db.promptDao().clearRefs(id)
                db.promptDao().delete(id) // items/fields/images 由 FK CASCADE 清理
            }
            TrashItemType.TOTP -> db.totpDao().delete(id)
        }
        db.tagDao().deleteUnused()
    }

    /** 清空回收站：先清三张联接表的软删除引用，再物理删四张表的软删除行，最后回收孤儿标签。 */
    suspend fun emptyTrash() = db.withTransaction {
        db.accountDao().clearRefsForTrashed()
        db.aiConfigDao().clearRefsForTrashed()
        db.promptDao().clearRefsForTrashed()
        db.accountDao().deleteAllTrashed()
        db.aiConfigDao().deleteAllTrashed()
        db.promptDao().deleteAllTrashed()
        db.totpDao().deleteAllTrashed()
        db.tagDao().deleteUnused()
    }

    /** 过期清理：删除在回收站满 30 天的条目，返回彻底删除的总条数。 */
    suspend fun purgeExpired(nowMs: Long = System.currentTimeMillis()): Int {
        val cutoff = TrashPolicy.expireCutoff(nowMs)
        return db.withTransaction {
            db.accountDao().clearRefsForExpired(cutoff)
            db.aiConfigDao().clearRefsForExpired(cutoff)
            db.promptDao().clearRefsForExpired(cutoff)
            var deleted = 0
            deleted += db.accountDao().deleteExpired(cutoff)
            deleted += db.aiConfigDao().deleteExpired(cutoff)
            deleted += db.promptDao().deleteExpired(cutoff)
            deleted += db.totpDao().deleteExpired(cutoff)
            if (deleted > 0) db.tagDao().deleteUnused()
            deleted
        }
    }

    /** `deletedAt` 为 null 的（理论上不会出现在 `observeTrashed` 里）直接丢弃，保证列表项时间非空。 */
    private fun toTrashItem(
        type: TrashItemType,
        id: Long,
        title: String,
        subtitle: String,
        deletedAt: Long?
    ): TrashItem? = deletedAt?.let { TrashItem(type, id, title, subtitle, it) }
}