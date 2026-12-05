package com.boxkey.vault.data

import com.boxkey.vault.autofill.AutofillMatcher
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AccountFull
import com.boxkey.vault.data.db.TotpEntry

/**
 * 2FA 与账号的命中原因；**枚举顺序就是结果排序的优先级**（账号匹配 > 平台兜底）。
 */
enum class LinkedTotpMatchReason {
    /** 同站点/平台且 2FA 账号标识与当前账号用户名或邮箱精确匹配。 */
    ACCOUNT_MATCH,

    /** 同站点/平台兜底匹配（仅在 2FA 未填写 account 且当前账号无精确命中时使用）。 */
    PLATFORM_FALLBACK
}

/** 一条「当前账号可用的 2FA」：条目本身 + 命中原因。 */
data class LinkedTotpMatch(
    val entry: TotpEntry,
    val reason: LinkedTotpMatchReason
)

/**
 * 账号详情页与速填浮层共享的「关联 2FA」匹配引擎。
 *
 * 纯 JDK 实现：**不引用任何 `android.*`**，可直接放进普通 JVM 单测运行
 * （平台候选的域名 / 包名规则完全复用同为纯 JVM 的 [AutofillMatcher]）。
 *
 * ## 为什么必须重写
 *
 * 旧实现只按「域名 / 平台名」从 [AutofillMatcher.matchTotps] 捞出**所有**同平台 2FA，
 * 再排个序，不丢弃 `account` 对不上的条目。于是用户打开 `alice@gmail.com` 时，
 * `bob@gmail.com` / `charlie@gmail.com` 的 Google 验证码也会一起出现。
 *
 * ## 两层防线（顺序即优先级）
 *
 * 1. **同平台 + 账号身份精确匹配**：按 2FA 的 `account` 与当前账号的用户名 / 邮箱
 *    （含「邮箱前缀 ↔ 纯用户名」互配）做**精确**比对，命中才收为
 *    [LinkedTotpMatchReason.ACCOUNT_MATCH]；同平台但账号对不上的**一律硬性丢弃**。
 * 2. **同平台兜底**：只保留「2FA 没填 account」的条目（用户添加时只写了平台名），
 *    并且仅当没有任何精确命中时才展示，避免干扰属于本账号的条目。
 *
 * 所有比较均忽略大小写与首尾空白；`deletedAt != null` 的回收站条目永不返回。
 */
object AccountTotpMatcher {

    /** 详情页默认最多内嵌展示的 2FA 条数。 */
    const val DEFAULT_LIMIT = 3

    /** 同一优先级内的排序：`pinned` 优先 → `lastUsedAt` 降序 → `id` 升序（稳定、可复现）。 */
    private val TOTP_ORDER: Comparator<TotpEntry> =
        compareByDescending<TotpEntry> { it.pinned }
            .thenByDescending { it.lastUsedAt }
            .thenBy { it.id }

    /**
     * 找出**确实属于** [account] 的 2FA 条目，按
     * `ACCOUNT_MATCH → PLATFORM_FALLBACK` 排序后截断到 [limit] 条。
     */
    fun match(
        account: AccountFull?,
        allTotps: List<TotpEntry>,
        limit: Int = DEFAULT_LIMIT
    ): List<LinkedTotpMatch> = matchEntry(account?.entry, allTotps, limit)

