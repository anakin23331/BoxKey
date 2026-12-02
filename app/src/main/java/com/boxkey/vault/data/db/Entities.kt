package com.boxkey.vault.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import androidx.room.TypeConverter
import org.json.JSONArray

/* ============ 原有实体（账号 / AI 配置 v3） ============ */

@Entity(tableName = "account_entries", indices = [Index("groupId"), Index("deletedAt")])
data class AccountEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val username: String,
    val password: String,
    val email: String? = null,
    val phone: String? = null,
    val websiteUrl: String? = null,
    val notes: String? = null,
    /** 所属分组（v6）；null = 未分组。 */
    val groupId: Long? = null,
    val pinned: Boolean = false,
    val lastUsedAt: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** 回收站软删除时间戳（v9）；null = 活跃，非 null = 在回收站。 */
    val deletedAt: Long? = null
)

/** 账号自定义字段：适配不同平台的差异化需要（安全问题/恢复码/会员 ID 等）。 */
@Entity(
    tableName = "custom_fields",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntry::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("accountId")]
)
data class CustomField(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long = 0,
    val name: String,
    val value: String,
    /** 是否敏感字段（v10）：敏感值在 UI 中默认遮蔽显示。 */
    @ColumnInfo(defaultValue = "0")
    val sensitive: Boolean = false
)

/** 账号历史密码（v10）：每次修改密码时保留上一版，最多保留固定条数（由仓库层裁剪）。 */
@Entity(
    tableName = "password_history",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntry::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("accountId")]
)
data class PasswordHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long = 0,
    val password: String,
    val changedAt: Long
)

@Entity(tableName = "ai_config_entries", indices = [Index("groupId"), Index("deletedAt")])
data class AiConfigEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val baseUrl: String,
    val notes: String? = null,
    /** 所属分组（v6）；null = 未分组。 */
    val groupId: Long? = null,
    val pinned: Boolean = false,
    val lastTestedAt: Long? = null,
    val lastTestStatus: String? = null,
    val lastUsedAt: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** 回收站软删除时间戳（v9）；null = 活跃，非 null = 在回收站。 */
    val deletedAt: Long? = null
)

/** AI 平台的 API Key：一个配置多个 Key，name 标注用途（如「主力」「写代码专用」）。 */
@Entity(
    tableName = "ai_keys",
    foreignKeys = [
        ForeignKey(
            entity = AiConfigEntry::class,
            parentColumns = ["id"],
            childColumns = ["aiConfigId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("aiConfigId")]
)
data class AiKey(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val aiConfigId: Long = 0,
    val name: String,
    val apiKey: String,
    @ColumnInfo(defaultValue = "[]")
    val models: List<String> = emptyList()
)

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class Tag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

@Entity(tableName = "account_tag_refs", primaryKeys = ["accountId", "tagId"], indices = [Index("tagId")])
data class AccountTagRef(val accountId: Long, val tagId: Long)

@Entity(tableName = "ai_tag_refs", primaryKeys = ["aiConfigId", "tagId"], indices = [Index("tagId")])
data class AiTagRef(val aiConfigId: Long, val tagId: Long)

/** 模型 ID 列表 ↔ JSON 数组文本（Room TypeConverter）。 */
class ModelsConverter {
    @TypeConverter
    fun modelsToJson(models: List<String>): String {
        val arr = JSONArray()
        models.forEach { arr.put(it) }
        return arr.toString()
    }

    @TypeConverter
    fun jsonToModels(json: String): List<String> = try {
        val arr = JSONArray(json)
        List(arr.length()) { arr.getString(it) }
    } catch (e: Exception) {
        emptyList()
    }
}

/* ============ 关系投影 ============ */

data class AccountWithTags(
    @Embedded val entry: AccountEntry,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = AccountTagRef::class,
            parentColumn = "accountId",
            entityColumn = "tagId"
        )
    )
    val tags: List<Tag>
)

/** 详情投影：条目 + 标签 + 自定义字段。 */
data class AccountFull(
    @Embedded val entry: AccountEntry,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = AccountTagRef::class,
            parentColumn = "accountId",
            entityColumn = "tagId"
        )
    )
    val tags: List<Tag>,
    @Relation(parentColumn = "id", entityColumn = "accountId")
    val customFields: List<CustomField>,
    @Relation(parentColumn = "id", entityColumn = "accountId")
    val passwordHistory: List<PasswordHistory> = emptyList()
)

data class AiConfigWithTags(
    @Embedded val entry: AiConfigEntry,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = AiTagRef::class,
            parentColumn = "aiConfigId",
            entityColumn = "tagId"
        )
    )
    val tags: List<Tag>,
    @Relation(parentColumn = "id", entityColumn = "aiConfigId")
    val keys: List<AiKey>
)

/** 详情投影：配置 + 标签 + API Keys（各 Key 自带 models）。 */
data class AiConfigFull(
    @Embedded val entry: AiConfigEntry,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = AiTagRef::class,
            parentColumn = "aiConfigId",
            entityColumn = "tagId"
        )
    )
    val tags: List<Tag>,
    @Relation(parentColumn = "id", entityColumn = "aiConfigId")
    val keys: List<AiKey>
)


/* ============ 提示词（ADR-007，v4） ============ */

enum class PromptType {
    REGULAR, IMAGEGEN, CUSTOM;

    companion object {
        fun from(s: String): PromptType = entries.firstOrNull { it.name == s } ?: REGULAR
    }
}

@Entity(tableName = "prompt_entries", indices = [Index("groupId"), Index("deletedAt")])
data class PromptEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val type: String,            // PromptType.name
    val notes: String? = null,
    /** 所属分组（v6）；null = 未分组。 */
    val groupId: Long? = null,
    val pinned: Boolean = false,
    val lastUsedAt: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** 回收站软删除时间戳（v9）；null = 活跃，非 null = 在回收站。 */
    val deletedAt: Long? = null
)

