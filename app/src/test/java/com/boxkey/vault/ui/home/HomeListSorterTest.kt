package com.boxkey.vault.ui.home

import com.boxkey.vault.data.HomeSortOrder
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AccountWithTags
import com.boxkey.vault.data.db.AiConfigEntry
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.PromptEntry
import com.boxkey.vault.data.db.PromptSummary
import com.boxkey.vault.data.db.TotpEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页排序引擎的纯 JVM 测试（无 Robolectric、无设备、不碰数据库）。
 *
 * 覆盖四类条目 × 三种排序的完整契约：
 * 1. 置顶永远最前，置顶组内部仍遵守所选规则；
 * 2. `RECENT_USED` 的 lastUsedAt / updatedAt / id 三级决胜；
 * 3. `NAME_ASC` 的大小写不敏感、中文拼音稳定、TOTP issuer→account 回退；
 * 4. `UPDATED_DESC` 的 updatedAt / createdAt / id 三级决胜。
 */
class HomeListSorterTest {

    // ---------------------------------------------------------------- 置顶优先

    @Test
    fun `置顶条目在三种排序下始终排在最前`() {
        val items = listOf(
            account(1, "alpha", pinned = false, lastUsedAt = 900, updatedAt = 900),
            account(2, "zeta", pinned = true, lastUsedAt = 100, updatedAt = 100),
            account(3, "beta", pinned = false, lastUsedAt = 500, updatedAt = 500),
            account(4, "gamma", pinned = true, lastUsedAt = 50, updatedAt = 50)
        )

        HomeSortOrder.entries.forEach { order ->
            val sorted = HomeListSorter.sortAccounts(items, order)
            assertEquals("$order 必须保留全部条目", 4, sorted.size)
            assertTrue("$order 的前两条必须都是置顶", sorted.take(2).all { it.entry.pinned })
            assertTrue("$order 的其余条目必须都不是置顶", sorted.drop(2).none { it.entry.pinned })
        }
    }

    @Test
    fun `置顶组内部仍按所选排序规则排列`() {
        val items = listOf(
            account(1, "beta", pinned = true, lastUsedAt = 10, createdAt = 1, updatedAt = 10),
            account(2, "alpha", pinned = true, lastUsedAt = 90, createdAt = 2, updatedAt = 30),
            account(3, "gamma", pinned = false, lastUsedAt = 999, createdAt = 3, updatedAt = 999)
        )

        assertEquals(
            listOf("alpha", "beta", "gamma"),
            HomeListSorter.sortAccounts(items, HomeSortOrder.RECENT_USED).map { it.entry.title }
        )
        assertEquals(
            listOf("alpha", "beta", "gamma"),
            HomeListSorter.sortAccounts(items, HomeSortOrder.NAME_ASC).map { it.entry.title }
        )
        assertEquals(
            listOf("alpha", "beta", "gamma"),
            HomeListSorter.sortAccounts(items, HomeSortOrder.UPDATED_DESC).map { it.entry.title }
        )
    }

    // ---------------------------------------------------------------- 最近使用

    @Test
    fun `RECENT_USED 按最近使用倒序且 updatedAt 决胜`() {
        val items = listOf(
            account(1, "never", lastUsedAt = 0, updatedAt = 900),
            account(2, "old", lastUsedAt = 100, updatedAt = 800),
            account(3, "tie-newer-update", lastUsedAt = 300, updatedAt = 700),
            account(4, "tie-older-update", lastUsedAt = 300, updatedAt = 200)
        )

        assertEquals(
            listOf("tie-newer-update", "tie-older-update", "old", "never"),
            HomeListSorter.sortAccounts(items, HomeSortOrder.RECENT_USED).map { it.entry.title }
        )
    }

    @Test
    fun `RECENT_USED 全同分时按 id 倒序`() {
        val items = listOf(
            account(1, "a", lastUsedAt = 50, updatedAt = 50),
            account(5, "b", lastUsedAt = 50, updatedAt = 50),
            account(3, "c", lastUsedAt = 50, updatedAt = 50)
        )

        assertEquals(
            listOf(5L, 3L, 1L),
            HomeListSorter.sortAccounts(items, HomeSortOrder.RECENT_USED).map { it.entry.id }
        )
    }

    // ---------------------------------------------------------------- 名称 A–Z

    @Test
    fun `NAME_ASC 大小写不敏感升序`() {
        val items = listOf(
            account(1, "gamma"),
            account(2, "Beta"),
            account(3, "apple")
        )

        assertEquals(
            listOf("apple", "Beta", "gamma"),
            HomeListSorter.sortAccounts(items, HomeSortOrder.NAME_ASC).map { it.entry.title }
        )
    }

    @Test
    fun `NAME_ASC 同名时按 updatedAt 倒序再按 id 升序决胜`() {
        val items = listOf(
            account(5, "same", updatedAt = 10),
            account(3, "same", updatedAt = 80),
            account(8, "same", updatedAt = 10),
            account(2, "same", updatedAt = 80)
        )

        // updatedAt DESC 先分两大组（80 / 10），组内 id ASC
        assertEquals(
            listOf(2L, 3L, 5L, 8L),
            HomeListSorter.sortAccounts(items, HomeSortOrder.NAME_ASC).map { it.entry.id }
        )
    }