    /**
     * 基于 [AccountEntry] 直接匹配所属 2FA，供账号详情页与速填浮层共享同一套隔离规则，
     * 避免多处各写一套导致速填仍出现同平台跨账号串号。
     */
    fun matchEntry(
        entry: AccountEntry?,
        allTotps: List<TotpEntry>,
        limit: Int = DEFAULT_LIMIT
    ): List<LinkedTotpMatch> {
        if (entry == null || allTotps.isEmpty() || limit <= 0) return emptyList()

        val activeTotps = allTotps.filter { it.deletedAt == null }
        if (activeTotps.isEmpty()) return emptyList()

        // ---------- 同平台候选 ----------
        val candidates = platformCandidates(entry, activeTotps)
        if (candidates.isEmpty()) return emptyList()

        // ---------- 严格账号身份隔离 ----------
        val identities = listOfNotNull(entry.username, entry.email)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        val emailLocals = identities
            .filter { '@' in it }
            .map { it.substringBefore('@') }
            .filter { it.isNotEmpty() }
            .toSet()
        val plainUsernames = identities.filter { '@' !in it }.toSet()

        val accountMatches = ArrayList<TotpEntry>()
        /** 兜底候选：`PLATFORM_FALLBACK` 只在没有任何 `ACCOUNT_MATCH` 时才纳入。 */
        val fallbackCandidates = ArrayList<TotpEntry>()

        for (totp in candidates) {
            val totpAcc = totp.account.trim().lowercase()
            if (identities.isEmpty()) {
                // 账号既没用户名也没邮箱：没有身份可比对，只能靠"候选唯一 / 2FA 没填账号"兜底，
                // 避免把同平台多个不同邮箱的 2FA 全部混进来。
                if (candidates.size == 1 || totpAcc.isEmpty()) {
                    fallbackCandidates.add(totp)
                }
            } else if (totpAcc.isEmpty()) {
                // 2FA 没填账号（只填了平台名）：暂存兜底，按是否有精确命中决定去留。
                fallbackCandidates.add(totp)
            } else if (isAccountMatch(totpAcc, identities, emailLocals, plainUsernames)) {
                // 同平台 + 账号身份精确命中才算这个账号的 2FA。
                accountMatches.add(totp)
            }
            // 其余情况：同平台但 account 明确对不上 → 强制丢弃，绝不串号。
        }

        // ---------- 去重、排序、截断 ----------
        val fallbacks = if (accountMatches.isNotEmpty()) emptyList() else fallbackCandidates

        val ranked = ArrayList<LinkedTotpMatch>(accountMatches.size + fallbacks.size)
        accountMatches.sortedWith(TOTP_ORDER).forEach {
            ranked.add(LinkedTotpMatch(it, LinkedTotpMatchReason.ACCOUNT_MATCH))
        }
        fallbacks.sortedWith(TOTP_ORDER).forEach {
            ranked.add(LinkedTotpMatch(it, LinkedTotpMatchReason.PLATFORM_FALLBACK))
        }

        val seenIds = HashSet<Long>()
        return ranked.asSequence()
            .filter { seenIds.add(it.entry.id) }
            .take(limit)
            .toList()
    }

    /**
     * 采集「同站点 / 同平台」的活跃 2FA 候选：
     * - `androidapp://<pkg>` 走包名（[AutofillMatcher.extractAndroidAppPackage]）；
     * - 其它网址走主机名（[AutofillMatcher.extractHost]），按 https 处理；
     * - 未填网址，或英文域名未命中中文发行方（如 `google.com` ↔ 「谷歌」）时，
     *   用标题与 `issuer` 做温和双向包含补足；后续仍必须经过严格账号身份隔离。
     */
    private fun platformCandidates(entry: AccountEntry, activeTotps: List<TotpEntry>): List<TotpEntry> {
        if (activeTotps.isEmpty()) return emptyList()

        val rawUrl = entry.websiteUrl?.trim().orEmpty()
        val appPackage = AutofillMatcher.extractAndroidAppPackage(rawUrl)
        val domain = if (appPackage != null) null else AutofillMatcher.extractHost(rawUrl)

        val merged = LinkedHashMap<Long, TotpEntry>()
        AutofillMatcher.matchTotps(
            entries = activeTotps,
            webDomain = domain,
            webScheme = if (domain != null) "https" else null,
            appPackage = appPackage,
            appLabel = entry.title
        ).forEach { merged[it.id] = it }

        if (rawUrl.isEmpty() || merged.isEmpty()) {
            val title = entry.title.trim()
            if (title.isNotEmpty()) {
                activeTotps.asSequence()
                    .filter { it.id !in merged }
                    .filter { totp ->
                        val issuer = totp.issuer.trim()
                        issuer.isNotEmpty() && (
                            issuer.equals(title, ignoreCase = true) ||
                                (issuer.length >= 2 && title.contains(issuer, ignoreCase = true)) ||
                                (title.length >= 2 && issuer.contains(title, ignoreCase = true))
                            )
                    }
                    .forEach { merged[it.id] = it }
            }
        }

        return merged.values.toList()
    }

    /**
     * 2FA 的 `account` 是否就是当前账号（[totpAcc] 已 trim + lowercase，[identities] 同理）：
     *
     * 1. 完整相等（忽略大小写）；
     * 2. 2FA 写的是邮箱前缀（`alice`），账号有邮箱 `alice@gmail.com`；
     * 3. 账号只填了用户名（`alice`），2FA 写的是 `alice@gmail.com`。
     *
     * 其余情况一律不算 —— 尤其 `alice@outlook.com` **不能**因为前缀同为 `alice` 就命中
     * `alice@gmail.com`（第 3 条要求账号侧没有任何邮箱）。
     */
    private fun isAccountMatch(
        totpAcc: String,
        identities: Set<String>,
        emailLocals: Set<String>,
        plainUsernames: Set<String>
    ): Boolean {
        if (totpAcc in identities) return true
        if ('@' !in totpAcc && totpAcc in emailLocals) return true
        if ('@' in totpAcc &&
            plainUsernames.isNotEmpty() &&
            identities.none { '@' in it } &&
            totpAcc.substringBefore('@') in plainUsernames
        ) {
            return true
        }
        return false
    }
}
