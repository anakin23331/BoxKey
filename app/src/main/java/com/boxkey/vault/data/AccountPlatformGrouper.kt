package com.boxkey.vault.data

import com.boxkey.vault.autofill.AutofillMatcher
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AccountWithTags

/**
 * 首页账号列表的一行：要么是单条账号，要么是「同平台折叠组」。
 *
 * [stableKey] 供 LazyColumn / RecyclerView 做 diff 时的稳定标识：单条按 `id`，
 * 折叠组按平台键。**注意**：分组键相同的两个单条会共享 `single:<id>` 之外的键，
 * 因此调用方必须保证同一次列表里 `id` 唯一（数据库主键天然满足）。
 */
sealed interface AccountListRow {
    val stableKey: String

    data class Single(val item: AccountWithTags) : AccountListRow {
        override val stableKey: String get() = "single:${item.entry.id}"
    }

    data class PlatformGroup(
        val groupKey: String,
        val displayTitle: String,
        val subtitlePreview: String,
        val anyPinned: Boolean,
        val items: List<AccountWithTags>
    ) : AccountListRow {
        override val stableKey: String get() = "group:$groupKey"
    }
}

/** 同平台兄弟账号 + 快切胶囊上显示的标签。 */
data class AccountSibling(
    val entry: AccountEntry,
    val chipLabel: String
)

/**
 * 账号「同平台折叠」引擎（纯 JVM，可放进普通 JVM 单测直接跑）。
 *
 * ## 只认「平台归属」，绝不猜邮箱服务商
 *
 * 归属键的优先级是：`androidapp://` 包名 → 注册域（含少量品牌别名）→ 标题。
 * 其中**邮箱地址永远不参与**：一个 GitHub 账号的登录邮箱是 `alice@163.com`，
 * 但它属于 GitHub，绝不能被折叠进「网易邮箱」组。
 *
 * ## 折叠是「保守合并」
 *
 * 域名取的是 [AutofillMatcher.extractBaseDomain]，因此同一注册域的不同子域
 * （`accounts.google.com` / `mail.google.com`）会合并；但多租户托管后缀
 * （`alice.github.io` / `bob.github.io`）在 [AutofillMatcher] 里已经按三段隔离，
 * 这里直接受益，不会把两个陌生人的站点折到一起。内网 IP 各算一个平台，
 * 只有「同 IP 不同端口」才合并。
 *
 * ## 精确标题桥接
 *
 * 用户常常把同一个平台的一个账号填了网址、另一个没填网址（只写标题「网易邮箱」）。
 * 为了不把它们拆成「一个折叠组 + 一个单条」，这里做了**精确标题桥接**：
 * 在同一批数据里，如果某个规范化标题只对应**唯一一个**非标题键，那么该标题下的
 * 无网址条目就并入这个键。反过来，同一个标题对应两个不同域名（两个公司的「后台」）
 * 时绝不桥接 —— 宁可各显示一条，也不能把两个公司的账号折到一起。
 */
object AccountPlatformGrouper {

    private const val APP_PREFIX = "app:"
    private const val BRAND_PREFIX = "brand:"
    private const val WEB_PREFIX = "web:"
    private const val TITLE_PREFIX = "title:"
    private const val UNNAMED = "未命名"

    private val WHITESPACE = Regex("\\s+")

    /**
     * 紧凑的知名品牌别名表（全部小写注册域）。
     *
     * 只收录「同一家公司的多个消费级域名」，不做任何模糊推断：
     * 表里没有的域名一律按注册域各自成组。
     */
    private val BRAND_ALIASES: Map<String, String> = mapOf(
        // 网易邮箱：163 / 126 / yeah / 188 是同一套账号体系。
        "163.com" to "brand:netease-mail",
        "126.com" to "brand:netease-mail",
        "yeah.net" to "brand:netease-mail",
        "188.com" to "brand:netease-mail",
        // Google：gmail.com 与 google.com 是同一账号。
        "google.com" to "brand:google",
        "gmail.com" to "brand:google",
        // Microsoft：Outlook / Hotmail / Live 共用 Microsoft 账号。
        "live.com" to "brand:microsoft",
        "outlook.com" to "brand:microsoft",
        "hotmail.com" to "brand:microsoft",
        "microsoft.com" to "brand:microsoft",
        // Apple：iCloud 邮箱即 Apple ID。
        "apple.com" to "brand:apple",
        "icloud.com" to "brand:apple",
        // 腾讯邮箱：QQ 邮箱与 Foxmail 同源。
        "qq.com" to "brand:qq",
        "foxmail.com" to "brand:qq"
    )

