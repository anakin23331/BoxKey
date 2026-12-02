package com.boxkey.vault.ui.home

import com.boxkey.vault.data.HomeSortOrder
import com.boxkey.vault.data.db.AccountWithTags
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.PromptSummary
import com.boxkey.vault.data.db.TotpEntry
import java.text.Collator
import java.util.Locale

/**
 * 首页列表排序引擎（四类条目完全统一的排序语义）。
 *
 * 设计要点：
 * - **纯 JDK**：只依赖 [Collator] / [Locale]，不碰任何 `android.*`，因此可以在 JVM 单测里逐条覆盖；
 * - **[Collator] 每次排序都新建实例**：`Collator` 不是线程安全的，绝不缓存成全局静态可变对象；
 * - **置顶始终最前**：`pinned == true` 的条目独立成组，只在组内应用所选 [HomeSortOrder]；
 * - 所有规则都以 `id` 收尾，保证同分时顺序稳定、可复现（不依赖输入顺序）。
 */
object HomeListSorter {

    /** 账号：名称取 `title.trim()`。 */
    fun sortAccounts(items: List<AccountWithTags>, order: HomeSortOrder): List<AccountWithTags> =
        sortEntries(
            items = items,
            order = order,
            pinnedOf = { it.entry.pinned },
            idOf = { it.entry.id },
            nameOf = { it.entry.title.trim() },
            lastUsedAtOf = { it.entry.lastUsedAt },
            updatedAtOf = { it.entry.updatedAt },
            createdAtOf = { it.entry.createdAt }
        )

    /** AI 配置：名称取 `title.trim()`。 */
    fun sortAi(items: List<AiConfigWithTags>, order: HomeSortOrder): List<AiConfigWithTags> =
        sortEntries(
            items = items,
            order = order,
            pinnedOf = { it.entry.pinned },
            idOf = { it.entry.id },
            nameOf = { it.entry.title.trim() },
            lastUsedAtOf = { it.entry.lastUsedAt },
            updatedAtOf = { it.entry.updatedAt },
            createdAtOf = { it.entry.createdAt }
        )

    /** 提示词：名称取 `title.trim()`。 */
    fun sortPrompts(items: List<PromptSummary>, order: HomeSortOrder): List<PromptSummary> =
        sortEntries(
            items = items,
            order = order,
            pinnedOf = { it.entry.pinned },
            idOf = { it.entry.id },
            nameOf = { it.entry.title.trim() },
            lastUsedAtOf = { it.entry.lastUsedAt },
            updatedAtOf = { it.entry.updatedAt },
            createdAtOf = { it.entry.createdAt }
        )

    /**
     * 2FA：名称取 `issuer.trim()`，issuer 为空时回退 `account.trim()`
     * （与卡片标题「未命名 2FA」的语义不同——排序需要一个稳定可比较的真实文本）。
     */
    fun sortTotps(items: List<TotpEntry>, order: HomeSortOrder): List<TotpEntry> =
        sortEntries(
            items = items,
            order = order,
            pinnedOf = { it.pinned },
            idOf = { it.id },
            nameOf = { it.issuer.trim().ifEmpty { it.account.trim() } },
            lastUsedAtOf = { it.lastUsedAt },
            updatedAtOf = { it.updatedAt },
            createdAtOf = { it.createdAt }
        )

    /**
     * 唯一的排序实现：四类条目只是取值器不同，绝不复制四份排序模板。
     *
     * 置顶优先之后：
     * - [HomeSortOrder.RECENT_USED]：`lastUsedAt DESC` → `updatedAt DESC` → `id DESC`；
     * - [HomeSortOrder.NAME_ASC]：Collator(PRIMARY) 名称升序 → 忽略大小写升序 → `updatedAt DESC` → `id ASC`；
     * - [HomeSortOrder.UPDATED_DESC]：`updatedAt DESC` → `createdAt DESC` → `id DESC`。
     */
    private fun <T> sortEntries(
        items: List<T>,
        order: HomeSortOrder,
        pinnedOf: (T) -> Boolean,
        idOf: (T) -> Long,
        nameOf: (T) -> String,
        lastUsedAtOf: (T) -> Long,
        updatedAtOf: (T) -> Long,
        createdAtOf: (T) -> Long
    ): List<T> {
        if (items.size < 2) return items.toList()

        // Collator 非线程安全：每次排序现场创建一个，绝不共享。
        val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE).apply {
            strength = Collator.PRIMARY
        }

        val comparator = Comparator<T> { a, b ->
            val aPinned = pinnedOf(a)
            val bPinned = pinnedOf(b)
            if (aPinned != bPinned) {
                if (aPinned) -1 else 1
            } else {
                when (order) {
                    HomeSortOrder.RECENT_USED -> {
                        val byLastUsed = lastUsedAtOf(b).compareTo(lastUsedAtOf(a))
                        if (byLastUsed != 0) {
                            byLastUsed
                        } else {
                            val byUpdated = updatedAtOf(b).compareTo(updatedAtOf(a))
                            if (byUpdated != 0) byUpdated else idOf(b).compareTo(idOf(a))
                        }
                    }

                    HomeSortOrder.NAME_ASC -> {
                        val aName = nameOf(a)
                        val bName = nameOf(b)
                        val byCollator = collator.compare(aName, bName)
                        if (byCollator != 0) {
                            byCollator
                        } else {
                            val byIgnoreCase = aName.compareTo(bName, ignoreCase = true)
                            if (byIgnoreCase != 0) {
                                byIgnoreCase
                            } else {
                                val byUpdated = updatedAtOf(b).compareTo(updatedAtOf(a))
                                if (byUpdated != 0) byUpdated else idOf(a).compareTo(idOf(b))
                            }
                        }
                    }

                    HomeSortOrder.UPDATED_DESC -> {
                        val byUpdated = updatedAtOf(b).compareTo(updatedAtOf(a))
                        if (byUpdated != 0) {
                            byUpdated
                        } else {
                            val byCreated = createdAtOf(b).compareTo(createdAtOf(a))
                            if (byCreated != 0) byCreated else idOf(b).compareTo(idOf(a))
                        }
                    }
                }
            }
        }

        return items.sortedWith(comparator)
    }
}
