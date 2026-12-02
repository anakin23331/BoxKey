package com.boxkey.vault.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {

    @Transaction
    @Query(
        """SELECT * FROM account_entries
           WHERE deletedAt IS NULL
             AND (:query = ''
                  OR title LIKE '%' || :query || '%' ESCAPE '\'
                  OR username LIKE '%' || :query || '%' ESCAPE '\'
                  OR email LIKE '%' || :query || '%' ESCAPE '\'
                  OR phone LIKE '%' || :query || '%' ESCAPE '\'
                  OR websiteUrl LIKE '%' || :query || '%' ESCAPE '\'
                  OR notes LIKE '%' || :query || '%' ESCAPE '\')
           ORDER BY pinned DESC, lastUsedAt DESC, updatedAt DESC"""
    )
    fun observeAll(query: String): Flow<List<AccountWithTags>>

    @Transaction
    @Query(
        """SELECT e.* FROM account_entries e
           JOIN account_tag_refs r ON r.accountId = e.id
           JOIN tags t ON t.id = r.tagId
           WHERE t.name = :tag
             AND e.deletedAt IS NULL
             AND (:query = ''
                  OR e.title LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.username LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.email LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.phone LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.websiteUrl LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.notes LIKE '%' || :query || '%' ESCAPE '\')
           ORDER BY e.pinned DESC, e.lastUsedAt DESC, e.updatedAt DESC"""
    )
    fun observeAllByTag(tag: String, query: String): Flow<List<AccountWithTags>>

    @Transaction
    @Query("SELECT * FROM account_entries WHERE id = :id")
    fun observeFullById(id: Long): Flow<AccountFull?>

    @Query("SELECT * FROM account_entries WHERE id = :id")
    suspend fun getById(id: Long): AccountEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: AccountEntry): Long

    @Query("DELETE FROM account_entries WHERE id = :id")
    suspend fun delete(id: Long)

    /** 批量删除前清掉这些账号的标签引用（与单条删除一致，由仓库层在事务内分片调用）。 */
    @Query("DELETE FROM account_tag_refs WHERE accountId IN (:ids)")
    suspend fun clearRefsForIds(ids: List<Long>)

    /** 批量删除账号主表行；custom_fields 由 FK ON DELETE CASCADE 清理。 */
    @Query("DELETE FROM account_entries WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    // ---- 回收站（v9）：软删除 / 恢复 / 彻底清除 ----

    /** 回收站列表：只取主实体，不碰子表 BLOB。 */
    @Query("SELECT * FROM account_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrashed(): Flow<List<AccountEntry>>

    @Query("UPDATE account_entries SET deletedAt = :at WHERE id = :id")
    suspend fun softDelete(id: Long, at: Long)

    @Query("UPDATE account_entries SET deletedAt = :at WHERE id IN (:ids)")
    suspend fun softDeleteByIds(ids: List<Long>, at: Long)

    @Query("UPDATE account_entries SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: Long)

    @Query("UPDATE account_entries SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun restoreByIds(ids: List<Long>)

    @Query("UPDATE account_entries SET deletedAt = NULL WHERE deletedAt IS NOT NULL")
    suspend fun restoreAllTrashed()

    /** 清空回收站前先清掉全部软删除账号的标签引用。 */
    @Query(
        """DELETE FROM account_tag_refs
           WHERE accountId IN (SELECT id FROM account_entries WHERE deletedAt IS NOT NULL)"""
    )
    suspend fun clearRefsForTrashed()

    /** 过期清除前先清掉这批软删除账号的标签引用。 */
    @Query(
        """DELETE FROM account_tag_refs
           WHERE accountId IN (
               SELECT id FROM account_entries
               WHERE deletedAt IS NOT NULL AND deletedAt <= :beforeMs)"""
    )
    suspend fun clearRefsForExpired(beforeMs: Long)

    @Query("DELETE FROM account_entries WHERE deletedAt IS NOT NULL")
    suspend fun deleteAllTrashed()

    @Query("DELETE FROM account_entries WHERE deletedAt IS NOT NULL AND deletedAt <= :beforeMs")
    suspend fun deleteExpired(beforeMs: Long): Int

    @Query("UPDATE account_entries SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE account_entries SET lastUsedAt = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    /** 删除分组时把该组账号改为未分组（v6）。 */
    @Query("UPDATE account_entries SET groupId = NULL WHERE groupId = :groupId")
    suspend fun clearGroup(groupId: Long)

    /** 批量改分组（v7）：一条 SQL 更新多条账号，同时刷新 updatedAt。 */
    @Query("UPDATE account_entries SET groupId = :groupId, updatedAt = :at WHERE id IN (:ids)")
    suspend fun setGroupForIds(ids: List<Long>, groupId: Long?, at: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addRefs(refs: List<AccountTagRef>)

    @Query("DELETE FROM account_tag_refs WHERE accountId = :accountId")
    suspend fun clearRefs(accountId: Long)

    // ---- 导入整库替换用（ADR-003） ----
    @Query("DELETE FROM account_entries")
    suspend fun clearAll()

    @Query("DELETE FROM account_tag_refs")
    suspend fun clearAllRefs()
}

@Dao
interface CustomFieldDao {
    @Insert
    suspend fun insertAll(fields: List<CustomField>)

    @Query("DELETE FROM custom_fields WHERE accountId = :accountId")
    suspend fun deleteForAccount(accountId: Long)

    @Query("DELETE FROM custom_fields")
    suspend fun clearAll()

    @Query("SELECT * FROM custom_fields WHERE accountId = :accountId")
    suspend fun allOf(accountId: Long): List<CustomField>
}

@Dao
interface PasswordHistoryDao {

    @Query("SELECT * FROM password_history WHERE accountId = :accountId ORDER BY changedAt DESC, id DESC")
    fun observeForAccount(accountId: Long): Flow<List<PasswordHistory>>

    @Query("SELECT * FROM password_history WHERE accountId = :accountId ORDER BY changedAt DESC, id DESC")
    suspend fun allOf(accountId: Long): List<PasswordHistory>

    @Insert
    suspend fun insert(item: PasswordHistory): Long

    @Insert
    suspend fun insertAll(items: List<PasswordHistory>)

    @Query("DELETE FROM password_history WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM password_history WHERE accountId = :accountId")
    suspend fun deleteForAccount(accountId: Long)

    @Query(
        """DELETE FROM password_history
           WHERE accountId = :accountId
             AND id NOT IN (
                 SELECT id FROM password_history
                 WHERE accountId = :accountId
                 ORDER BY changedAt DESC, id DESC
                 LIMIT :keep)"""
    )
    suspend fun trimExcess(accountId: Long, keep: Int)

    @Query("DELETE FROM password_history")
    suspend fun clearAll()
}

@Dao
interface AiConfigDao {

    @Transaction
    @Query(
        """SELECT * FROM ai_config_entries e
           WHERE e.deletedAt IS NULL
             AND (:query = ''
                  OR e.title LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.baseUrl LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.notes LIKE '%' || :query || '%' ESCAPE '\'
                  OR EXISTS (SELECT 1 FROM ai_keys k
                             WHERE k.aiConfigId = e.id
                               AND (k.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR k.apiKey LIKE '%' || :query || '%' ESCAPE '\'
                                    OR k.models LIKE '%' || :query || '%' ESCAPE '\')))
           ORDER BY pinned DESC, lastUsedAt DESC, updatedAt DESC"""
    )
    fun observeAll(query: String): Flow<List<AiConfigWithTags>>

    @Transaction
    @Query(
        """SELECT e.* FROM ai_config_entries e
           JOIN ai_tag_refs r ON r.aiConfigId = e.id
           JOIN tags t ON t.id = r.tagId
           WHERE t.name = :tag
             AND e.deletedAt IS NULL
             AND (:query = ''
                  OR e.title LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.baseUrl LIKE '%' || :query || '%' ESCAPE '\'
                  OR e.notes LIKE '%' || :query || '%' ESCAPE '\'
                  OR EXISTS (SELECT 1 FROM ai_keys k
                             WHERE k.aiConfigId = e.id
                               AND (k.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR k.apiKey LIKE '%' || :query || '%' ESCAPE '\'
                                    OR k.models LIKE '%' || :query || '%' ESCAPE '\')))
           ORDER BY e.pinned DESC, e.lastUsedAt DESC, e.updatedAt DESC"""
    )
    fun observeAllByTag(tag: String, query: String): Flow<List<AiConfigWithTags>>

    @Transaction
    @Query("SELECT * FROM ai_config_entries WHERE id = :id")
    fun observeFullById(id: Long): Flow<AiConfigFull?>

    @Query("SELECT * FROM ai_config_entries WHERE id = :id")
    suspend fun getById(id: Long): AiConfigEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: AiConfigEntry): Long

    @Query("DELETE FROM ai_config_entries WHERE id = :id")
    suspend fun delete(id: Long)

    /** 批量删除前清掉这些配置的标签引用（与单条删除一致，由仓库层在事务内分片调用）。 */
    @Query("DELETE FROM ai_tag_refs WHERE aiConfigId IN (:ids)")
    suspend fun clearRefsForIds(ids: List<Long>)

    /** 批量删除配置主表行；ai_keys 由 FK ON DELETE CASCADE 清理。 */
    @Query("DELETE FROM ai_config_entries WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    // ---- 回收站（v9）：软删除 / 恢复 / 彻底清除 ----

    /** 回收站列表：只取主实体，不碰 ai_keys 子表。 */
    @Query("SELECT * FROM ai_config_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrashed(): Flow<List<AiConfigEntry>>

    @Query("UPDATE ai_config_entries SET deletedAt = :at WHERE id = :id")
    suspend fun softDelete(id: Long, at: Long)

    @Query("UPDATE ai_config_entries SET deletedAt = :at WHERE id IN (:ids)")
    suspend fun softDeleteByIds(ids: List<Long>, at: Long)

    @Query("UPDATE ai_config_entries SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: Long)

    @Query("UPDATE ai_config_entries SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun restoreByIds(ids: List<Long>)

    @Query("UPDATE ai_config_entries SET deletedAt = NULL WHERE deletedAt IS NOT NULL")
    suspend fun restoreAllTrashed()

    /** 清空回收站前先清掉全部软删除配置的标签引用。 */
    @Query(
        """DELETE FROM ai_tag_refs
           WHERE aiConfigId IN (SELECT id FROM ai_config_entries WHERE deletedAt IS NOT NULL)"""
    )
    suspend fun clearRefsForTrashed()

    /** 过期清除前先清掉这批软删除配置的标签引用。 */
    @Query(
        """DELETE FROM ai_tag_refs
           WHERE aiConfigId IN (
               SELECT id FROM ai_config_entries
               WHERE deletedAt IS NOT NULL AND deletedAt <= :beforeMs)"""
    )
    suspend fun clearRefsForExpired(beforeMs: Long)

    @Query("DELETE FROM ai_config_entries WHERE deletedAt IS NOT NULL")
    suspend fun deleteAllTrashed()

    @Query("DELETE FROM ai_config_entries WHERE deletedAt IS NOT NULL AND deletedAt <= :beforeMs")
    suspend fun deleteExpired(beforeMs: Long): Int

    @Query("UPDATE ai_config_entries SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE ai_config_entries SET lastUsedAt = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    /** 删除分组时把该组配置改为未分组（v6）。 */
    @Query("UPDATE ai_config_entries SET groupId = NULL WHERE groupId = :groupId")
    suspend fun clearGroup(groupId: Long)

    /** 批量改分组（v7）：一条 SQL 更新多条配置，同时刷新 updatedAt。 */
    @Query("UPDATE ai_config_entries SET groupId = :groupId, updatedAt = :at WHERE id IN (:ids)")
    suspend fun setGroupForIds(ids: List<Long>, groupId: Long?, at: Long)

    @Query(
        """UPDATE ai_config_entries
           SET lastTestedAt = :at, lastTestStatus = :status WHERE id = :id"""
    )
    suspend fun recordTest(id: Long, at: Long, status: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addRefs(refs: List<AiTagRef>)

    @Query("DELETE FROM ai_tag_refs WHERE aiConfigId = :aiConfigId")
    suspend fun clearRefs(aiConfigId: Long)

    @Query("DELETE FROM ai_config_entries")
    suspend fun clearAll()

    @Query("DELETE FROM ai_tag_refs")
    suspend fun clearAllRefs()
}

@Dao
interface AiKeyDao {
    @Insert
    suspend fun insertAll(keys: List<AiKey>)

    @Query("DELETE FROM ai_keys WHERE aiConfigId = :aiConfigId")
    suspend fun deleteForConfig(aiConfigId: Long)

    @Query("DELETE FROM ai_keys")
    suspend fun clearAll()

    @Query("SELECT * FROM ai_keys WHERE aiConfigId = :aiConfigId")
    suspend fun allOf(aiConfigId: Long): List<AiKey>
}

@Dao
interface TagDao {

    /**
     * 首页标签栏（v9）：只返回**至少被 1 条活跃（未进回收站）条目引用**的标签，
     * 避免条目进回收站后首页还留着点开空空如也的幽灵标签。
     * 管理页需要全部标签时用 [getAll]。
     */
    @Query(
        """SELECT * FROM tags
           WHERE EXISTS (SELECT 1 FROM account_tag_refs r JOIN account_entries e ON e.id = r.accountId
                         WHERE r.tagId = tags.id AND e.deletedAt IS NULL)
              OR EXISTS (SELECT 1 FROM ai_tag_refs r JOIN ai_config_entries e ON e.id = r.aiConfigId
                         WHERE r.tagId = tags.id AND e.deletedAt IS NULL)
              OR EXISTS (SELECT 1 FROM prompt_tag_refs r JOIN prompt_entries e ON e.id = r.promptId
                         WHERE r.tagId = tags.id AND e.deletedAt IS NULL)
           ORDER BY name"""
    )
    fun observeAll(): Flow<List<Tag>>

    @Query("SELECT * FROM tags ORDER BY name")
    suspend fun getAll(): List<Tag>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tag: Tag): Long

    @Query("SELECT * FROM tags WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): Tag?

    @Query("SELECT * FROM tags WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): Tag?

    @Query("SELECT COUNT(*) FROM account_tag_refs WHERE tagId = :tagId")
    suspend fun accountRefCount(tagId: Long): Int

    @Query("SELECT COUNT(*) FROM ai_tag_refs WHERE tagId = :tagId")
    suspend fun aiRefCount(tagId: Long): Int

    @Query("SELECT COUNT(*) FROM prompt_tag_refs WHERE tagId = :tagId")
    suspend fun promptRefCount(tagId: Long): Int

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: Long)

    /** 删除标签前先清掉它在账号域的全部引用（v8，防孤儿联接行）。 */
    @Query("DELETE FROM account_tag_refs WHERE tagId = :tagId")
    suspend fun deleteAccountRefs(tagId: Long)

    /** 删除标签前先清掉它在 AI 配置域的全部引用（v8）。 */
    @Query("DELETE FROM ai_tag_refs WHERE tagId = :tagId")
    suspend fun deleteAiRefs(tagId: Long)

    /** 删除标签前先清掉它在提示词域的全部引用（v8）。 */
    @Query("DELETE FROM prompt_tag_refs WHERE tagId = :tagId")
    suspend fun deletePromptRefs(tagId: Long)

    /** 清理三张联接表都不再引用的孤儿标签（v8，保存/删除条目后调用）。 */
    @Query(
        """DELETE FROM tags WHERE id NOT IN (SELECT tagId FROM account_tag_refs)
           AND id NOT IN (SELECT tagId FROM ai_tag_refs)
           AND id NOT IN (SELECT tagId FROM prompt_tag_refs)"""
    )
    suspend fun deleteUnused()

    @androidx.room.Update
    suspend fun update(tag: Tag)

    @Query("DELETE FROM tags")
    suspend fun clearAll()
}


@Dao
interface PromptDao {

    @Transaction
    @Query(
        """SELECT * FROM prompt_entries p
           WHERE p.deletedAt IS NULL
             AND (:query = ''
                  OR p.title LIKE '%' || :query || '%' ESCAPE '\'
                  OR p.notes LIKE '%' || :query || '%' ESCAPE '\'
                  OR EXISTS (SELECT 1 FROM prompt_items i
                             WHERE i.promptId = p.id
                               AND (i.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR i.content LIKE '%' || :query || '%' ESCAPE '\'))
                  OR EXISTS (SELECT 1 FROM prompt_fields f
                             WHERE f.promptId = p.id
                               AND (f.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR f.value LIKE '%' || :query || '%' ESCAPE '\')))
           ORDER BY p.pinned DESC, p.lastUsedAt DESC, p.updatedAt DESC"""
    )
    fun observeAll(query: String): Flow<List<PromptFull>>

    @Transaction
    @Query(
        """SELECT p.* FROM prompt_entries p
           JOIN prompt_tag_refs r ON r.promptId = p.id
           JOIN tags t ON t.id = r.tagId
           WHERE t.name = :tag
             AND p.deletedAt IS NULL
             AND (:query = ''
                  OR p.title LIKE '%' || :query || '%' ESCAPE '\'
                  OR p.notes LIKE '%' || :query || '%' ESCAPE '\'
                  OR EXISTS (SELECT 1 FROM prompt_items i
                             WHERE i.promptId = p.id
                               AND (i.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR i.content LIKE '%' || :query || '%' ESCAPE '\'))
                  OR EXISTS (SELECT 1 FROM prompt_fields f
                             WHERE f.promptId = p.id
                               AND (f.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR f.value LIKE '%' || :query || '%' ESCAPE '\')))
           ORDER BY p.pinned DESC, p.lastUsedAt DESC, p.updatedAt DESC"""
    )
    fun observeAllByTag(tag: String, query: String): Flow<List<PromptFull>>

    /**
     * 轻量列表（v8，首页用）：只查 `prompt_entries` + 三个 COUNT 子查询，
     * **不加载 `prompt_images.image` BLOB**，避免首页把全部参考图解密读入内存。
     * 图片内容只在详情页通过 [observeFullById] 按需加载。
     */
    @Query(
        """SELECT p.*,
                  (SELECT COUNT(*) FROM prompt_items i WHERE i.promptId = p.id) AS itemCount,
                  (SELECT COUNT(*) FROM prompt_fields f WHERE f.promptId = p.id) AS fieldCount,
                  (SELECT COUNT(*) FROM prompt_images img WHERE img.promptId = p.id) AS imageCount
           FROM prompt_entries p
           WHERE p.deletedAt IS NULL
             AND (:query = ''
                  OR p.title LIKE '%' || :query || '%' ESCAPE '\'
                  OR p.notes LIKE '%' || :query || '%' ESCAPE '\'
                  OR EXISTS (SELECT 1 FROM prompt_items i
                             WHERE i.promptId = p.id
                               AND (i.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR i.content LIKE '%' || :query || '%' ESCAPE '\'))
                  OR EXISTS (SELECT 1 FROM prompt_fields f
                             WHERE f.promptId = p.id
                               AND (f.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR f.value LIKE '%' || :query || '%' ESCAPE '\')))
           ORDER BY p.pinned DESC, p.lastUsedAt DESC, p.updatedAt DESC"""
    )
    fun observeSummaries(query: String): Flow<List<PromptSummary>>

    /** 轻量列表的标签筛选版（v8）：同上，按标签名过滤，不加载图片 BLOB。 */
    @Query(
        """SELECT p.*,
                  (SELECT COUNT(*) FROM prompt_items i WHERE i.promptId = p.id) AS itemCount,
                  (SELECT COUNT(*) FROM prompt_fields f WHERE f.promptId = p.id) AS fieldCount,
                  (SELECT COUNT(*) FROM prompt_images img WHERE img.promptId = p.id) AS imageCount
           FROM prompt_entries p
           JOIN prompt_tag_refs r ON r.promptId = p.id
           JOIN tags t ON t.id = r.tagId
           WHERE t.name = :tag
             AND p.deletedAt IS NULL
             AND (:query = ''
                  OR p.title LIKE '%' || :query || '%' ESCAPE '\'
                  OR p.notes LIKE '%' || :query || '%' ESCAPE '\'
                  OR EXISTS (SELECT 1 FROM prompt_items i
                             WHERE i.promptId = p.id
                               AND (i.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR i.content LIKE '%' || :query || '%' ESCAPE '\'))
                  OR EXISTS (SELECT 1 FROM prompt_fields f
                             WHERE f.promptId = p.id
                               AND (f.name LIKE '%' || :query || '%' ESCAPE '\'
                                    OR f.value LIKE '%' || :query || '%' ESCAPE '\')))
           ORDER BY p.pinned DESC, p.lastUsedAt DESC, p.updatedAt DESC"""
    )
    fun observeSummariesByTag(tag: String, query: String): Flow<List<PromptSummary>>

    @Transaction
    @Query("SELECT * FROM prompt_entries WHERE id = :id")
    fun observeFullById(id: Long): Flow<PromptFull?>

    @Query("SELECT * FROM prompt_entries WHERE id = :id")
    suspend fun getById(id: Long): PromptEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: PromptEntry): Long

    @Query("DELETE FROM prompt_entries WHERE id = :id")
    suspend fun delete(id: Long)

    /** 批量删除前清掉这些提示词的标签引用（与单条删除一致，由仓库层在事务内分片调用）。 */
    @Query("DELETE FROM prompt_tag_refs WHERE promptId IN (:ids)")
    suspend fun clearRefsForIds(ids: List<Long>)

    /** 批量删除提示词主表行；items/fields/images 由 FK ON DELETE CASCADE 清理。 */
    @Query("DELETE FROM prompt_entries WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    // ---- 回收站（v9）：软删除 / 恢复 / 彻底清除 ----

    /** 回收站列表：只取主实体，**不碰 `prompt_images.image` BLOB**。 */
    @Query("SELECT * FROM prompt_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrashed(): Flow<List<PromptEntry>>

    @Query("UPDATE prompt_entries SET deletedAt = :at WHERE id = :id")
    suspend fun softDelete(id: Long, at: Long)

    @Query("UPDATE prompt_entries SET deletedAt = :at WHERE id IN (:ids)")
    suspend fun softDeleteByIds(ids: List<Long>, at: Long)

    @Query("UPDATE prompt_entries SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: Long)

    @Query("UPDATE prompt_entries SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun restoreByIds(ids: List<Long>)

    @Query("UPDATE prompt_entries SET deletedAt = NULL WHERE deletedAt IS NOT NULL")
    suspend fun restoreAllTrashed()

    /** 清空回收站前先清掉全部软删除提示词的标签引用。 */
    @Query(
        """DELETE FROM prompt_tag_refs
           WHERE promptId IN (SELECT id FROM prompt_entries WHERE deletedAt IS NOT NULL)"""
    )
    suspend fun clearRefsForTrashed()

    /** 过期清除前先清掉这批软删除提示词的标签引用。 */
    @Query(
        """DELETE FROM prompt_tag_refs
           WHERE promptId IN (
               SELECT id FROM prompt_entries
               WHERE deletedAt IS NOT NULL AND deletedAt <= :beforeMs)"""
    )
    suspend fun clearRefsForExpired(beforeMs: Long)

    @Query("DELETE FROM prompt_entries WHERE deletedAt IS NOT NULL")
    suspend fun deleteAllTrashed()

    @Query("DELETE FROM prompt_entries WHERE deletedAt IS NOT NULL AND deletedAt <= :beforeMs")
    suspend fun deleteExpired(beforeMs: Long): Int

    @Query("UPDATE prompt_entries SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE prompt_entries SET lastUsedAt = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    /** 删除分组时把该组提示词改为未分组（v6）。 */
    @Query("UPDATE prompt_entries SET groupId = NULL WHERE groupId = :groupId")
    suspend fun clearGroup(groupId: Long)

    /** 批量改分组（v7）：一条 SQL 更新多条提示词，同时刷新 updatedAt。 */
    @Query("UPDATE prompt_entries SET groupId = :groupId, updatedAt = :at WHERE id IN (:ids)")
    suspend fun setGroupForIds(ids: List<Long>, groupId: Long?, at: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addRefs(refs: List<PromptTagRef>)

    @Query("DELETE FROM prompt_tag_refs WHERE promptId = :promptId")
    suspend fun clearRefs(promptId: Long)

    // 子表（保存时全删重插）
    @Insert
    suspend fun insertItems(items: List<PromptItem>)

    @Insert
    suspend fun insertFields(fields: List<PromptField>)

    @Insert
    suspend fun insertImages(images: List<PromptImage>)

    @Query("DELETE FROM prompt_items WHERE promptId = :promptId")
    suspend fun clearItems(promptId: Long)

    @Query("DELETE FROM prompt_fields WHERE promptId = :promptId")
    suspend fun clearFields(promptId: Long)

    @Query("DELETE FROM prompt_images WHERE promptId = :promptId AND sort >= :fromSort")
    suspend fun clearImagesFrom(promptId: Long, fromSort: Int)

    // 导入整库替换
    @Query("DELETE FROM prompt_items")
    suspend fun clearAllItems()

    @Query("DELETE FROM prompt_fields")
    suspend fun clearAllFields()

    @Query("DELETE FROM prompt_images")
    suspend fun clearAllImages()

    @Query("DELETE FROM prompt_tag_refs")
    suspend fun clearAllRefs()

    @Query("DELETE FROM prompt_entries")
    suspend fun clearAll()

}

@Dao
interface BackupConfigDao {

    @Query("SELECT * FROM backup_config WHERE id = 1")
    suspend fun get(): BackupConfig?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(config: BackupConfig)

    @Query("UPDATE backup_config SET lastSuccessAt = :at, lastAttemptAt = :at, lastError = NULL, lastFile = :file WHERE id = 1")
    suspend fun recordSuccess(at: Long, file: String)

    @Query("UPDATE backup_config SET lastAttemptAt = :at, lastError = :error WHERE id = 1")
    suspend fun recordFailure(at: Long, error: String)

    /** 重试上传成功：只刷新尝试时间并清掉残留失败原因，不动 lastSuccessAt / lastFile。 */
    @Query("UPDATE backup_config SET lastAttemptAt = :at, lastError = NULL WHERE id = 1")
    suspend fun recordUploadSuccess(at: Long)
}


@Dao
interface GroupDao {

    /** 全部域的分组（v7 起 `(scope, name)` 唯一，跨域可能有同名）。 */
    @Query("SELECT * FROM vault_groups ORDER BY sort ASC, name ASC")
    fun observeAll(): Flow<List<VaultGroup>>

    @Query("SELECT * FROM vault_groups ORDER BY sort ASC, name ASC")
    suspend fun getAll(): List<VaultGroup>

    /** 单域分组流（v7）：UI 每个页面只看自己域的分组。 */
    @Query("SELECT * FROM vault_groups WHERE scope = :scope ORDER BY sort ASC, name ASC")
    fun observeByScope(scope: String): Flow<List<VaultGroup>>

    @Query("SELECT * FROM vault_groups WHERE scope = :scope ORDER BY sort ASC, name ASC")
    suspend fun getByScope(scope: String): List<VaultGroup>

    /** 同域查重：`(scope, name)` 唯一索引冲突时返回 -1（OnConflictStrategy.IGNORE）。 */
    @Query("SELECT * FROM vault_groups WHERE scope = :scope AND name = :name LIMIT 1")
    suspend fun getByScopeAndName(scope: String, name: String): VaultGroup?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(group: VaultGroup): Long

    @Query("SELECT * FROM vault_groups WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): VaultGroup?

    @androidx.room.Update
    suspend fun update(group: VaultGroup)

    /** 某域当前最大排序值（v8，新建分组顺排到末尾；无分组时为 null）。 */
    @Query("SELECT MAX(sort) FROM vault_groups WHERE scope = :scope")
    suspend fun maxSort(scope: String): Int?

    /** 拖拽排序：逐条写回 sort（v8，由仓库层在事务中按顺序调用）。 */
    @Query("UPDATE vault_groups SET sort = :sort WHERE id = :id")
    suspend fun updateSort(id: Long, sort: Int)

    @Query("DELETE FROM vault_groups WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM vault_groups")
    suspend fun clearAll()
}

@Dao
interface TotpDao {

    @Query(
        """SELECT * FROM totp_entries
           WHERE deletedAt IS NULL
             AND (:query = ''
                  OR issuer LIKE '%' || :query || '%' ESCAPE '\'
                  OR account LIKE '%' || :query || '%' ESCAPE '\'
                  OR notes LIKE '%' || :query || '%' ESCAPE '\')
           ORDER BY pinned DESC, lastUsedAt DESC, updatedAt DESC"""
    )
    fun observeAll(query: String): Flow<List<TotpEntry>>

    @Query("SELECT * FROM totp_entries WHERE id = :id")
    fun observeById(id: Long): Flow<TotpEntry?>

    @Query("SELECT * FROM totp_entries WHERE id = :id")
    suspend fun getById(id: Long): TotpEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: TotpEntry): Long

    @Query("DELETE FROM totp_entries WHERE id = :id")
    suspend fun delete(id: Long)

    /** 批量删除 TOTP 主表行（无标签子表，由仓库层在事务内分片调用）。 */
    @Query("DELETE FROM totp_entries WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    // ---- 回收站（v9）：软删除 / 恢复 / 彻底清除（无标签子表，故无 refs 相关方法） ----

    @Query("SELECT * FROM totp_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrashed(): Flow<List<TotpEntry>>

    @Query("UPDATE totp_entries SET deletedAt = :at WHERE id = :id")
    suspend fun softDelete(id: Long, at: Long)

    @Query("UPDATE totp_entries SET deletedAt = :at WHERE id IN (:ids)")
    suspend fun softDeleteByIds(ids: List<Long>, at: Long)

    @Query("UPDATE totp_entries SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: Long)

    @Query("UPDATE totp_entries SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun restoreByIds(ids: List<Long>)

    @Query("UPDATE totp_entries SET deletedAt = NULL WHERE deletedAt IS NOT NULL")
    suspend fun restoreAllTrashed()

    @Query("DELETE FROM totp_entries WHERE deletedAt IS NOT NULL")
    suspend fun deleteAllTrashed()

    @Query("DELETE FROM totp_entries WHERE deletedAt IS NOT NULL AND deletedAt <= :beforeMs")
    suspend fun deleteExpired(beforeMs: Long): Int

    @Query("UPDATE totp_entries SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE totp_entries SET lastUsedAt = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    /** 删除分组时把该组 TOTP 改为未分组（v6）。 */
    @Query("UPDATE totp_entries SET groupId = NULL WHERE groupId = :groupId")
    suspend fun clearGroup(groupId: Long)

    /** 批量改分组（v7）：一条 SQL 更新多条 TOTP，同时刷新 updatedAt。 */
    @Query("UPDATE totp_entries SET groupId = :groupId, updatedAt = :at WHERE id IN (:ids)")
    suspend fun setGroupForIds(ids: List<Long>, groupId: Long?, at: Long)

    /** 更新备用恢复码（v10）：只改该列并刷新 updatedAt，避免整行 upsert 覆盖并发改动。 */
    @Query("UPDATE totp_entries SET recoveryCodes = :recoveryCodes, updatedAt = :at WHERE id = :id")
    suspend fun updateRecoveryCodes(id: Long, recoveryCodes: String, at: Long)

    @Query("DELETE FROM totp_entries")
    suspend fun clearAll()
}