    /** 折叠组标题在「组内没有任何非空标题」时的可读兜底。 */
    private val BRAND_LABELS: Map<String, String> = mapOf(
        "netease-mail" to "网易邮箱",
        "google" to "Google",
        "microsoft" to "Microsoft",
        "apple" to "Apple",
        "qq" to "QQ 邮箱"
    )

    /* ============================ 1. 平台归属键 ============================ */

    /**
     * 计算单条账号的基础平台归属键（**不做**精确标题桥接）。
     *
     * 返回 `null` 表示这条账号无法安全归组（没有网址且标题空白），调用方必须让它
     * 保持单条，绝不与其它「同样无法归组」的条目合并。
     */
    internal fun rawPlatformKey(entry: AccountEntry): String? {
        val rawUrl = entry.websiteUrl.orEmpty().trim()
        if (rawUrl.isNotEmpty()) {
            // 1）原生 App：包名是最可靠的平台标识。
            AutofillMatcher.extractAndroidAppPackage(rawUrl)?.let { pkg ->
                return "$APP_PREFIX${pkg.lowercase()}"
            }
            // 2）网页：注册域 + 紧凑品牌别名。
            val host = AutofillMatcher.extractHost(rawUrl)
            val baseDomain = host?.let { AutofillMatcher.extractBaseDomain(it) }
            if (baseDomain != null) {
                val normalized = baseDomain.lowercase()
                BRAND_ALIASES[normalized]?.let { return it }
                return "$WEB_PREFIX$normalized"
            }
        }
        // 3）没有可用网址 / 包名：退回规范化标题。
        //    刻意不看 email —— 登录邮箱的域名与账号所属平台毫无关系。
        val normalizedTitle = normalizeTitle(entry.title)
        return if (normalizedTitle.isEmpty()) null else "$TITLE_PREFIX$normalizedTitle"
    }

    /**
     * 批量解析「有效平台键」：在 [rawPlatformKey] 之上叠加精确标题桥接。
     *
     * 返回列表与 [entries] **按下标一一对应**（因此允许测试里出现重复 id）。
     */
    private fun resolveEffectiveKeys(entries: List<AccountEntry>): List<String?> {
        val rawKeys = entries.map { rawPlatformKey(it) }
        val normalizedTitles = entries.map { normalizeTitle(it.title) }

        // 规范化标题 → 该标题下出现过的全部「非标题键」。
        val keysByTitle = HashMap<String, MutableSet<String>>()
        entries.indices.forEach { index ->
            val key = rawKeys[index] ?: return@forEach
            if (key.startsWith(TITLE_PREFIX)) return@forEach
            val title = normalizedTitles[index]
            if (title.isEmpty()) return@forEach
            keysByTitle.getOrPut(title) { LinkedHashSet() }.add(key)
        }

        return entries.indices.map { index ->
            val key = rawKeys[index]
            if (key != null && key.startsWith(TITLE_PREFIX)) {
                val candidates = keysByTitle[normalizedTitles[index]]
                // 只有「唯一指向一个平台」时才桥接；0 个或 ≥2 个都保持标题键。
                if (candidates != null && candidates.size == 1) candidates.first() else key
            } else {
                key
            }
        }
    }

    /* ============================== 2. 列表构建 ============================== */

