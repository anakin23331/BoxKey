package com.boxkey.vault.vault

import com.boxkey.vault.crypto.Kdf
import com.boxkey.vault.crypto.RecoveryCodeCodec
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.crypto.Wrap
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AccountTagRef
import com.boxkey.vault.data.db.AiConfigEntry
import com.boxkey.vault.data.db.AiKey
import com.boxkey.vault.data.db.AiTagRef
import com.boxkey.vault.data.db.BoxKeyDatabase
import com.boxkey.vault.data.db.CustomField
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.PasswordHistory
import com.boxkey.vault.data.db.PromptEntry
import com.boxkey.vault.data.db.PromptField
import com.boxkey.vault.data.db.PromptImage
import com.boxkey.vault.data.db.PromptItem
import com.boxkey.vault.data.db.PromptTagRef
import com.boxkey.vault.data.db.Tag
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.data.db.VaultGroup
import androidx.room.withTransaction
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * `.boxkey` 备份的载荷编解码与导入导出（ADR-003；自动备份与上传见 ADR-008）。
 *
 * 分工：[BackupEnvelope] 负责信封（KDF/加密/校验，纯 JVM 可测），本类负责**载荷**——
 * 把加密库里的三类条目读成 JSON，以及整库替换 / 合并两种导入方式。
 *
 * 两条产出路径共用同一份载荷与同一个信封格式：
 * - [export]（手动，需输入主密码，每次新鲜盐）
 * - [exportWithKek]（自动，复用库内 KDF 参数与解锁时的 KEK）
 */
class BackupManager(private val db: BoxKeyDatabase) {

    /** 导入模式（v0.13）：默认整库覆盖，保持老调用零破坏。 */
    enum class ImportMode {
        /** 整库覆盖：清空现有金库全部数据后恢复备份。 */
        OVERWRITE,

        /** 合并导入：保留现有金库数据，按去重指纹跳过已存在条目，仅补入新增项。 */
        MERGE
    }

    data class ImportSummary(
        val accounts: Int,
        val aiConfigs: Int,
        val prompts: Int,
        val totps: Int = 0,
        val skipped: Int = 0
    )

    // ---------- 导出 ----------

    /**
     * 手动导出：每次新鲜随机盐 + 主密码派生 KEK（ADR-003 原行为）。
     *
     * [includePromptImages] 默认 true，与历史行为完全一致；设为 false 时走「精简备份」，
     * 不把提示词参考图（BLOB）写进载荷，用于把备份压回 32 MiB 上传/导入上限以内。
     */
    suspend fun export(password: String, includePromptImages: Boolean = true): String {
        val payload = buildPayload(includePromptImages)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val chars = password.toCharArray()
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        return try {
            BackupEnvelope.sealWithPassword(
                payloadUtf8 = payloadBytes,
                password = chars,
                salt = salt
            )
        } finally {
            // 明文载荷与密码字符都是本函数分配的一次性缓冲，用完立刻擦除
            chars.fill('\u0000')
            payloadBytes.fill(0)
        }
    }

    /**
     * 自动备份（ADR-008）：用解锁时派生的 KEK 直接封装，盐与迭代次数复用库内 KDF 参数。
     * 不接触主密码，产物格式与 [export] 完全一致 —— 恢复流程不变。
     *
     * [includePromptImages] 语义同 [export]：默认 true 保持老行为，false 时产出精简备份。
     */
    suspend fun exportWithKek(
        kek: ByteArray,
        salt: ByteArray,
        iterations: Int,
        includePromptImages: Boolean = true
    ): String {
        val payloadBytes = buildPayload(includePromptImages).toByteArray(Charsets.UTF_8)
        return try {
            BackupEnvelope.seal(
                payloadUtf8 = payloadBytes,
                kek = kek,
                salt = salt,
                iterations = iterations
            )
        } finally {
            // 明文载荷（含全部账号/密钥）用后即擦，不留给 GC
            payloadBytes.fill(0)
        }
    }

