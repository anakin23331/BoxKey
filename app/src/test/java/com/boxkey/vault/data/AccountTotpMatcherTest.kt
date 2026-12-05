package com.boxkey.vault.data

import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AccountFull
import com.boxkey.vault.data.db.TotpEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AccountTotpMatcher] 纯 JVM 单元测试（离线版 DB v10）。
 *
 * 重点覆盖同平台多账号（例如 3 个 Google 账号）必须严格按账号身份隔离，
 * 绝不出现“查看谷歌账号 A 时混入账号 B / C 验证码”的串号问题。
 */
class AccountTotpMatcherTest {

    private fun account(
        id: Long = 1L,
        title: String = "Google",
        username: String = "alice@gmail.com",
        email: String? = null,
        websiteUrl: String? = "https://accounts.google.com"
    ): AccountFull = AccountFull(
        entry = AccountEntry(
            id = id,
            title = title,
            username = username,
            password = "secret",
            email = email,
            websiteUrl = websiteUrl
        ),
        tags = emptyList(),
        customFields = emptyList(),
        passwordHistory = emptyList()
    )

    private fun totp(
        id: Long,
        issuer: String = "Google",
        account: String = "",
        pinned: Boolean = false,
        lastUsedAt: Long = 0L,
        deletedAt: Long? = null
    ): TotpEntry = TotpEntry(
        id = id,
        issuer = issuer,
        account = account,
        secret = "JBSWY3DPEHPK3PXP",
        pinned = pinned,
        lastUsedAt = lastUsedAt,
        deletedAt = deletedAt
    )

    // --------------------------------------------------- 1. 核心回归：多 Google 账号严格隔离