    /**
     * 把**已经按 `HomeListSorter` 排好序**的账号列表聚合为「单条 / 同平台折叠组」。
     *
     * - 折叠组出现在它**最高优先级成员**所在的位置，组内保持输入相对顺序；
     * - 无法归组的条目（键为 `null`）就地输出单条，绝不互合并；
     * - 成员数只有 1 的平台同样降级成单条（不生成「假折叠组」）。
     */
    fun buildListRows(
        sortedItems: List<AccountWithTags>,
        enabled: Boolean = true
    ): List<AccountListRow> {
        if (!enabled || sortedItems.size < 2) {
            return sortedItems.map { AccountListRow.Single(it) }
        }

        val keys = resolveEffectiveKeys(sortedItems.map { it.entry })

        // LinkedHashMap 保序：先出现的平台先占位。
        val groups = LinkedHashMap<String, MutableList<AccountWithTags>>()
        sortedItems.forEachIndexed { index, item ->
            val key = keys[index] ?: return@forEachIndexed
            groups.getOrPut(key) { mutableListOf() }.add(item)
        }

        val rows = ArrayList<AccountListRow>(sortedItems.size)
        val emitted = HashSet<String>()
        sortedItems.forEachIndexed { index, item ->
            val key = keys[index]
            if (key == null) {
                // 无法归组：就地单条，且永不与其它 null 条目合并。
                rows.add(AccountListRow.Single(item))
                return@forEachIndexed
            }
            // 同一平台只在它的第一个成员处输出一次。
            if (!emitted.add(key)) return@forEachIndexed

            val members = groups.getValue(key)
            if (members.size == 1) {
                rows.add(AccountListRow.Single(members.first()))
            } else {
                rows.add(
                    AccountListRow.PlatformGroup(
                        groupKey = key,
                        displayTitle = chooseDisplayTitle(key, members),
                        subtitlePreview = buildSubtitlePreview(members),
                        anyPinned = members.any { it.entry.pinned },
                        items = members.toList()
                    )
                )
            }
        }
        return rows
    }

    /** 组标题：优先组内标题，其次按平台键给可读兜底。 */
    private fun chooseDisplayTitle(key: String, items: List<AccountWithTags>): String {
        val counts = LinkedHashMap<String, Int>()
        val firstSeen = LinkedHashMap<String, String>()
        items.forEach { item ->
            val title = item.entry.title.trim()
            if (title.isEmpty()) return@forEach
            val normalized = title.lowercase()
            counts[normalized] = (counts[normalized] ?: 0) + 1
            if (!firstSeen.containsKey(normalized)) firstSeen[normalized] = title
        }
        if (firstSeen.isEmpty()) return fallbackDisplayTitle(key)

        val distinct = firstSeen.values.toList()

        // 最短公共前缀：「网易邮箱」+「网易邮箱 - 工作」→「网易邮箱」。
        val shortestCommonPrefix = distinct
            .sortedBy { it.length }
            .firstOrNull { candidate -> distinct.all { it.startsWith(candidate, ignoreCase = true) } }
        if (shortestCommonPrefix != null) return shortestCommonPrefix

        // 否则取最高频标题（忽略大小写）；平票时取最早出现的那个（= 排序后第一条）。
        var bestNormalized: String? = null
        var bestCount = -1
        counts.forEach { (normalized, count) ->
            if (count > bestCount) {
                bestCount = count
                bestNormalized = normalized
            }
        }
        return bestNormalized?.let { firstSeen[it] } ?: distinct.first()
    }

    private fun fallbackDisplayTitle(key: String): String = when {
        key.startsWith(WEB_PREFIX) -> key.removePrefix(WEB_PREFIX).ifBlank { UNNAMED }
        key.startsWith(APP_PREFIX) -> key.removePrefix(APP_PREFIX).ifBlank { UNNAMED }
        key.startsWith(BRAND_PREFIX) ->
            BRAND_LABELS[key.removePrefix(BRAND_PREFIX)]
                ?: key.removePrefix(BRAND_PREFIX).ifBlank { UNNAMED }
        key.startsWith(TITLE_PREFIX) -> key.removePrefix(TITLE_PREFIX).ifBlank { UNNAMED }
        else -> key.ifBlank { UNNAMED }
    }

    /** 副标题预览：最多两个账号标识，超过 2 个成员时追加省略号。 */
    private fun buildSubtitlePreview(items: List<AccountWithTags>): String {
        val preview = items.asSequence()
            .map { accountIdentifier(it.entry) }
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString(" · ")
        return if (items.size > 2 && preview.isNotEmpty()) "$preview …" else preview
    }

    /* ============================ 3. 单条身份 ============================ */

    /**
     * 单条账号的主展示身份：用户名 → 邮箱 → 标题（全部 trim，跳过空白）。
     *
     * 用于折叠组副标题预览与同平台快切胶囊。
     */
    fun accountIdentifier(entry: AccountEntry): String =
        entry.username.trim()
            .ifEmpty { entry.email?.trim().orEmpty() }
            .ifEmpty { entry.title.trim() }

    /* ============================ 4. 同平台兄弟 ============================ */