/** 常规类型：多条命名提示词。 */
@Entity(
    tableName = "prompt_items",
    foreignKeys = [
        ForeignKey(
            entity = PromptEntry::class,
            parentColumns = ["id"],
            childColumns = ["promptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("promptId")]
)
data class PromptItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val promptId: Long = 0,
    val name: String,
    val content: String
)

/** 自定义类型：任意字段。 */
@Entity(
    tableName = "prompt_fields",
    foreignKeys = [
        ForeignKey(
            entity = PromptEntry::class,
            parentColumns = ["id"],
            childColumns = ["promptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("promptId")]
)
data class PromptField(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val promptId: Long = 0,
    val name: String,
    val value: String
)

/** 生图/自定义：图片示例（压缩 JPEG BLOB，最长边 1280px）。 */
@Entity(
    tableName = "prompt_images",
    foreignKeys = [
        ForeignKey(
            entity = PromptEntry::class,
            parentColumns = ["id"],
            childColumns = ["promptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("promptId")]
)
data class PromptImage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val promptId: Long = 0,
    val image: ByteArray,
    val sort: Int = 0
) {
    override fun equals(other: Any?): Boolean =
        other is PromptImage && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

@Entity(tableName = "prompt_tag_refs", primaryKeys = ["promptId", "tagId"], indices = [Index("tagId")])
data class PromptTagRef(val promptId: Long, val tagId: Long)

/** 详情投影：提示词条目 + 标签 + 命名提示词 + 字段 + 图片。 */
data class PromptFull(
    @Embedded val entry: PromptEntry,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = PromptTagRef::class,
            parentColumn = "promptId",
            entityColumn = "tagId"
        )
    )
    val tags: List<Tag>,
    @Relation(parentColumn = "id", entityColumn = "promptId")
    val items: List<PromptItem>,
    @Relation(parentColumn = "id", entityColumn = "promptId")
    val fields: List<PromptField>,
    @Relation(parentColumn = "id", entityColumn = "promptId")
    val images: List<PromptImage>
)

/**
 * 首页/列表用的**轻量提示词投影**（v8）：条目 + 三个子表计数，不触碰 `prompt_images.image`，
 * 因此不会把全部参考图 BLOB 解密读进内存（原 `PromptFull` 列表会）。
 */
data class PromptSummary(
    @Embedded val entry: PromptEntry,
    val itemCount: Int,
    val fieldCount: Int,
    val imageCount: Int
)


/* ============ 自动备份与服务器上传（ADR-008，v5） ============ */

/**
 * 单行配置表（id 恒为 1）。
 *
 * 之所以放在加密库里而不是 SharedPreferences：`serverToken` 是机密（能往你的备份目录写文件），
 * 必须与其它机密同等级保护（ADR-001）。
 *
 * 注意：**整库导入不会清空本表**——服务器配置属于"这台设备怎么备份"，不是用户数据，
 * 导入一份备份不应把服务器与令牌一起抹掉。
 */
@Entity(tableName = "backup_config")
data class BackupConfig(
    @PrimaryKey val id: Int = 1,
    /** 是否启用「每 7 天自动备份」（到期后在下一次主密码解锁时执行）。 */
    val autoEnabled: Boolean = false,
    /** 接收端点完整地址，如 https://backup.example.com/boxkey/upload。 */
    val serverUrl: String? = null,
    /** 端点访问令牌（Bearer）。 */
    val serverToken: String? = null,
    /** 最近一次**本地备份成功**的时间（7 天周期基准）。 */
    val lastSuccessAt: Long? = null,
    /** 最近一次尝试的时间（成功或失败都写）。 */
    val lastAttemptAt: Long? = null,
    /** 最近一次失败原因（本地或上传），成功时清空。 */
    val lastError: String? = null,
    /** 最近一次本地自动备份的文件名（供「重试上传」直接用，无需重新加密）。 */
    val lastFile: String? = null
)


/* ============ 分组与 2FA（v6 / v7 分域） ============ */

/** 分组所属域：账号 / AI 配置 / 提示词 / 2FA 各自完全独立，不共享。 */
enum class GroupScope(val label: String) {
    ACCOUNT("账号"),
    AI("AI 配置"),
    PROMPT("提示词"),
    TOTP("2FA");

    companion object {
        fun from(raw: String?): GroupScope =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ACCOUNT
    }
}

/**
 * 分组（v7）：**按域独立**——`(scope, name)` 唯一，不同域可各自拥有同名分组且互不冲突。
 * 排序按 sort 升序、同名兜底。
 */
@Entity(
    tableName = "vault_groups",
    indices = [Index(value = ["scope", "name"], unique = true)]
)
data class VaultGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scope: String = GroupScope.ACCOUNT.name,
    val name: String,
    val sort: Int = 0,
    val createdAt: Long = 0
)

/** TOTP 条目：secret 与其它机密同等级加密存放（随整库 SQLCipher 加密）。 */
@Entity(tableName = "totp_entries", indices = [Index("groupId"), Index("deletedAt")])
data class TotpEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val issuer: String,
    val account: String = "",
    val secret: String,
    val algorithm: String = "SHA1",
    val digits: Int = 6,
    val period: Int = 30,
    val groupId: Long? = null,
    val notes: String? = null,
    val pinned: Boolean = false,
    val lastUsedAt: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** 回收站软删除时间戳（v9）；null = 活跃，非 null = 在回收站。 */
    val deletedAt: Long? = null,
    /** 备用恢复码（v10），JSON 数组文本；旧数据默认为空数组。 */
    @ColumnInfo(defaultValue = "[]")
    val recoveryCodes: String = "[]"
)