    @Test
    fun `NAME_ASC 中文标题按拼音稳定排序`() {
        val items = listOf(
            account(1, "苹果"),
            account(2, "笔记"),
            account(3, "安卓")
        )

        // an < bi < ping
        val sorted = HomeListSorter.sortAccounts(items, HomeSortOrder.NAME_ASC)
        assertEquals(listOf("安卓", "笔记", "苹果"), sorted.map { it.entry.title })

        // 稳定：同一输入连续排序两次结果完全一致，不会因 Collator 复用而漂移
        assertEquals(
            sorted.map { it.entry.id },
            HomeListSorter.sortAccounts(items, HomeSortOrder.NAME_ASC).map { it.entry.id }
        )
    }

    @Test
    fun `NAME_ASC 下 TOTP 的 issuer 为空时回退按 account 排序`() {
        val items = listOf(
            totp(1, issuer = "", account = "zeta@example.com"),
            totp(2, issuer = "", account = "alpha@example.com"),
            totp(3, issuer = "GitHub", account = "zzz")
        )

        // 名称分别是 zeta / alpha / GitHub → alpha < GitHub < zeta
        assertEquals(
            listOf(2L, 3L, 1L),
            HomeListSorter.sortTotps(items, HomeSortOrder.NAME_ASC).map { it.id }
        )
    }