    /**
     * 找出与 [current] 属于同一平台的全部**活跃**账号（含自身），按使用优先级排序。
     *
     * 返回空列表的情形：当前账号为空 / 已在回收站 / 无法归组，或同平台活跃账号不足 2 条。
     * 软删除（`deletedAt != null`）的账号永不出现。
     */
    fun findSiblings(
        current: AccountEntry?,
        allAccounts: List<AccountEntry>
    ): List<AccountSibling> {
        if (current == null || current.deletedAt != null || allAccounts.isEmpty()) return emptyList()

        // 1）只留活跃账号，按 id 去重；id 命中的位置统一用 current 实例（字段最新）。
        val active = ArrayList<AccountEntry>(allAccounts.size + 1)
        val seenIds = HashSet<Long>()
        var currentReplaced = false
        allAccounts.forEach { entry ->
            if (entry.deletedAt != null) return@forEach
            if (!seenIds.add(entry.id)) return@forEach
            if (entry.id == current.id) {
                active.add(current)
                currentReplaced = true
            } else {
                active.add(entry)
            }
        }
        // 2）current 可能不在传入列表里（例如刚创建 / 刚改过）——补进去。
        if (!currentReplaced) {
            seenIds.add(current.id)
            active.add(0, current)
        }

        val currentIndex = active.indexOfFirst { it.id == current.id }
        if (currentIndex < 0) return emptyList()

        // 3）在活跃集合里做同样的键解析（含精确标题桥接）。
        val keys = resolveEffectiveKeys(active)
        val currentKey = keys[currentIndex] ?: return emptyList()

        val siblings = active.filterIndexed { index, _ -> keys[index] == currentKey }
        if (siblings.size < 2) return emptyList()

        // 4）置顶 → 最近使用 → 最近更新 → id 升序（稳定、可复现）。
        val sorted = siblings.sortedWith(
            compareByDescending<AccountEntry> { it.pinned }
                .thenByDescending { it.lastUsedAt }
                .thenByDescending { it.updatedAt }
                .thenBy { it.id }
        )

        return buildSiblings(sorted)
    }

    /** 给每个兄弟生成唯一、可读的快切胶囊标签。 */
    private fun buildSiblings(sorted: List<AccountEntry>): List<AccountSibling> {
        val primaryLabels = sorted.map { primaryChipLabel(it) }

        // 忽略大小写判定重复（同一邮箱 / 用户名在多条账号上很常见）。
        val duplicateCounts = HashMap<String, Int>()
        primaryLabels.forEach { label ->
            val key = label.lowercase()
            duplicateCounts[key] = (duplicateCounts[key] ?: 0) + 1
        }

        val used = HashSet<String>()
        val labels = ArrayList<String>(sorted.size)
        sorted.forEachIndexed { index, entry ->
            val primary = primaryLabels[index]
            val duplicated = (duplicateCounts[primary.lowercase()] ?: 0) > 1
            var candidate = if (!duplicated) {
                primary
            } else {
                // 有区分度的标题优先追加；标题和标签一样（或空白）时改用序号。
                val title = entry.title.trim()
                if (title.isNotEmpty() && !title.equals(primary, ignoreCase = true)) {
                    "$primary ($title)"
                } else {
                    "$primary #${index + 1}"
                }
            }

            // 兜底：极少数情况下「追加标题」也会撞车，用序号继续消歧。
            if (!used.add(candidate.lowercase())) {
                var position = index + 1
                candidate = "$primary #$position"
                while (!used.add(candidate.lowercase())) {
                    position += 1
                    candidate = "$primary #$position"
                }
            }
            labels.add(candidate)
        }

        return sorted.mapIndexed { index, entry -> AccountSibling(entry, labels[index]) }
    }

    /** 快切胶囊主标签：用户名 → 邮箱 → 标题 → `#id`（永不为空）。 */
    private fun primaryChipLabel(entry: AccountEntry): String =
        entry.username.trim()
            .ifEmpty { entry.email?.trim().orEmpty() }
            .ifEmpty { entry.title.trim() }
            .ifEmpty { "#${entry.id}" }

    /* ================================ 内部工具 ================================ */

    /** trim → 连续空白折叠为单个空格 → 小写。 */
    private fun normalizeTitle(raw: String): String =
        raw.trim().replace(WHITESPACE, " ").trim().lowercase()
}