    @Test
    fun `同一 Google 平台 3 个账号时只返回当前账号的 2FA，绝不混入另外两个`() {
        val alice = account(id = 1L, username = "alice@gmail.com")
        val all = listOf(
            totp(id = 10L, account = "alice@gmail.com"),
            totp(id = 11L, account = "bob@gmail.com"),
            totp(id = 12L, account = "charlie@gmail.com")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(10L, result.single().entry.id)
        assertEquals(LinkedTotpMatchReason.ACCOUNT_MATCH, result.single().reason)
        assertTrue(result.none { it.entry.account == "bob@gmail.com" })
        assertTrue(result.none { it.entry.account == "charlie@gmail.com" })
    }

    @Test
    fun `Google 账号本身没有 2FA 但同平台存在其它 Google 账号的 2FA 时返回空列表`() {
        val alice = account(id = 1L, username = "alice@gmail.com")
        val all = listOf(
            totp(id = 11L, account = "bob@gmail.com"),
            totp(id = 12L, account = "charlie@gmail.com")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertTrue("绝不能把别人的 Google 2FA 展示给 alice：$result", result.isEmpty())
    }

    @Test
    fun `账号通过 email 字段而非 username 命中 2FA`() {
        val alice = account(username = "alice_nick", email = "alice@gmail.com")
        val all = listOf(
            totp(id = 1L, account = "alice@gmail.com"),
            totp(id = 2L, account = "bob@gmail.com")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(1L, result.single().entry.id)
        assertEquals(LinkedTotpMatchReason.ACCOUNT_MATCH, result.single().reason)
    }

    @Test
    fun `大小写与首尾空白差异仍视为同一账号`() {
        val alice = account(username = "  Alice@Gmail.COM ")
        val all = listOf(
            totp(id = 1L, account = " alice@gmail.com  "),
            totp(id = 2L, account = "bob@gmail.com")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(1L, result.single().entry.id)
    }

    // --------------------------------------------------- 2. 邮箱前缀 ↔ 纯用户名互配与边界

    @Test
    fun `账号有完整邮箱且 2FA 只写了邮箱前缀时正常命中`() {
        val alice = account(username = "alice@gmail.com")
        val all = listOf(
            totp(id = 1L, account = "alice"),
            totp(id = 2L, account = "bob")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(1L, result.single().entry.id)
        assertEquals(LinkedTotpMatchReason.ACCOUNT_MATCH, result.single().reason)
    }

    @Test
    fun `账号只有纯用户名且 2FA 写了完整邮箱时可按前缀命中`() {
        val alice = account(username = "alice", email = null)
        val all = listOf(
            totp(id = 1L, account = "alice@gmail.com"),
            totp(id = 2L, account = "bob@gmail.com")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(1L, result.single().entry.id)
        assertEquals(LinkedTotpMatchReason.ACCOUNT_MATCH, result.single().reason)
    }

    @Test
    fun `同前缀不同邮箱域名的两个账号绝不互相串号`() {
        val aliceGmail = account(username = "alice@gmail.com")
        val all = listOf(
            totp(id = 1L, account = "alice@outlook.com")
        )

        assertTrue(AccountTotpMatcher.match(aliceGmail, all).isEmpty())
    }

    @Test
    fun `账号同时有纯用户名与邮箱时不会误配另一域名的同前缀邮箱`() {
        val alice = account(username = "alice", email = "alice@gmail.com")
        val all = listOf(
            totp(id = 1L, account = "alice@outlook.com")
        )

        assertTrue(AccountTotpMatcher.match(alice, all).isEmpty())
    }

    // --------------------------------------------------- 3. 回收站软删过滤

    @Test
    fun `回收站软删除的 2FA 永不返回`() {
        val alice = account(username = "alice@gmail.com")
        val all = listOf(
            totp(id = 1L, account = "alice@gmail.com", deletedAt = 1_700_000_000_000L)
        )

        assertTrue(AccountTotpMatcher.match(alice, all).isEmpty())
    }

    // --------------------------------------------------- 4. 无 account 兜底行为

    @Test
    fun `无 account 的 2FA 在有精确命中时被排除`() {
        val alice = account(username = "alice@gmail.com")
        val all = listOf(
            totp(id = 1L, account = "alice@gmail.com"),
            totp(id = 2L, account = "")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(1L, result.single().entry.id)
        assertTrue(result.none { it.reason == LinkedTotpMatchReason.PLATFORM_FALLBACK })
    }

    @Test
    fun `无 account 的 2FA 在无精确命中时作为 PLATFORM_FALLBACK 返回`() {
        val alice = account(username = "alice@gmail.com")
        val all = listOf(
            totp(id = 1L, account = ""),
            totp(id = 2L, account = "   ")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(2, result.size)
        assertTrue(result.all { it.reason == LinkedTotpMatchReason.PLATFORM_FALLBACK })
    }

    // --------------------------------------------------- 5. 账号无身份时的保守兜底

    @Test
    fun `账号没有任何身份且同平台多条不同邮箱时一条都不返回`() {
        val anonymous = account(username = "", email = null)
        val all = listOf(
            totp(id = 1L, account = "bob@gmail.com"),
            totp(id = 2L, account = "charlie@gmail.com")
        )

        assertTrue(AccountTotpMatcher.match(anonymous, all).isEmpty())
    }

    @Test
    fun `账号没有任何身份但同平台只有一条时作为 PLATFORM_FALLBACK 返回`() {
        val anonymous = account(username = "", email = null)
        val all = listOf(totp(id = 1L, account = "someone@gmail.com"))

        val result = AccountTotpMatcher.match(anonymous, all)

        assertEquals(1, result.size)
        assertEquals(LinkedTotpMatchReason.PLATFORM_FALLBACK, result.single().reason)
    }

    // --------------------------------------------------- 6. Android 原生包名与中英标题兜底

    @Test
    fun `androidapp 包名场景同样严格隔离多账号`() {
        val alice = account(
            title = "Gmail",
            username = "alice@gmail.com",
            websiteUrl = "androidapp://com.google.android.gm"
        )
        val all = listOf(
            totp(id = 1L, issuer = "Google", account = "alice@gmail.com"),
            totp(id = 2L, issuer = "Google", account = "bob@gmail.com"),
            totp(id = 3L, issuer = "Google", account = "charlie@gmail.com")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(1L, result.single().entry.id)
    }

    @Test
    fun `英文网址配中文发行方时可通过标题补足且仍严格隔离多账号`() {
        val alice = account(
            title = "谷歌主号",
            username = "alice@gmail.com",
            websiteUrl = "https://accounts.google.com"
        )
        val all = listOf(
            totp(id = 1L, issuer = "谷歌", account = "alice@gmail.com"),
            totp(id = 2L, issuer = "谷歌", account = "bob@gmail.com"),
            totp(id = 3L, issuer = "谷歌", account = "charlie@gmail.com")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(1L, result.single().entry.id)
        assertEquals(LinkedTotpMatchReason.ACCOUNT_MATCH, result.single().reason)
    }

    @Test
    fun `未填写网址时按标题补足候选并仍做账号隔离`() {
        val alice = account(
            title = "Google 主号",
            username = "alice@gmail.com",
            websiteUrl = null
        )
        val all = listOf(
            totp(id = 1L, issuer = "Google", account = "alice@gmail.com"),
            totp(id = 2L, issuer = "Google", account = "bob@gmail.com"),
            totp(id = 3L, issuer = "Steam", account = "alice@gmail.com")
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(1, result.size)
        assertEquals(1L, result.single().entry.id)
    }

    // --------------------------------------------------- 7. 排序、截断与 matchEntry（速填复用）

    @Test
    fun `排序按 pinned 与 lastUsedAt 降序且默认截断 3 条`() {
        val alice = account(username = "alice@gmail.com")
        val all = listOf(
            totp(id = 1L, account = "alice@gmail.com", lastUsedAt = 100L),
            totp(id = 2L, account = "alice@gmail.com", lastUsedAt = 900L),
            totp(id = 3L, account = "alice@gmail.com", pinned = true, lastUsedAt = 10L),
            totp(id = 4L, account = "alice@gmail.com", lastUsedAt = 500L)
        )

        val result = AccountTotpMatcher.match(alice, all)

        assertEquals(listOf(3L, 2L, 4L), result.map { it.entry.id })
        assertEquals(1, AccountTotpMatcher.matchEntry(alice.entry, all, limit = 1).size)
        assertEquals(3L, AccountTotpMatcher.matchEntry(alice.entry, all, limit = 1).single().entry.id)
        assertTrue(AccountTotpMatcher.match(null, all).isEmpty())
        assertTrue(AccountTotpMatcher.match(alice, all, limit = 0).isEmpty())
    }
}