    private suspend fun buildPayload(includePromptImages: Boolean): String {
        val accountDao = db.accountDao()
        val fieldDao = db.customFieldDao()
        val aiDao = db.aiConfigDao()
        val keyDao = db.aiKeyDao()

        // 分组（v7 分域）：导出 scope + name + sort，条目里只写 groupName。
        // 「条目所在数组」本身已确定域（accounts→账号 …），所以 groupName 无需带 scope 也不会串域。
        val groupList = db.groupDao().getAll()
        val groupIdToName: Map<Long, String> = groupList.associate { it.id to it.name }
        val groups = JSONArray()
        groupList.forEach { g ->
            groups.put(JSONObject().put("scope", g.scope).put("name", g.name).put("sort", g.sort))
        }

        val accounts = JSONArray()
        accountDao.observeAll("").first().forEach { w ->
            val fs = JSONArray()
            db.customFieldDao().allOf(w.entry.id).forEach { f ->
                fs.put(
                    JSONObject()
                        .put("name", f.name)
                        .put("value", f.value)
                        .put("sensitive", f.sensitive)
                )
            }
            val history = JSONArray()
            db.passwordHistoryDao().allOf(w.entry.id).forEach { h ->
                history.put(
                    JSONObject()
                        .put("password", h.password)
                        .put("changedAt", h.changedAt)
                )
            }
            accounts.put(
                JSONObject()
                    .put("title", w.entry.title)
                    .put("username", w.entry.username)
                    .put("password", w.entry.password)
                    .put("email", w.entry.email)
                    .put("phone", w.entry.phone)
                    .put("websiteUrl", w.entry.websiteUrl)
                    .put("notes", w.entry.notes)
                    .put("pinned", w.entry.pinned)
                    .put("tags", JSONArray(w.tags.map { it.name }))
                    .put("customFields", fs)
                    .put("passwordHistory", history)
                    .put("createdAt", w.entry.createdAt)
                    .put("updatedAt", w.entry.updatedAt)
                    .put("lastUsedAt", w.entry.lastUsedAt)
                    .putGroupName(w.entry.groupId, groupIdToName)
            )
        }

        val aiConfigs = JSONArray()
        aiDao.observeAll("").first().forEach { w ->
            val ks = JSONArray()
            keyDao.allOf(w.entry.id).forEach { k ->
                ks.put(
                    JSONObject()
                        .put("name", k.name)
                        .put("apiKey", k.apiKey)
                        .put("models", JSONArray(k.models))
                )
            }
            aiConfigs.put(
                JSONObject()
                    .put("title", w.entry.title)
                    .put("baseUrl", w.entry.baseUrl)
                    .put("notes", w.entry.notes)
                    .put("pinned", w.entry.pinned)
                    .put("tags", JSONArray(w.tags.map { it.name }))
                    .put("keys", ks)
                    .put("createdAt", w.entry.createdAt)
                    .put("updatedAt", w.entry.updatedAt)
                    .put("lastUsedAt", w.entry.lastUsedAt)
                    .putGroupName(w.entry.groupId, groupIdToName)
            )
        }

        val prompts = JSONArray()
        db.promptDao().observeAll("").first().forEach { w ->
            val items = JSONArray()
            w.items.forEach { i -> items.put(JSONObject().put("name", i.name).put("content", i.content)) }
            val fields = JSONArray()
            w.fields.forEach { f -> fields.put(JSONObject().put("name", f.name).put("value", f.value)) }
            val imgs = JSONArray()
            // 精简备份：直接留空数组，绝不 Base64 编码 BLOB（图片本身就是体积大头）
            if (includePromptImages) {
                w.images.sortedBy { it.sort }.forEach { img ->
                    imgs.put(Base64.getEncoder().encodeToString(img.image))
                }
            }
            prompts.put(
                JSONObject()
                    .put("title", w.entry.title)
                    .put("type", w.entry.type)
                    .put("notes", w.entry.notes)
                    .put("pinned", w.entry.pinned)
                    .put("tags", JSONArray(w.tags.map { it.name }))
                    .put("items", items)
                    .put("fields", fields)
                    .put("images", imgs)
                    .put("createdAt", w.entry.createdAt)
                    .put("updatedAt", w.entry.updatedAt)
                    .put("lastUsedAt", w.entry.lastUsedAt)
                    .putGroupName(w.entry.groupId, groupIdToName)
            )
        }

        // 2FA（v6）：secret 随整库加密后再次被信封加密；分组同样只写 groupName。
        val totps = JSONArray()
        db.totpDao().observeAll("").first().forEach { t ->
            val recoveryCodes = JSONArray()
            RecoveryCodeCodec.decode(t.recoveryCodes).forEach { item ->
                recoveryCodes.put(
                    JSONObject()
                        .put("code", item.code)
                        .put("used", item.used)
                )
            }
            totps.put(
                JSONObject()
                    .put("issuer", t.issuer)
                    .put("account", t.account)
                    .put("secret", t.secret)
                    .put("algorithm", t.algorithm)
                    .put("digits", t.digits)
                    .put("period", t.period)
                    .put("recoveryCodes", recoveryCodes)
                    .put("notes", t.notes)
                    .put("pinned", t.pinned)
                    .put("createdAt", t.createdAt)
                    .put("updatedAt", t.updatedAt)
                    .put("lastUsedAt", t.lastUsedAt)
                    .putGroupName(t.groupId, groupIdToName)
            )
        }

        val root = JSONObject()
            .put("format", FORMAT)
            .put("schemaVersion", PAYLOAD_VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("groups", groups)
            .put("accounts", accounts)
            .put("aiConfigs", aiConfigs)
            .put("prompts", prompts)
            .put("totps", totps)
        // 精简备份标记：老导入器直接忽略未知键，新导入器可据此提示「本份备份不含参考图」
        if (!includePromptImages) root.put("imagesOmitted", true)
        // 不缩进：备份常含 Base64 图片，缩进会显著增大文件体积（v8）
        return root.toString()
    }

    /**
     * 估算当前库内未删除提示词参考图的总字节数（供设置页决定是否开启精简备份）。
     *
     * 走与导出相同的 `promptDao.observeAll("")` 查询，
     * 因此统计口径与真正会写进备份的图片完全一致（不含软删除条目）。
     */
    suspend fun estimatePromptImageBytes(): Long =
        db.promptDao().observeAll("").first()
            .sumOf { full -> full.images.sumOf { it.image.size.toLong() } }

    /** 有分组时写 groupName，未分组则省略该键（避免 JSON null 在 Android optString 下变成 "null"）。 */
    private fun JSONObject.putGroupName(groupId: Long?, groupIdToName: Map<Long, String>): JSONObject {
        val name = groupId?.let { groupIdToName[it] }
        if (!name.isNullOrBlank()) put("groupName", name)
        return this
    }

    /** 取可选字符串字段：缺省 / JSON null → null；否则 toString 后 trim。 */
    private fun JSONObject.optTrimmed(name: String): String? {
        val raw = opt(name)
        if (raw == null || raw == JSONObject.NULL) return null
        return raw.toString().trim()
    }

    // ---------- 导入 ----------

    /** 解密并解析备份，返回载荷 JSON；信封层错误原样抛出（ADR-003 语义未变）。 */
    fun decryptPayload(envelopeJson: String, password: String): JSONObject {
        val chars = password.toCharArray()
        val plain = try {
            BackupEnvelope.openWithPassword(envelopeJson, chars)
        } finally {
            // 密码字符副本由本函数分配，交还给信封层后立即擦除（信封内部不擦入参）
            chars.fill('\u0000')
        }
        val obj = try {
            // 解出的明文载荷只用于构造 String/JSONObject，转换完立即清零
            JSONObject(String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupEnvelope.BadFormatException("备份文件内容无法解析：${e.message}")
        } finally {
            plain.fill(0)
        }
        // v8：信封合法不代表载荷是本应用的备份，format 不符一律按坏文件处理
        if (obj.optString("format") != FORMAT) {
            throw BackupEnvelope.BadFormatException("不是有效的密盒备份文件")
        }
        return obj
    }

    /**
     * 导入备份。[mode] 默认 [ImportMode.OVERWRITE]（整库替换），保持老调用零改动；
     * [ImportMode.MERGE] 则保留现有数据，仅补入备份中尚未存在的条目。
     */
    suspend fun import(
        payload: JSONObject,
        mode: ImportMode = ImportMode.OVERWRITE
    ): ImportSummary = db.withTransaction {
        // v8：先校验载荷再动任何数据——否则异常/空 JSON 会先把整库清空再失败
        if (payload.optString("format") != FORMAT) {
            throw BackupEnvelope.BadFormatException("备份文件格式无效，未改动现有数据")
        }
        when (mode) {
            ImportMode.OVERWRITE -> importOverwrite(payload)
            ImportMode.MERGE -> importMerge(payload)
        }
    }

    /** 整库替换：清空全部用户数据后按备份重建（ADR-003 原行为 + v0.13 时间戳保留）。 */
    private suspend fun importOverwrite(payload: JSONObject): ImportSummary {
        val accountDao = db.accountDao()
        val fieldDao = db.customFieldDao()
        val aiDao = db.aiConfigDao()
        val keyDao = db.aiKeyDao()
        val tagDao = db.tagDao()
        val totpDao = db.totpDao()
        val groupDao = db.groupDao()
        // 本次导入的兜底时间戳：老备份缺 createdAt/updatedAt 时统一用它（v0.13 起优先还原备份内时间）
        val now = System.currentTimeMillis()

        // 清空（顺序：子表/联接表在前；backup_config 不清，ADR-008）
        db.passwordHistoryDao().clearAll()
        fieldDao.clearAll()
        keyDao.clearAll()
        accountDao.clearAllRefs()
        db.aiConfigDao().clearAllRefs()
        aiDao.clearAll()
        accountDao.clearAll()
        val promptDao = db.promptDao()
        promptDao.clearAllItems()
        promptDao.clearAllFields()
        promptDao.clearAllImages()
        promptDao.clearAllRefs()
        promptDao.clearAll()
        totpDao.clearAll()
        groupDao.clearAll()
        tagDao.clearAll()

        // 分组先恢复（v7 分域）：(scope, name) → id。新备份每条分组自带 scope；
        // 旧 v6 备份没有 scope 字段，只暂存 名称→sort，等恢复条目时按条目自身所属域按需建组。
        val importer = GroupImporter()
        val groups = payload.optJSONArray("groups") ?: JSONArray()
        for (i in 0 until groups.length()) {
            val o = groups.getJSONObject(i)
            val name = o.optTrimmed("name") ?: continue
            if (name.isEmpty()) continue
            val sort = o.optInt("sort", 0)
            val scopeRaw = o.optTrimmed("scope")
            if (scopeRaw == null) {
                // 旧 v6 共享分组：当时不区分域，具体落到哪个域由引用它的条目决定
                if (!importer.legacySort.containsKey(name)) importer.legacySort[name] = sort
                continue
            }
            val scope = GroupScope.from(scopeRaw)
            val key = scope.name to name
            if (importer.groupKeyToId.containsKey(key)) continue
            val inserted = groupDao.insert(
                VaultGroup(
                    scope = scope.name,
                    name = name,
                    sort = sort,
                    createdAt = System.currentTimeMillis()
                )
            )
            val id = if (inserted > 0L) inserted else groupDao.getByScopeAndName(scope.name, name)?.id
            if (id != null && id > 0L) importer.groupKeyToId[key] = id
        }

        val accounts = payload.optJSONArray("accounts") ?: JSONArray()
        for (i in 0 until accounts.length()) {
            val o = accounts.getJSONObject(i)
            val ts = BackupPayloadHelper.resolveTimestamps(o, now)
            val entryId = accountDao.upsert(
                AccountEntry(
                    title = o.getString("title"),
                    username = o.optString("username"),
                    password = o.optString("password"),
                    email = o.optString("email").ifEmpty { null },
                    phone = o.optString("phone").ifEmpty { null },
                    websiteUrl = o.optString("websiteUrl").ifEmpty { null },
                    notes = o.optString("notes").ifEmpty { null },
                    groupId = resolveGroupId(GroupScope.ACCOUNT, o, importer),
                    pinned = o.optBoolean("pinned"),
                    lastUsedAt = ts.lastUsedAt,
                    createdAt = ts.createdAt,
                    updatedAt = ts.updatedAt
                )
            )
            val fs = o.optJSONArray("customFields") ?: JSONArray()
            for (j in 0 until fs.length()) {
                val f = fs.getJSONObject(j)
                fieldDao.insertAll(
                    listOf(
                        CustomField(
                            accountId = entryId,
                            name = f.getString("name"),
                            value = f.getString("value"),
                            sensitive = f.optBoolean("sensitive", false)
                        )
                    )
                )
            }
            restorePasswordHistory(entryId, o, now)
            resolveTags(o).forEach { name ->
                tagDao.insert(Tag(name = name))
                accountDao.addRefs(listOf(AccountTagRef(entryId, tagDao.getByName(name)!!.id)))
            }
        }

        val aiConfigs = payload.optJSONArray("aiConfigs") ?: JSONArray()
        for (i in 0 until aiConfigs.length()) {
            val o = aiConfigs.getJSONObject(i)
            val ts = BackupPayloadHelper.resolveTimestamps(o, now)
            val entryId = aiDao.upsert(
                AiConfigEntry(
                    title = o.getString("title"),
                    baseUrl = o.getString("baseUrl"),
                    notes = o.optString("notes").ifEmpty { null },
                    groupId = resolveGroupId(GroupScope.AI, o, importer),
                    pinned = o.optBoolean("pinned"),
                    lastUsedAt = ts.lastUsedAt,
                    createdAt = ts.createdAt,
                    updatedAt = ts.updatedAt
                )
            )
            val ks = o.optJSONArray("keys") ?: JSONArray()
            for (j in 0 until ks.length()) {
                val k = ks.getJSONObject(j)
                val models = mutableListOf<String>()
                val ma = k.optJSONArray("models") ?: JSONArray()
                for (x in 0 until ma.length()) models.add(ma.getString(x))
                keyDao.insertAll(
                    listOf(
                        AiKey(
                            aiConfigId = entryId,
                            name = k.getString("name"),
                            apiKey = k.getString("apiKey"),
                            models = models
                        )
                    )
                )
            }
            resolveTags(o).forEach { name ->
                tagDao.insert(Tag(name = name))
                db.aiConfigDao().addRefs(listOf(AiTagRef(entryId, tagDao.getByName(name)!!.id)))
            }
        }

        val prompts = payload.optJSONArray("prompts") ?: JSONArray()
        for (i in 0 until prompts.length()) {
            val o = prompts.getJSONObject(i)
            val ts = BackupPayloadHelper.resolveTimestamps(o, now)
            val promptId = db.promptDao().upsert(
                PromptEntry(
                    title = o.getString("title"),
                    type = o.optString("type", PromptTypeFallback),
                    notes = o.optString("notes").ifEmpty { null },
                    groupId = resolveGroupId(GroupScope.PROMPT, o, importer),
                    pinned = o.optBoolean("pinned"),
                    lastUsedAt = ts.lastUsedAt,
                    createdAt = ts.createdAt,
                    updatedAt = ts.updatedAt
                )
            )
            val its = o.optJSONArray("items") ?: JSONArray()
            for (j in 0 until its.length()) {
                val it2 = its.getJSONObject(j)
                db.promptDao().insertItems(listOf(PromptItem(promptId = promptId, name = it2.getString("name"), content = it2.getString("content"))))
            }
            val fs = o.optJSONArray("fields") ?: JSONArray()
            for (j in 0 until fs.length()) {
                val f = fs.getJSONObject(j)
                db.promptDao().insertFields(listOf(PromptField(promptId = promptId, name = f.getString("name"), value = f.getString("value"))))
            }
            val imgs = o.optJSONArray("images") ?: JSONArray()
            for (j in 0 until imgs.length()) {
                val bytes = Base64.getDecoder().decode(imgs.getString(j))
                db.promptDao().insertImages(listOf(PromptImage(promptId = promptId, image = bytes, sort = j)))
            }
            val ptags = o.optJSONArray("tags") ?: JSONArray()
            for (j in 0 until ptags.length()) {
                val name = ptags.getString(j)
                tagDao.insert(Tag(name = name))
                db.promptDao().addRefs(listOf(PromptTagRef(promptId, tagDao.getByName(name)!!.id)))
            }
        }

        // 2FA（v6）：旧备份没有 "totps" 键时按空数组处理。
        val totps = payload.optJSONArray("totps") ?: JSONArray()
        for (i in 0 until totps.length()) {
            val o = totps.getJSONObject(i)
            val ts = BackupPayloadHelper.resolveTimestamps(o, now)
            totpDao.upsert(
                TotpEntry(
                    issuer = o.optString("issuer"),
                    account = o.optString("account"),
                    secret = o.optString("secret"),
                    algorithm = o.optString("algorithm", "SHA1").ifEmpty { "SHA1" },
                    digits = o.optInt("digits", 6),
                    period = o.optInt("period", 30),
                    groupId = resolveGroupId(GroupScope.TOTP, o, importer),
                    notes = o.optString("notes").ifEmpty { null },
                    pinned = o.optBoolean("pinned"),
                    lastUsedAt = ts.lastUsedAt,
                    createdAt = ts.createdAt,
                    updatedAt = ts.updatedAt,
                    recoveryCodes = readRecoveryCodes(o)
                )
            )
        }

        // 旧 v6 备份里没被任何条目引用的空分组：补入账号域（默认域），保证分组名不丢。
        importer.legacySort.forEach { (name, sort) ->
            if (name in importer.legacyUsed) return@forEach
            val inserted = groupDao.insert(
                VaultGroup(
                    scope = GroupScope.ACCOUNT.name,
                    name = name,
                    sort = sort,
                    createdAt = System.currentTimeMillis()
                )
            )
            val id = if (inserted > 0L) inserted else groupDao.getByScopeAndName(GroupScope.ACCOUNT.name, name)?.id
            if (id != null && id > 0L) {
                importer.groupKeyToId[GroupScope.ACCOUNT.name to name] = id
            }
        }

        return ImportSummary(
            accounts = accounts.length(),
            aiConfigs = aiConfigs.length(),
            prompts = prompts.length(),
            totps = totps.length()
        )
    }

    /**
     * 合并导入：**绝不清空现有数据**，按去重指纹跳过已存在条目（含同一份备份内的重复项），
     * 仅把真正新增的条目连同子表 / 标签写入；分组只补缺，不覆盖用户已有排序。
     */
    private suspend fun importMerge(payload: JSONObject): ImportSummary {
        val accountDao = db.accountDao()
        val fieldDao = db.customFieldDao()
        val aiDao = db.aiConfigDao()
        val keyDao = db.aiKeyDao()
        val tagDao = db.tagDao()
        val totpDao = db.totpDao()
        val promptDao = db.promptDao()
        val now = System.currentTimeMillis()

        // 现有指纹集：先装入库内全部活跃条目；本次备份里成功插入的新条目也立即加入，天然去重
        val accountKeys = accountDao.observeAll("").first().mapTo(mutableSetOf()) {
            BackupPayloadHelper.accountKey(it.entry.title, it.entry.username, it.entry.password)
        }
        val aiKeys = aiDao.observeAll("").first().mapTo(mutableSetOf()) {
            BackupPayloadHelper.aiConfigKey(
                title = it.entry.title,
                baseUrl = it.entry.baseUrl,
                keys = it.keys.map { k -> k.apiKey }
            )
        }
        val promptKeys = promptDao.observeAll("").first().mapTo(mutableSetOf()) {
            BackupPayloadHelper.promptKey(
                title = it.entry.title,
                type = it.entry.type,
                items = it.items.map { i -> i.name to i.content },
                fields = it.fields.map { f -> f.name to f.value }
            )
        }
        val totpKeys = totpDao.observeAll("").first().mapTo(mutableSetOf()) {
            BackupPayloadHelper.totpKey(it.issuer, it.account, it.secret)
        }

        // 分组只补缺：已存在直接复用其 id（不动用户拖拽排序），缺失才追加到该域末尾。
        val groupKeyToId = mutableMapOf<Pair<String, String>, Long>()
        val legacySort = mutableMapOf<String, Int>()
        val legacyUsed = mutableSetOf<String>()
        val groups = payload.optJSONArray("groups") ?: JSONArray()
        for (i in 0 until groups.length()) {
            val o = groups.getJSONObject(i)
            val name = o.optTrimmed("name") ?: continue
            if (name.isEmpty()) continue
            val scopeRaw = o.optTrimmed("scope")
            if (scopeRaw == null) {
                // 旧 v6 共享分组：等条目引用时按条目所属域补建
                if (!legacySort.containsKey(name)) legacySort[name] = o.optInt("sort", 0)
                continue
            }
            mergeGroup(GroupScope.from(scopeRaw), name, now, groupKeyToId)
        }

        var accountAdded = 0
        var aiAdded = 0
        var promptAdded = 0
        var totpAdded = 0
        var skipped = 0

        val accounts = payload.optJSONArray("accounts") ?: JSONArray()
        for (i in 0 until accounts.length()) {
            val o = accounts.getJSONObject(i)
            val fingerprint = BackupPayloadHelper.accountKey(
                title = o.optString("title"),
                username = o.optString("username"),
                password = o.optString("password")
            )
            if (!accountKeys.add(fingerprint)) {
                skipped++
                continue
            }
            val ts = BackupPayloadHelper.resolveTimestamps(o, now)
            val entryId = accountDao.upsert(
                AccountEntry(
                    title = o.getString("title"),
                    username = o.optString("username"),
                    password = o.optString("password"),
                    email = o.optString("email").ifEmpty { null },
                    phone = o.optString("phone").ifEmpty { null },
                    websiteUrl = o.optString("websiteUrl").ifEmpty { null },
                    notes = o.optString("notes").ifEmpty { null },
                    groupId = resolveMergeGroupId(GroupScope.ACCOUNT, o, now, legacySort, legacyUsed, groupKeyToId),
                    pinned = o.optBoolean("pinned"),
                    lastUsedAt = ts.lastUsedAt,
                    createdAt = ts.createdAt,
                    updatedAt = ts.updatedAt
                )
            )
            val fs = o.optJSONArray("customFields") ?: JSONArray()
            for (j in 0 until fs.length()) {
                val f = fs.getJSONObject(j)
                fieldDao.insertAll(
                    listOf(
                        CustomField(
                            accountId = entryId,
                            name = f.getString("name"),
                            value = f.getString("value"),
                            sensitive = f.optBoolean("sensitive", false)
                        )
                    )
                )
            }
            restorePasswordHistory(entryId, o, now)
            resolveTags(o).forEach { name ->
                tagDao.insert(Tag(name = name))
                accountDao.addRefs(listOf(AccountTagRef(entryId, tagDao.getByName(name)!!.id)))
            }
            accountAdded++
        }

        val aiConfigs = payload.optJSONArray("aiConfigs") ?: JSONArray()
        for (i in 0 until aiConfigs.length()) {
            val o = aiConfigs.getJSONObject(i)
            val ks = o.optJSONArray("keys") ?: JSONArray()
            val apiKeys = mutableListOf<String>()
            for (j in 0 until ks.length()) apiKeys.add(ks.getJSONObject(j).optString("apiKey"))
            val fingerprint = BackupPayloadHelper.aiConfigKey(
                title = o.optString("title"),
                baseUrl = o.optString("baseUrl"),
                keys = apiKeys
            )
            if (!aiKeys.add(fingerprint)) {
                skipped++
                continue
            }
            val ts = BackupPayloadHelper.resolveTimestamps(o, now)
            val entryId = aiDao.upsert(
                AiConfigEntry(
                    title = o.getString("title"),
                    baseUrl = o.getString("baseUrl"),
                    notes = o.optString("notes").ifEmpty { null },
                    groupId = resolveMergeGroupId(GroupScope.AI, o, now, legacySort, legacyUsed, groupKeyToId),
                    pinned = o.optBoolean("pinned"),
                    lastUsedAt = ts.lastUsedAt,
                    createdAt = ts.createdAt,
                    updatedAt = ts.updatedAt
                )
            )
            for (j in 0 until ks.length()) {
                val k = ks.getJSONObject(j)
                val models = mutableListOf<String>()
                val ma = k.optJSONArray("models") ?: JSONArray()
                for (x in 0 until ma.length()) models.add(ma.getString(x))
                keyDao.insertAll(
                    listOf(
                        AiKey(
                            aiConfigId = entryId,
                            name = k.getString("name"),
                            apiKey = k.getString("apiKey"),
                            models = models
                        )
                    )
                )
            }
            resolveTags(o).forEach { name ->
                tagDao.insert(Tag(name = name))
                aiDao.addRefs(listOf(AiTagRef(entryId, tagDao.getByName(name)!!.id)))
            }
            aiAdded++
        }

        val prompts = payload.optJSONArray("prompts") ?: JSONArray()
        for (i in 0 until prompts.length()) {
            val o = prompts.getJSONObject(i)
            val itemPairs = mutableListOf<Pair<String, String>>()
            val its = o.optJSONArray("items") ?: JSONArray()
            for (j in 0 until its.length()) {
                val it2 = its.getJSONObject(j)
                itemPairs.add(it2.optString("name") to it2.optString("content"))
            }
            val fieldPairs = mutableListOf<Pair<String, String>>()
            val fs = o.optJSONArray("fields") ?: JSONArray()
            for (j in 0 until fs.length()) {
                val f = fs.getJSONObject(j)
                fieldPairs.add(f.optString("name") to f.optString("value"))
            }
            val fingerprint = BackupPayloadHelper.promptKey(
                title = o.optString("title"),
                type = o.optString("type", PromptTypeFallback),
                items = itemPairs,
                fields = fieldPairs
            )
            if (!promptKeys.add(fingerprint)) {
                skipped++
                continue
            }
            val ts = BackupPayloadHelper.resolveTimestamps(o, now)
            val promptId = promptDao.upsert(
                PromptEntry(
                    title = o.getString("title"),
                    type = o.optString("type", PromptTypeFallback),
                    notes = o.optString("notes").ifEmpty { null },
                    groupId = resolveMergeGroupId(GroupScope.PROMPT, o, now, legacySort, legacyUsed, groupKeyToId),
                    pinned = o.optBoolean("pinned"),
                    lastUsedAt = ts.lastUsedAt,
                    createdAt = ts.createdAt,
                    updatedAt = ts.updatedAt
                )
            )
            itemPairs.forEach { (name, content) ->
                promptDao.insertItems(listOf(PromptItem(promptId = promptId, name = name, content = content)))
            }
            fieldPairs.forEach { (name, value) ->
                promptDao.insertFields(listOf(PromptField(promptId = promptId, name = name, value = value)))
            }
            val imgs = o.optJSONArray("images") ?: JSONArray()
            for (j in 0 until imgs.length()) {
                val bytes = Base64.getDecoder().decode(imgs.getString(j))
                promptDao.insertImages(listOf(PromptImage(promptId = promptId, image = bytes, sort = j)))
            }
            val ptags = o.optJSONArray("tags") ?: JSONArray()
            for (j in 0 until ptags.length()) {
                val name = ptags.getString(j)
                tagDao.insert(Tag(name = name))
                promptDao.addRefs(listOf(PromptTagRef(promptId, tagDao.getByName(name)!!.id)))
            }
            promptAdded++
        }

        val totps = payload.optJSONArray("totps") ?: JSONArray()
        for (i in 0 until totps.length()) {
            val o = totps.getJSONObject(i)
            val fingerprint = BackupPayloadHelper.totpKey(
                issuer = o.optString("issuer"),
                account = o.optString("account"),
                secret = o.optString("secret")
            )
            if (!totpKeys.add(fingerprint)) {
                skipped++
                continue
            }
            val ts = BackupPayloadHelper.resolveTimestamps(o, now)
            totpDao.upsert(
                TotpEntry(
                    issuer = o.optString("issuer"),
                    account = o.optString("account"),
                    secret = o.optString("secret"),
                    algorithm = o.optString("algorithm", "SHA1").ifEmpty { "SHA1" },
                    digits = o.optInt("digits", 6),
                    period = o.optInt("period", 30),
                    groupId = resolveMergeGroupId(GroupScope.TOTP, o, now, legacySort, legacyUsed, groupKeyToId),
                    notes = o.optString("notes").ifEmpty { null },
                    pinned = o.optBoolean("pinned"),
                    lastUsedAt = ts.lastUsedAt,
                    createdAt = ts.createdAt,
                    updatedAt = ts.updatedAt,
                    recoveryCodes = readRecoveryCodes(o)
                )
            )
            totpAdded++
        }

        // 旧 v6 备份里没被任何条目引用的空分组：补入账号域，保证分组名不丢（已有分组不动）。
        legacySort.forEach { (name, _) ->
            if (name in legacyUsed) return@forEach
            mergeGroup(GroupScope.ACCOUNT, name, now, groupKeyToId)
        }

        return ImportSummary(
            accounts = accountAdded,
            aiConfigs = aiAdded,
            prompts = promptAdded,
            totps = totpAdded,
            skipped = skipped
        )
    }

    /**
     * 合并导入的分组补缺：`(scope, name)` 已存在直接复用 id；缺失才追加到该域末尾
     * （`maxSort + 1`），绝不改动用户已有分组的拖拽排序。
     */
    private suspend fun mergeGroup(
        scope: GroupScope,
        name: String,
        now: Long,
        groupKeyToId: MutableMap<Pair<String, String>, Long>
    ): Long? {
        val key = scope.name to name
        groupKeyToId[key]?.let { return it }
        val dao = db.groupDao()
        val existing = dao.getByScopeAndName(scope.name, name)
        val id: Long? = if (existing != null) {
            existing.id
        } else {
            val sort = (dao.maxSort(scope.name) ?: -1) + 1
            val inserted = dao.insert(
                VaultGroup(scope = scope.name, name = name, sort = sort, createdAt = now)
            )
            if (inserted > 0L) inserted else dao.getByScopeAndName(scope.name, name)?.id
        }
        if (id != null && id > 0L) {
            groupKeyToId[key] = id
            return id
        }
        return null
    }

    /** 合并导入时解析条目的 `groupName`；旧 v6 无 scope 的分组按条目所属域补建。 */
    private suspend fun resolveMergeGroupId(
        scope: GroupScope,
        o: JSONObject,
        now: Long,
        legacySort: Map<String, Int>,
        legacyUsed: MutableSet<String>,
        groupKeyToId: MutableMap<Pair<String, String>, Long>
    ): Long? {
        val name = o.optTrimmed("groupName") ?: return null
        if (name.isEmpty()) return null
        if (legacySort.containsKey(name)) legacyUsed.add(name)
        return mergeGroup(scope, name, now, groupKeyToId)
    }

    /**
     * 导入期的分组映射状态（v7）。
     *
     * `groupKeyToId`：`(scope.name, groupName)` → 分组 id——同名分组可以分属不同域，所以键必须带 scope；
     * `legacySort` / `legacyUsed`：旧 v6 备份（分组项没有 `scope`）的 sort 缓存，以及「已被条目认领」的标记，
     * 供最后把无人引用的空分组补进账号域。
     */
    private class GroupImporter {
        val groupKeyToId = mutableMapOf<Pair<String, String>, Long>()
        val legacySort = mutableMapOf<String, Int>()
        val legacyUsed = mutableSetOf<String>()
    }

    /**
     * 按**条目自身所属域**解析可选的 `groupName`：本次导入已建过就复用缓存；
     * 该域里已有同名分组就用它；都没有则在该域自动补建（沿用旧备份的 sort）。
     *
     * 旧 v6 备份的「共享分组」由此天然完成按域拆分：同一个分组名被账号与 AI 配置同时引用时，
     * 会分别落到 `ACCOUNT` 与 `AI` 两个独立分组，互不干扰。返回 null 表示未分组。
     */
    private suspend fun resolveGroupId(
        scope: GroupScope,
        o: JSONObject,
        importer: GroupImporter
    ): Long? {
        val name = o.optTrimmed("groupName") ?: return null
        if (name.isEmpty()) return null
        val key = scope.name to name
        importer.groupKeyToId[key]?.let { return it }
        if (importer.legacySort.containsKey(name)) importer.legacyUsed.add(name)
        val dao = db.groupDao()
        val existing = dao.getByScopeAndName(scope.name, name)
        if (existing != null) {
            importer.groupKeyToId[key] = existing.id
            return existing.id
        }
        val inserted = dao.insert(
            VaultGroup(
                scope = scope.name,
                name = name,
                sort = importer.legacySort[name] ?: 0,
                createdAt = System.currentTimeMillis()
            )
        )
        val id = if (inserted > 0L) inserted else dao.getByScopeAndName(scope.name, name)?.id
        if (id != null && id > 0L) {
            importer.groupKeyToId[key] = id
            return id
        }
        return null
    }

    private fun resolveTags(o: JSONObject): List<String> {
        val out = mutableListOf<String>()
        val t = o.optJSONArray("tags") ?: JSONArray()
        for (j in 0 until t.length()) out.add(t.getString(j))
        return out.distinct()
    }

    /**
     * 恢复账号历史密码（v10）：旧备份没有 `passwordHistory` 字段时直接跳过；
     * 密码为空的项过滤掉，`changedAt` 缺失时回退到本次导入的兜底时间。
     */
    private suspend fun restorePasswordHistory(accountId: Long, o: JSONObject, fallbackNow: Long) {
        val history = o.optJSONArray("passwordHistory") ?: return
        val dao = db.passwordHistoryDao()
        for (i in 0 until history.length()) {
            val h = history.optJSONObject(i) ?: continue
            val password = h.optString("password")
            if (password.isEmpty()) continue
            dao.insert(
                PasswordHistory(
                    accountId = accountId,
                    password = password,
                    changedAt = h.optLong("changedAt", fallbackNow)
                )
            )
        }
    }

    /**
     * 读取 TOTP 恢复码（v10）：兼容导出格式的 JSONArray 与历史备份里的 JSON 字符串；
     * 字段缺失 / 非法时归一为 `[]`，写库前统一经 [RecoveryCodeCodec] 规范化为对象数组。
     */
    private fun readRecoveryCodes(o: JSONObject): String {
        val raw = o.opt("recoveryCodes")
        if (raw == null || raw == JSONObject.NULL) return "[]"
        return RecoveryCodeCodec.encode(RecoveryCodeCodec.decode(raw.toString()))
    }

    companion object {
        const val FORMAT = BackupEnvelope.FORMAT
        const val VERSION = BackupEnvelope.VERSION
        const val PAYLOAD_VERSION = 1

        /** 载荷里 type 缺省值；写库一律用 PromptType.name（大写），这里的兜底由 PromptType.from 归一。 */
        private const val PromptTypeFallback = "REGULAR"
    }
}

/**
 * 条目时间戳三元组（导入时按备份原样还原）。
 *
 * 放在文件顶层而非 [BackupPayloadHelper] 内部，方便单测直接构造期望值。
 */
data class EntryTimestamps(
    val createdAt: Long,
    val updatedAt: Long,
    val lastUsedAt: Long
)

/**
 * 备份载荷的纯 JDK 辅助函数：时间戳回退与合并导入的去重指纹（v0.13）。
 *
 * 刻意不依赖 Room / Android，让 `BackupDeduperTest` 能在纯 JVM 上直接覆盖，
 * 不必起数据库或模拟器。
 */
object BackupPayloadHelper {

    /**
     * 解析备份条目里的 3 个时间戳；v0.11/v0.12 的老备份没有这些键时优雅回退：
     * - `createdAt` 缺失 / 非正数 → [fallbackNow]
     * - `updatedAt` 缺失 / 非正数 → 回退到 `createdAt`（同一次导入视为同一时刻创建）
     * - `lastUsedAt` 缺失 / 负数 → 0
     */
    fun resolveTimestamps(obj: JSONObject, fallbackNow: Long): EntryTimestamps {
        val created = obj.optLong("createdAt", 0L).takeIf { it > 0L } ?: fallbackNow
        val updated = obj.optLong("updatedAt", 0L).takeIf { it > 0L } ?: created
        val lastUsed = obj.optLong("lastUsedAt", 0L).coerceAtLeast(0L)
        return EntryTimestamps(createdAt = created, updatedAt = updated, lastUsedAt = lastUsed)
    }

    /** 账号去重指纹：标题 / 用户名忽略首尾空白，密码区分大小写。 */
    fun accountKey(title: String, username: String, password: String): String =
        listOf(title.trim(), username.trim(), password).joinToString("\u0000")

    /** AI 配置去重指纹：BaseURL 忽略末尾 `/`，Key 列表按内容排序后比较（与顺序无关）。 */
    fun aiConfigKey(title: String, baseUrl: String, keys: List<String>): String =
        title.trim() + "\u0000" + baseUrl.trim().trimEnd('/') + "\u0000" +
            keys.map { it.trim() }.sorted().joinToString("\u0001")

    /** 提示词去重指纹：标题 + 类型（大小写不敏感）+ items / fields 的内容指纹（顺序无关）。 */
    fun promptKey(
        title: String,
        type: String,
        items: List<Pair<String, String>>,
        fields: List<Pair<String, String>>
    ): String {
        fun normalize(list: List<Pair<String, String>>): String =
            list.map { (name, value) -> name.trim() + "\u0001" + value }
                .sorted()
                .joinToString("\u0002")
        return listOf(
            title.trim(),
            type.trim().uppercase(),
            normalize(items),
            normalize(fields)
        ).joinToString("\u0000")
    }

    /** TOTP 去重指纹：issuer / account 大小写不敏感，secret 按 Base32 规范化并忽略 `=` 填充。 */
    fun totpKey(issuer: String, account: String, secret: String): String =
        listOf(
            issuer.trim().lowercase(),
            account.trim().lowercase(),
            TotpGenerator.normalizeSecret(secret).trimEnd('=')
        ).joinToString("\u0000")
}
