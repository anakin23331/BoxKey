package com.boxkey.vault.data.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntry::class,
        CustomField::class,
        AiConfigEntry::class,
        AiKey::class,
        Tag::class,
        AccountTagRef::class,
        AiTagRef::class,
        PromptEntry::class,
        PromptItem::class,
        PromptField::class,
        PromptImage::class,
        PromptTagRef::class,
        BackupConfig::class,
        VaultGroup::class,
        TotpEntry::class,
        PasswordHistory::class
    ],
    version = 10,
    exportSchema = true
)
@TypeConverters(ModelsConverter::class)
abstract class BoxKeyDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun customFieldDao(): CustomFieldDao
    abstract fun aiConfigDao(): AiConfigDao
    abstract fun aiKeyDao(): AiKeyDao
    abstract fun tagDao(): TagDao
    abstract fun promptDao(): PromptDao
    abstract fun backupConfigDao(): BackupConfigDao
    abstract fun groupDao(): GroupDao
    abstract fun totpDao(): TotpDao
    abstract fun passwordHistoryDao(): PasswordHistoryDao

    companion object {
        const val NAME = "boxkey.db"

        @Volatile
        private var libLoaded = false

        fun loadSqlcipher() {
            if (!libLoaded) {
                synchronized(this) {
                    if (!libLoaded) {
                        System.loadLibrary("sqlcipher")
                        libLoaded = true
                    }
                }
            }
        }

        /**
         * v1→v2（ADR-005 v2）：账号加 email/phone 列；新增 custom_fields 子表；
         * ai_config_entries 重建（apiKey/modelId 列 → ai_keys 子表 + models JSON 列）。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `account_entries` ADD COLUMN `email` TEXT")
                db.execSQL("ALTER TABLE `account_entries` ADD COLUMN `phone` TEXT")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `custom_fields` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `accountId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `value` TEXT NOT NULL,
                        FOREIGN KEY(`accountId`) REFERENCES `account_entries`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_custom_fields_accountId` ON `custom_fields` (`accountId`)")

                db.execSQL("ALTER TABLE `ai_config_entries` RENAME TO `ai_config_entries_old`")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `ai_config_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `models` TEXT NOT NULL,
                        `notes` TEXT,
                        `pinned` INTEGER NOT NULL,
                        `lastTestedAt` INTEGER,
                        `lastTestStatus` TEXT,
                        `lastUsedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL)"""
                )
                db.execSQL(
                    """INSERT INTO `ai_config_entries`
                        (`id`, `title`, `baseUrl`, `models`, `notes`, `pinned`,
                         `lastTestedAt`, `lastTestStatus`, `lastUsedAt`, `createdAt`, `updatedAt`)
                        SELECT `id`, `title`, `baseUrl`,
                               '[' || '"' || REPLACE(`modelId`, '"', '') || '"' || ']',
                               `notes`, `pinned`, `lastTestedAt`, `lastTestStatus`,
                               `lastUsedAt`, `createdAt`, `updatedAt`
                        FROM `ai_config_entries_old`"""
                )

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `ai_keys` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `aiConfigId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `apiKey` TEXT NOT NULL,
                        FOREIGN KEY(`aiConfigId`) REFERENCES `ai_config_entries`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_keys_aiConfigId` ON `ai_keys` (`aiConfigId`)")
                db.execSQL(
                    """INSERT INTO `ai_keys` (`aiConfigId`, `name`, `apiKey`)
                        SELECT `id`, '默认', `apiKey` FROM `ai_config_entries_old`"""
                )

                db.execSQL("DROP TABLE `ai_config_entries_old`")
            }
        }

        /**
         * v2→v3（ADR-005 v3）：模型 ID 从配置级下沉到 Key 级。
         * ai_config_entries 重建（去 models 列）；ai_keys 重建（加 models 列，
         * DEFAULT '[]'，与实体 @ColumnInfo 一致）；
         * 配置级 models 继承给该配置的第一个 Key，其余 Key 置空。
         *
         * 重建父表期间子表必须先**改名暂存**而不是 DROP：DROP 会连同全部 Key 数据一起丢失，
         * 改名还能避免父表重建时外键被改写指向暂存表（FK 漂移）。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1) Key 表加列（带默认值，避免重建）
                db.execSQL("ALTER TABLE `ai_keys` ADD COLUMN `models` TEXT NOT NULL DEFAULT '[]'")

                // 2) 配置级 models 继承给每个配置的第一个 Key（id 最小者）
                db.execSQL(
                    """UPDATE `ai_keys`
                       SET `models` = COALESCE(
                           (SELECT c.`models` FROM `ai_config_entries` c WHERE c.`id` = `ai_keys`.`aiConfigId`),
                           '[]')
                       WHERE `id` IN (
                           SELECT MIN(k2.`id`) FROM `ai_keys` k2 GROUP BY k2.`aiConfigId`)"""
                )

                // 3) Key 表改名暂存：先让出旧索引名（索引名全库唯一，否则重建时会被 IF NOT EXISTS 跳过）
                db.execSQL("DROP INDEX IF EXISTS `index_ai_keys_aiConfigId`")
                db.execSQL("ALTER TABLE `ai_keys` RENAME TO `ai_keys_m3`")

                // 4) 配置表重建（去 models 列）：从暂存表拷回全部列
                db.execSQL("ALTER TABLE `ai_config_entries` RENAME TO `ai_config_entries_m3`")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `ai_config_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `notes` TEXT,
                        `pinned` INTEGER NOT NULL,
                        `lastTestedAt` INTEGER,
                        `lastTestStatus` TEXT,
                        `lastUsedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL)"""
                )
                db.execSQL(
                    """INSERT INTO `ai_config_entries`
                        (`id`, `title`, `baseUrl`, `notes`, `pinned`,
                         `lastTestedAt`, `lastTestStatus`, `lastUsedAt`, `createdAt`, `updatedAt`)
                        SELECT `id`, `title`, `baseUrl`, `notes`, `pinned`,
                               `lastTestedAt`, `lastTestStatus`, `lastUsedAt`, `createdAt`, `updatedAt`
                        FROM `ai_config_entries_m3`"""
                )
                db.execSQL("DROP TABLE `ai_config_entries_m3`")

                // 5) 重建 Key 表：结构必须与 Entities.kt 的 AiKey 完全一致
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `ai_keys` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `aiConfigId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `apiKey` TEXT NOT NULL,
                        `models` TEXT NOT NULL DEFAULT '[]',
                        FOREIGN KEY(`aiConfigId`) REFERENCES `ai_config_entries`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_keys_aiConfigId` ON `ai_keys` (`aiConfigId`)")

                // 6) 从暂存表拷回全部 Key 数据，最后才删除暂存表
                db.execSQL(
                    """INSERT INTO `ai_keys` (`id`, `aiConfigId`, `name`, `apiKey`, `models`)
                        SELECT `id`, `aiConfigId`, `name`, `apiKey`, `models` FROM `ai_keys_m3`"""
                )
                db.execSQL("DROP TABLE `ai_keys_m3`")
            }
        }

        /**
         * v3→v4（ADR-007）：提示词管理——4 张新表 + 标签联接表，全部全新建表无存量数据。
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `prompt_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `notes` TEXT,
                        `pinned` INTEGER NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL)"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `prompt_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `promptId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        FOREIGN KEY(`promptId`) REFERENCES `prompt_entries`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prompt_items_promptId` ON `prompt_items` (`promptId`)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `prompt_fields` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `promptId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `value` TEXT NOT NULL,
                        FOREIGN KEY(`promptId`) REFERENCES `prompt_entries`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prompt_fields_promptId` ON `prompt_fields` (`promptId`)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `prompt_images` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `promptId` INTEGER NOT NULL,
                        `image` BLOB NOT NULL,
                        `sort` INTEGER NOT NULL,
                        FOREIGN KEY(`promptId`) REFERENCES `prompt_entries`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prompt_images_promptId` ON `prompt_images` (`promptId`)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `prompt_tag_refs` (
                        `promptId` INTEGER NOT NULL,
                        `tagId` INTEGER NOT NULL,
                        PRIMARY KEY(`promptId`, `tagId`))"""
                )
            }
        }

        /**
         * v4→v5（ADR-008）：自动备份与服务器上传配置表，全新建表无存量数据。
         * 单行表（id 恒 1），无子表、无索引。
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `backup_config` (
                        `id` INTEGER NOT NULL,
                        `autoEnabled` INTEGER NOT NULL,
                        `serverUrl` TEXT,
                        `serverToken` TEXT,
                        `lastSuccessAt` INTEGER,
                        `lastAttemptAt` INTEGER,
                        `lastError` TEXT,
                        `lastFile` TEXT,
                        PRIMARY KEY(`id`))"""
                )
            }
        }

        /**
         * v5→v6：分组 + 2FA（TOTP）。
         *
         * - `vault_groups`：分组表，`name` 唯一索引（分组名防重复）；
         * - `account_entries` / `ai_config_entries` / `prompt_entries` 各加可空 `groupId`（ALTER，不重建不丢数据）；
         * - `totp_entries`：TOTP 条目表，全新建表。
         *
         * 列类型 / NOT NULL / 索引名必须与 Entities.kt 100% 一致，否则 Room 校验会拒绝打开。
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `vault_groups` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sort` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL)"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_vault_groups_name` ON `vault_groups` (`name`)")

                db.execSQL("ALTER TABLE `account_entries` ADD COLUMN `groupId` INTEGER")
                db.execSQL("ALTER TABLE `ai_config_entries` ADD COLUMN `groupId` INTEGER")
                db.execSQL("ALTER TABLE `prompt_entries` ADD COLUMN `groupId` INTEGER")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `totp_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `issuer` TEXT NOT NULL,
                        `account` TEXT NOT NULL,
                        `secret` TEXT NOT NULL,
                        `algorithm` TEXT NOT NULL,
                        `digits` INTEGER NOT NULL,
                        `period` INTEGER NOT NULL,
                        `groupId` INTEGER,
                        `notes` TEXT,
                        `pinned` INTEGER NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL)"""
                )
            }
        }

        /** v6 存量分组（迁移期的临时载体）。 */
        private data class LegacyGroup(
            val id: Long,
            val name: String,
            val sort: Int,
            val createdAt: Long
        )

        /** 某张条目表里已被引用的 groupId 集合（迁移用）。 */
        private fun usedGroupIds(db: SupportSQLiteDatabase, table: String): Set<Long> {
            val out = mutableSetOf<Long>()
            db.query("SELECT DISTINCT `groupId` FROM `$table` WHERE `groupId` IS NOT NULL").use { c ->
                while (c.moveToNext()) {
                    if (!c.isNull(0)) out.add(c.getLong(0))
                }
            }
            return out
        }

        /**
         * v6→v7：分组升级为**分域独立分组**（ADR-009）。
         *
         * 旧模型是「一个全局分组名池」，账号 / AI 配置 / 提示词 / 2FA 共用一个 `groupId` 空间；
         * 新模型给 `vault_groups` 加 `scope`，唯一索引由 `name` 改为 `(scope, name)`，
         * 让四个域各自拥有互不干扰的分组（允许同名）。
         *
         * **无损拆分**策略：某条 v6 分组被哪些域引用，就在哪些域各生成一条同名分组：
         * - `ACCOUNT` 分支保留原 `id`，因此 `account_entries.groupId` 完全不用改；
         * - `AI` / `PROMPT` / `TOTP` 分支用 `ContentValues` + `insert(CONFLICT_IGNORE)` 拿新 id，
         *   再 `UPDATE <table> SET groupId = newId WHERE groupId = oldId`（参数绑定，无拼接转义问题）；
         * - 四个域都没引用的空分组默认归入 `ACCOUNT`，保留原 id，绝不丢分组。
         *
         * 列名 / 类型 / NOT NULL / 索引名必须与 Entities.kt 的 `VaultGroup` 100% 一致，
         * 否则 Room 校验会拒绝打开数据库。
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1) 先让出旧唯一索引名（索引名全库唯一），再把旧表改名暂存
                db.execSQL("DROP INDEX IF EXISTS `index_vault_groups_name`")
                db.execSQL("ALTER TABLE `vault_groups` RENAME TO `vault_groups_v6`")

                // 2) 建分域新表 + 新唯一索引
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `vault_groups` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `scope` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sort` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL)"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_vault_groups_scope_name` " +
                        "ON `vault_groups` (`scope`, `name`)"
                )

                // 3) 存量分组读入内存
                val oldGroups = mutableListOf<LegacyGroup>()
                db.query("SELECT `id`, `name`, `sort`, `createdAt` FROM `vault_groups_v6`").use { c ->
                    while (c.moveToNext()) {
                        oldGroups.add(
                            LegacyGroup(
                                id = c.getLong(0),
                                name = c.getString(1) ?: "",
                                sort = c.getInt(2),
                                createdAt = c.getLong(3)
                            )
                        )
                    }
                }

                // 4) 四张表的 groupId 使用情况
                val usedAccount = usedGroupIds(db, "account_entries")
                val usedAi = usedGroupIds(db, "ai_config_entries")
                val usedPrompt = usedGroupIds(db, "prompt_entries")
                val usedTotp = usedGroupIds(db, "totp_entries")

                // 5) 逐条判定归属域：被哪些域引用，就在哪些域各留一条同名分组
                fun scopesOf(groupId: Long): List<GroupScope> {
                    val out = mutableListOf<GroupScope>()
                    if (groupId in usedAccount) out.add(GroupScope.ACCOUNT)
                    if (groupId in usedAi) out.add(GroupScope.AI)
                    if (groupId in usedPrompt) out.add(GroupScope.PROMPT)
                    if (groupId in usedTotp) out.add(GroupScope.TOTP)
                    // 四个域都没引用：默认归入驻账号域，保留原 id（不丢空分组）
                    if (out.isEmpty()) out.add(GroupScope.ACCOUNT)
                    return out
                }

                // 5.1 第一趟：ACCOUNT 分支保留原 id —— account_entries.groupId 完全不用改
                oldGroups.forEach { g ->
                    if (GroupScope.ACCOUNT !in scopesOf(g.id)) return@forEach
                    db.execSQL(
                        "INSERT OR IGNORE INTO `vault_groups` " +
                            "(`id`, `scope`, `name`, `sort`, `createdAt`) VALUES (?, ?, ?, ?, ?)",
                        arrayOf<Any>(g.id, GroupScope.ACCOUNT.name, g.name, g.sort, g.createdAt)
                    )
                }

                // 5.2 第二趟：非账号域插入新行拿新 id，再把对应表里的老引用迁过去。
                // 新 id 一律从「旧分组最大 id + 1」起递增：保证任何 newId 都不会等于任何 oldId，
                // 否则 UPDATE ... WHERE groupId = oldId 会误伤刚被指向 newId 的行（数据错乱）。
                var nextId = (oldGroups.maxOfOrNull { it.id } ?: 0L) + 1L
                oldGroups.forEach { g ->
                    scopesOf(g.id).forEach { scope ->
                        if (scope == GroupScope.ACCOUNT) return@forEach
                        val cv = ContentValues().apply {
                            put("id", nextId)
                            put("scope", scope.name)
                            put("name", g.name)
                            put("sort", g.sort)
                            put("createdAt", g.createdAt)
                        }
                        var newId = db.insert("vault_groups", SQLiteDatabase.CONFLICT_IGNORE, cv)
                        if (newId > 0L) {
                            nextId++
                        } else {
                            // 冲突兜底：回读同域同名分组（不占用 nextId）
                            db.query(
                                "SELECT `id` FROM `vault_groups` WHERE `scope` = ? AND `name` = ? LIMIT 1",
                                arrayOf<Any>(scope.name, g.name)
                            ).use { c ->
                                if (c.moveToFirst()) newId = c.getLong(0)
                            }
                        }
                        val table = when (scope) {
                            GroupScope.AI -> "ai_config_entries"
                            GroupScope.PROMPT -> "prompt_entries"
                            GroupScope.TOTP -> "totp_entries"
                            else -> null
                        }
                        if (table != null && newId > 0L) {
                            db.execSQL(
                                "UPDATE `$table` SET `groupId` = ? WHERE `groupId` = ?",
                                arrayOf<Any>(newId, g.id)
                            )
                        }
                    }
                }

                // 6) 暂存表已无用，删除
                db.execSQL("DROP TABLE `vault_groups_v6`")
            }
        }

        /**
         * v7→v8：索引补齐（分域过滤与标签联接加速）。
         *
         * - 三张标签联接表补 `tagId` 索引（此前只有 `(xId, tagId)` 复合主键，按标签反查走全表扫描）；
         * - 四张条目表补 `groupId` 索引（首页/分组页按 groupId 过滤）。
         *
         * 索引名必须与 Room 默认命名 `index_<tableName>_<columnName>` 100% 一致，
         * 否则 Room 校验会认为索引不匹配而拒绝打开数据库。
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_account_tag_refs_tagId` ON `account_tag_refs` (`tagId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_tag_refs_tagId` ON `ai_tag_refs` (`tagId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prompt_tag_refs_tagId` ON `prompt_tag_refs` (`tagId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_account_entries_groupId` ON `account_entries` (`groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_config_entries_groupId` ON `ai_config_entries` (`groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prompt_entries_groupId` ON `prompt_entries` (`groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_totp_entries_groupId` ON `totp_entries` (`groupId`)")
            }
        }

        /**
         * v8→v9：回收站（软删除）。
         *
         * 四张条目表各加可空 `deletedAt`（ALTER，不重建不丢数据）：null = 活跃，
         * 非 null = 已进回收站（值为删除时刻，用于 30 天保留期判定）。
         * 同时补 `deletedAt` 索引，让「活跃列表」与「回收站列表」的过滤不走全表扫描。
         *
         * 列类型 / 索引名必须与 Entities.kt 100% 一致，否则 Room 校验会拒绝打开数据库。
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `account_entries` ADD COLUMN `deletedAt` INTEGER")
                db.execSQL("ALTER TABLE `ai_config_entries` ADD COLUMN `deletedAt` INTEGER")
                db.execSQL("ALTER TABLE `prompt_entries` ADD COLUMN `deletedAt` INTEGER")
                db.execSQL("ALTER TABLE `totp_entries` ADD COLUMN `deletedAt` INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_account_entries_deletedAt` ON `account_entries` (`deletedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_config_entries_deletedAt` ON `ai_config_entries` (`deletedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_prompt_entries_deletedAt` ON `prompt_entries` (`deletedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_totp_entries_deletedAt` ON `totp_entries` (`deletedAt`)")
            }
        }

        /**
         * v9→v10：敏感自定义字段 + 历史密码 + 2FA 备用恢复码。
         *
         * - `custom_fields.sensitive`：ALTER 加列，NOT NULL DEFAULT 0，存量字段一律非敏感；
         * - `password_history`：全新建表，FK 随账号级联删除，`accountId` 建索引；
         * - `totp_entries.recoveryCodes`：ALTER 加列，NOT NULL DEFAULT '[]'。
         *
         * 列类型 / NOT NULL / DEFAULT / 外键 / 索引名必须与 Entities.kt 100% 一致，
         * 否则 Room 校验会拒绝打开数据库。
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `custom_fields` ADD COLUMN `sensitive` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `password_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `accountId` INTEGER NOT NULL,
                        `password` TEXT NOT NULL,
                        `changedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`accountId`) REFERENCES `account_entries`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_password_history_accountId` ON `password_history` (`accountId`)")
                db.execSQL("ALTER TABLE `totp_entries` ADD COLUMN `recoveryCodes` TEXT NOT NULL DEFAULT '[]'")
            }
        }
    }
}