    @Test
    fun `NAME_ASC 下 TOTP 的 issuer 存在时优先于 account`() {
        val items = listOf(
            totp(1, issuer = "Zulu", account = "aaa@example.com"),
            totp(2, issuer = "Alpha", account = "zzz@example.com")
        )

        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortTotps(items, HomeSortOrder.NAME_ASC).map { it.id }
        )
    }

    // ---------------------------------------------------------------- 最近更新

    @Test
    fun `UPDATED_DESC 按更新时间倒序且 createdAt 决胜`() {
        val items = listOf(
            account(1, "old", createdAt = 99, updatedAt = 100),
            account(2, "same-newer-created", createdAt = 60, updatedAt = 500),
            account(3, "same-created-tie", createdAt = 20, updatedAt = 500),
            account(4, "newest", createdAt = 10, updatedAt = 900)
        )

        // updatedAt: 900(4) → 500 组内 createdAt DESC(2,3) → 100(1)
        assertEquals(
            listOf(4L, 2L, 3L, 1L),
            HomeListSorter.sortAccounts(items, HomeSortOrder.UPDATED_DESC).map { it.entry.id }
        )
    }

    @Test
    fun `UPDATED_DESC 全同分时按 id 倒序`() {
        val items = listOf(
            account(2, "a", createdAt = 10, updatedAt = 10),
            account(9, "b", createdAt = 10, updatedAt = 10),
            account(4, "c", createdAt = 10, updatedAt = 10)
        )

        assertEquals(
            listOf(9L, 4L, 2L),
            HomeListSorter.sortAccounts(items, HomeSortOrder.UPDATED_DESC).map { it.entry.id }
        )
    }

    // ---------------------------------------------------------------- 四类数据全覆盖

    @Test
    fun `四种数据类型都支持最近使用排序`() {
        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortAccounts(
                listOf(account(1, "A", lastUsedAt = 10), account(2, "B", lastUsedAt = 90)),
                HomeSortOrder.RECENT_USED
            ).map { it.entry.id }
        )
        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortAi(
                listOf(ai(1, "A", lastUsedAt = 10), ai(2, "B", lastUsedAt = 90)),
                HomeSortOrder.RECENT_USED
            ).map { it.entry.id }
        )
        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortPrompts(
                listOf(prompt(1, "A", lastUsedAt = 10), prompt(2, "B", lastUsedAt = 90)),
                HomeSortOrder.RECENT_USED
            ).map { it.entry.id }
        )
        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortTotps(
                listOf(totp(1, "A", lastUsedAt = 10), totp(2, "B", lastUsedAt = 90)),
                HomeSortOrder.RECENT_USED
            ).map { it.id }
        )
    }

    @Test
    fun `四种数据类型都支持名称排序`() {
        assertEquals(
            listOf("alpha", "Beta"),
            HomeListSorter.sortAccounts(
                listOf(account(1, "Beta"), account(2, "alpha")),
                HomeSortOrder.NAME_ASC
            ).map { it.entry.title }
        )
        assertEquals(
            listOf("alpha", "Beta"),
            HomeListSorter.sortAi(
                listOf(ai(1, "Beta"), ai(2, "alpha")),
                HomeSortOrder.NAME_ASC
            ).map { it.entry.title }
        )
        assertEquals(
            listOf("alpha", "Beta"),
            HomeListSorter.sortPrompts(
                listOf(prompt(1, "Beta"), prompt(2, "alpha")),
                HomeSortOrder.NAME_ASC
            ).map { it.entry.title }
        )
        assertEquals(
            listOf("alpha", "Beta"),
            HomeListSorter.sortTotps(
                listOf(totp(1, "Beta"), totp(2, "alpha")),
                HomeSortOrder.NAME_ASC
            ).map { it.issuer }
        )
    }

    @Test
    fun `四种数据类型都支持最近更新排序`() {
        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortAccounts(
                listOf(account(1, "A", updatedAt = 10), account(2, "B", updatedAt = 90)),
                HomeSortOrder.UPDATED_DESC
            ).map { it.entry.id }
        )
        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortAi(
                listOf(ai(1, "A", updatedAt = 10), ai(2, "B", updatedAt = 90)),
                HomeSortOrder.UPDATED_DESC
            ).map { it.entry.id }
        )
        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortPrompts(
                listOf(prompt(1, "A", updatedAt = 10), prompt(2, "B", updatedAt = 90)),
                HomeSortOrder.UPDATED_DESC
            ).map { it.entry.id }
        )
        assertEquals(
            listOf(2L, 1L),
            HomeListSorter.sortTotps(
                listOf(totp(1, "A", updatedAt = 10), totp(2, "B", updatedAt = 90)),
                HomeSortOrder.UPDATED_DESC
            ).map { it.id }
        )
    }

    @Test
    fun `AI 提示词与 2FA 的置顶同样优先`() {
        val aiSorted = HomeListSorter.sortAi(
            listOf(
                ai(1, "aaa", pinned = false, updatedAt = 900),
                ai(2, "zzz", pinned = true, updatedAt = 10)
            ),
            HomeSortOrder.UPDATED_DESC
        )
        assertEquals(listOf(2L, 1L), aiSorted.map { it.entry.id })

        val promptSorted = HomeListSorter.sortPrompts(
            listOf(
                prompt(1, "aaa", pinned = false, updatedAt = 900),
                prompt(2, "zzz", pinned = true, updatedAt = 10)
            ),
            HomeSortOrder.UPDATED_DESC
        )
        assertEquals(listOf(2L, 1L), promptSorted.map { it.entry.id })

        val totpSorted = HomeListSorter.sortTotps(
            listOf(
                totp(1, "aaa", pinned = false, updatedAt = 900),
                totp(2, "zzz", pinned = true, updatedAt = 10)
            ),
            HomeSortOrder.UPDATED_DESC
        )
        assertEquals(listOf(2L, 1L), totpSorted.map { it.id })
    }

    @Test
    fun `空列表与单条列表排序安全`() {
        HomeSortOrder.entries.forEach { order ->
            assertTrue(HomeListSorter.sortAccounts(emptyList(), order).isEmpty())
            assertTrue(HomeListSorter.sortAi(emptyList(), order).isEmpty())
            assertTrue(HomeListSorter.sortPrompts(emptyList(), order).isEmpty())
            assertTrue(HomeListSorter.sortTotps(emptyList(), order).isEmpty())

            assertEquals(1, HomeListSorter.sortTotps(listOf(totp(1, "only")), order).size)
        }
    }

    // ---------------------------------------------------------------- 测试夹具

    private fun account(
        id: Long,
        title: String,
        pinned: Boolean = false,
        lastUsedAt: Long = 0,
        createdAt: Long = 0,
        updatedAt: Long = 0
    ): AccountWithTags = AccountWithTags(
        entry = AccountEntry(
            id = id,
            title = title,
            username = "user$id",
            password = "pass$id",
            pinned = pinned,
            lastUsedAt = lastUsedAt,
            createdAt = createdAt,
            updatedAt = updatedAt
        ),
        tags = emptyList()
    )

    private fun ai(
        id: Long,
        title: String,
        pinned: Boolean = false,
        lastUsedAt: Long = 0,
        createdAt: Long = 0,
        updatedAt: Long = 0
    ): AiConfigWithTags = AiConfigWithTags(
        entry = AiConfigEntry(
            id = id,
            title = title,
            baseUrl = "https://api.example.com",
            pinned = pinned,
            lastUsedAt = lastUsedAt,
            createdAt = createdAt,
            updatedAt = updatedAt
        ),
        tags = emptyList(),
        keys = emptyList()
    )

    private fun prompt(
        id: Long,
        title: String,
        pinned: Boolean = false,
        lastUsedAt: Long = 0,
        createdAt: Long = 0,
        updatedAt: Long = 0
    ): PromptSummary = PromptSummary(
        entry = PromptEntry(
            id = id,
            title = title,
            type = "REGULAR",
            pinned = pinned,
            lastUsedAt = lastUsedAt,
            createdAt = createdAt,
            updatedAt = updatedAt
        ),
        itemCount = 0,
        fieldCount = 0,
        imageCount = 0
    )

    private fun totp(
        id: Long,
        issuer: String,
        account: String = "",
        pinned: Boolean = false,
        lastUsedAt: Long = 0,
        createdAt: Long = 0,
        updatedAt: Long = 0
    ): TotpEntry = TotpEntry(
        id = id,
        issuer = issuer,
        account = account,
        secret = "JBSWY3DPEHPK3PXP",
        pinned = pinned,
        lastUsedAt = lastUsedAt,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}
