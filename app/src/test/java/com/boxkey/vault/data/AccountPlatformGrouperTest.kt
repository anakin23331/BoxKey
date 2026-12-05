package com.boxkey.vault.data

import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AccountWithTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AccountPlatformGrouper] 的纯 JVM 单测（JUnit 4）。
 *
 * 这套断言锁死三件事：
 * 1. **平台归属只认包名 / 注册域**：登录邮箱的域名（`alice@163.com`）永远不参与，
 *    否则一个 GitHub 账号会被折叠进「网易邮箱」组；
 * 2. **合并必须保守**：多租户子域、不同内网 IP、跨域同名标题都不许合并；
 * 3. **顺序可复现**：折叠组出现在最高优先级成员的位置，组内保持 `HomeListSorter` 的相对顺序，
 *    快切胶囊的排序与标签也必须稳定。
 */
class AccountPlatformGrouperTest {

    // ------------------------------------------------------- 1. 多账号同平台合并

    @Test
    fun `网易邮箱 163 126 yeah 合并为一个折叠组`() {
        val items = listOf(
            wrapped(account(1, "网易邮箱", "https://mail.163.com")),
            wrapped(account(2, "网易邮箱 - 工作", "https://163.com")),
            wrapped(account(3, "网易邮箱 - 个人", "https://126.com")),
            wrapped(account(4, "网易邮箱", "https://yeah.net"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        assertEquals(1, rows.size)
        val group = rows.single() as AccountListRow.PlatformGroup
        assertEquals("brand:netease-mail", group.groupKey)
        assertEquals("网易邮箱", group.displayTitle)
        assertEquals(listOf(1L, 2L, 3L, 4L), group.items.map { it.entry.id })
        assertFalse(group.anyPinned)
    }

    @Test
    fun `谷歌多子域与 gmail 合并为一组`() {
        val items = listOf(
            wrapped(account(1, "Google", "https://accounts.google.com/signin")),
            wrapped(account(2, "Google 工作", "https://mail.google.com")),
            wrapped(account(3, "Google 个人", "https://gmail.com"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        val group = rows.single() as AccountListRow.PlatformGroup
        assertEquals("brand:google", group.groupKey)
        // 「Google」是「Google 工作」/「Google 个人」的最短公共前缀。
        assertEquals("Google", group.displayTitle)
        assertEquals(3, group.items.size)
    }

    @Test
    fun `微软与苹果别名各自归组`() {
        val microsoft = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "Microsoft", "https://outlook.com")),
                wrapped(account(2, "Microsoft 工作", "https://hotmail.com"))
            )
        ).single() as AccountListRow.PlatformGroup
        assertEquals("brand:microsoft", microsoft.groupKey)

        val apple = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "Apple", "https://apple.com")),
                wrapped(account(2, "Apple 备用", "https://icloud.com"))
            )
        ).single() as AccountListRow.PlatformGroup
        assertEquals("brand:apple", apple.groupKey)

        val qq = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "QQ 邮箱", "https://qq.com")),
                wrapped(account(2, "QQ 邮箱 - 工作", "https://foxmail.com"))
            )
        ).single() as AccountListRow.PlatformGroup
        assertEquals("brand:qq", qq.groupKey)
    }

    // -------------------------------------------------------- 2. 邮箱域名绝不参与

    @Test
    fun `登录邮箱是 163 的 GitHub 账号绝不与网易邮箱合并`() {
        val items = listOf(
            wrapped(account(1, "GitHub", "https://github.com", email = "user@163.com")),
            wrapped(account(2, "网易邮箱", "https://mail.163.com", email = "user@163.com"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        assertEquals(2, rows.size)
        assertTrue(rows.all { it is AccountListRow.Single })
        assertEquals(
            "web:github.com",
            AccountPlatformGrouper.rawPlatformKey(items[0].entry)
        )
        assertEquals(
            "brand:netease-mail",
            AccountPlatformGrouper.rawPlatformKey(items[1].entry)
        )
    }

    @Test
    fun `不同站点的相同邮箱地址不会被折叠`() {
        val items = listOf(
            wrapped(account(1, "GitHub", "https://github.com", email = "same@163.com")),
            wrapped(account(2, "GitLab", "https://gitlab.com", email = "same@163.com")),
            wrapped(account(3, "网易邮箱", "https://163.com", email = "same@163.com"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        assertEquals(3, rows.size)
        assertTrue(rows.all { it is AccountListRow.Single })
    }

    // -------------------------------------------------- 3. 多租户 / 内网地址隔离

    @Test
    fun `多租户子域各自成组绝不相同`() {
        val githubPages = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "Alice 博客", "https://alice.github.io")),
                wrapped(account(2, "Bob 博客", "https://bob.github.io"))
            )
        )
        assertEquals(2, githubPages.size)
        assertTrue(githubPages.all { it is AccountListRow.Single })

        val vercel = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "A 站", "https://a.vercel.app")),
                wrapped(account(2, "B 站", "https://b.vercel.app"))
            )
        )
        assertEquals(2, vercel.size)
        assertTrue(vercel.all { it is AccountListRow.Single })

        assertNotEquals(
            AccountPlatformGrouper.rawPlatformKey(account(1, "A", "https://alice.github.io")),
            AccountPlatformGrouper.rawPlatformKey(account(2, "B", "https://bob.github.io"))
        )
    }

    @Test
    fun `不同内网主机不合并但同主机不同端口合并`() {
        val differentHosts = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "NAS A", "http://192.168.1.10:8080")),
                wrapped(account(2, "NAS B", "http://192.168.1.20:8080"))
            )
        )
        assertEquals(2, differentHosts.size)
        assertTrue(differentHosts.all { it is AccountListRow.Single })

        val sameHostDifferentPorts = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "内网管理", "http://192.168.1.10:8080")),
                wrapped(account(2, "内网管理 备用", "http://192.168.1.10:9000"))
            )
        )
        val group = sameHostDifferentPorts.single() as AccountListRow.PlatformGroup
        assertEquals("web:192.168.1.10", group.groupKey)
        assertEquals(listOf(1L, 2L), group.items.map { it.entry.id })

        // localhost 与 127.0.0.1 是两个不同主机（不做任何地址归一）。
        val localhostVsLoopback = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "本地", "http://localhost:8080")),
                wrapped(account(2, "回环", "http://127.0.0.1:8080"))
            )
        )
        assertEquals(2, localhostVsLoopback.size)
    }

    // --------------------------------------------------------- 4. 原生 App 分组

    @Test
    fun `androidapp 相同包名合并不同包名分开`() {
        val merged = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱 App", "androidapp://com.netease.mail")),
                wrapped(account(2, "网易邮箱 App 工作", "ANDROIDAPP://COM.NetEase.Mail/"))
            )
        )
        val group = merged.single() as AccountListRow.PlatformGroup
        assertEquals("app:com.netease.mail", group.groupKey)

        val distinct = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱", "androidapp://com.netease.mail")),
                wrapped(account(2, "QQ 邮箱", "androidapp://com.tencent.androidqqmail"))
            )
        )
        assertEquals(2, distinct.size)
        assertTrue(distinct.all { it is AccountListRow.Single })

        // 同一个 App 的账号不会与它的官网账号合并（包名与域名是两个不同平台标识）。
        val appVsWeb = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱 App", "androidapp://com.netease.mail")),
                wrapped(account(2, "网易邮箱 网页", "https://mail.163.com"))
            )
        )
        assertEquals(2, appVsWeb.size)
        assertTrue(appVsWeb.all { it is AccountListRow.Single })
    }

    // ------------------------------------------------------- 5. 无网址按标题分组

    @Test
    fun `无网址账号按规范化标题精确合并`() {
        val merged = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "  网易邮箱  ")),
                wrapped(account(2, "网易邮箱"))
            )
        )
        val group = merged.single() as AccountListRow.PlatformGroup
        assertEquals("title:网易邮箱", group.groupKey)
        assertEquals(2, group.items.size)

        val separate = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱")),
                wrapped(account(2, "QQ 邮箱"))
            )
        )
        assertEquals(2, separate.size)
        assertTrue(separate.all { it is AccountListRow.Single })
    }

    @Test
    fun `标题规范化折叠连续空白并忽略大小写`() {
        val items = listOf(
            wrapped(account(1, "My   Bank")),
            wrapped(account(2, "  my bank  "))
        )
        val group = AccountPlatformGrouper.buildListRows(items)
            .single() as AccountListRow.PlatformGroup
        assertEquals("title:my bank", group.groupKey)
        assertEquals(2, group.items.size)
    }

    // ------------------------------------------------------- 6. 精确标题桥接

    @Test
    fun `精确标题桥接把无网址账号并入唯一平台`() {
        val items = listOf(
            wrapped(account(1, "网易邮箱", "https://mail.163.com")),
            wrapped(account(2, "网易邮箱")),
            wrapped(account(3, "网易邮箱 - 工作", "https://126.com"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        val group = rows.single() as AccountListRow.PlatformGroup
        assertEquals("brand:netease-mail", group.groupKey)
        assertEquals(listOf(1L, 2L, 3L), group.items.map { it.entry.id })
        // 无网址条目的「基础键」仍是标题键，只有「有效键」被桥接。
        assertEquals("title:网易邮箱", AccountPlatformGrouper.rawPlatformKey(items[1].entry))
    }

    @Test
    fun `同名标题跨多个域名时绝不桥接`() {
        val items = listOf(
            wrapped(account(1, "后台", "https://admin.alpha-corp.com")),
            wrapped(account(2, "后台", "https://admin.beta-corp.com")),
            wrapped(account(3, "后台"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        // 两个公司门户各自成条，无网址条目也不能被折进任何一边。
        assertEquals(3, rows.size)
        assertTrue(rows.all { it is AccountListRow.Single })
        assertEquals(
            listOf(1L, 2L, 3L),
            rows.map { (it as AccountListRow.Single).item.entry.id }
        )
    }

    @Test
    fun `同名标题对应两个包名时也不桥接`() {
        val items = listOf(
            wrapped(account(1, "邮箱", "androidapp://com.netease.mail")),
            wrapped(account(2, "邮箱", "androidapp://com.tencent.androidqqmail")),
            wrapped(account(3, "邮箱"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        assertEquals(3, rows.size)
        assertTrue(rows.all { it is AccountListRow.Single })
    }

    @Test
    fun `标题桥接到原生包名`() {
        val items = listOf(
            wrapped(account(1, "网易邮箱", "androidapp://com.netease.mail")),
            wrapped(account(2, "  网易邮箱 "))
        )

        val group = AccountPlatformGrouper.buildListRows(items)
            .single() as AccountListRow.PlatformGroup
        assertEquals("app:com.netease.mail", group.groupKey)
        assertEquals(2, group.items.size)
    }

    // --------------------------------------------------------- 7. 无法归组条目

    @Test
    fun `空标题空网址条目永不互合并`() {
        val items = listOf(
            wrapped(account(1, "", null)),
            wrapped(account(2, "   ", null)),
            wrapped(account(3, "", "   "))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        assertEquals(3, rows.size)
        assertTrue(rows.all { it is AccountListRow.Single })
        assertEquals(
            listOf(1L, 2L, 3L),
            rows.map { (it as AccountListRow.Single).item.entry.id }
        )
        assertNull(AccountPlatformGrouper.rawPlatformKey(items[0].entry))
        assertNull(AccountPlatformGrouper.rawPlatformKey(items[1].entry))
        assertNull(AccountPlatformGrouper.rawPlatformKey(items[2].entry))
    }

    @Test
    fun `无法归组条目与可分组条目混排时就地保持单条`() {
        val items = listOf(
            wrapped(account(1, "GitHub", "https://github.com")),
            wrapped(account(2, "", null)),
            wrapped(account(3, "GitHub 备用", "https://gist.github.com"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        assertEquals(2, rows.size)
        val group = rows[0] as AccountListRow.PlatformGroup
        assertEquals("web:github.com", group.groupKey)
        assertEquals(listOf(1L, 3L), group.items.map { it.entry.id })
        assertEquals(2L, (rows[1] as AccountListRow.Single).item.entry.id)
    }

    // ----------------------------------------------------------- 8. 开关与降级

    @Test
    fun `enabled 为 false 时全部平铺且保持原顺序`() {
        val items = listOf(
            wrapped(account(1, "网易邮箱", "https://mail.163.com")),
            wrapped(account(2, "网易邮箱 工作", "https://126.com")),
            wrapped(account(3, "GitHub", "https://github.com"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items, enabled = false)

        assertEquals(3, rows.size)
        assertTrue(rows.all { it is AccountListRow.Single })
        assertEquals(listOf(1L, 2L, 3L), rows.map { (it as AccountListRow.Single).item.entry.id })
    }

    @Test
    fun `少于两条时全部平铺`() {
        assertTrue(AccountPlatformGrouper.buildListRows(emptyList()).isEmpty())

        val single = listOf(wrapped(account(1, "网易邮箱", "https://mail.163.com")))
        val rows = AccountPlatformGrouper.buildListRows(single)
        assertEquals(1, rows.size)
        assertEquals(AccountListRow.Single(single[0]), rows[0])
    }

    @Test
    fun `单成员平台降级为单条`() {
        val items = listOf(
            wrapped(account(1, "GitHub", "https://github.com")),
            wrapped(account(2, "网易邮箱", "https://mail.163.com"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        assertEquals(2, rows.size)
        assertTrue(rows.all { it is AccountListRow.Single })
    }

    // -------------------------------------------------------------- 9. 顺序

    @Test
    fun `折叠组位置跟随最高优先级成员且组内保持输入顺序`() {
        // HomeListSorter 已把置顶的 126 账号排到首位。
        val items = listOf(
            wrapped(account(5, "网易邮箱", "https://126.com", pinned = true)),
            wrapped(account(1, "GitHub", "https://github.com")),
            wrapped(account(9, "网易邮箱 - 工作", "https://163.com")),
            wrapped(account(2, "GitLab", "https://gitlab.com"))
        )

        val rows = AccountPlatformGrouper.buildListRows(items)

        assertEquals(3, rows.size)
        val group = rows[0] as AccountListRow.PlatformGroup
        assertEquals("brand:netease-mail", group.groupKey)
        assertTrue(group.anyPinned)
        assertEquals(listOf(5L, 9L), group.items.map { it.entry.id })
        assertEquals(1L, (rows[1] as AccountListRow.Single).item.entry.id)
        assertEquals(2L, (rows[2] as AccountListRow.Single).item.entry.id)
    }

    @Test
    fun `anyPinned 反映组内任一成员置顶`() {
        val pinnedMember = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱", "https://163.com")),
                wrapped(account(2, "网易邮箱 工作", "https://126.com", pinned = true))
            )
        ).single() as AccountListRow.PlatformGroup
        assertTrue(pinnedMember.anyPinned)

        val nonePinned = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱", "https://163.com")),
                wrapped(account(2, "网易邮箱 工作", "https://126.com"))
            )
        ).single() as AccountListRow.PlatformGroup
        assertFalse(nonePinned.anyPinned)
    }

    // ------------------------------------------------------------ 10. 组标题

    @Test
    fun `displayTitle 取最短公共前缀`() {
        val group = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱 - 工作", "https://163.com")),
                wrapped(account(2, "网易邮箱 - 个人", "https://126.com")),
                wrapped(account(3, "网易邮箱", "https://yeah.net"))
            )
        ).single() as AccountListRow.PlatformGroup

        assertEquals("网易邮箱", group.displayTitle)
    }

    @Test
    fun `displayTitle 无公共前缀时按频率决胜`() {
        val group = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "工作邮箱", "https://accounts.google.com")),
                wrapped(account(2, "个人邮箱", "https://mail.google.com")),
                wrapped(account(3, "工作邮箱", "https://gmail.com"))
            )
        ).single() as AccountListRow.PlatformGroup

        assertEquals("工作邮箱", group.displayTitle)
    }

    @Test
    fun `displayTitle 频率平票时取排序后的第一条`() {
        val group = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "甲邮箱", "https://accounts.google.com")),
                wrapped(account(2, "乙邮箱", "https://mail.google.com"))
            )
        ).single() as AccountListRow.PlatformGroup

        assertEquals("甲邮箱", group.displayTitle)
    }

    @Test
    fun `displayTitle 频率按忽略大小写统计并保留首次出现的写法`() {
        val group = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "Gmail", "https://accounts.google.com")),
                wrapped(account(2, "GMAIL", "https://mail.google.com")),
                wrapped(account(3, "Outlook", "https://gmail.com"))
            )
        ).single() as AccountListRow.PlatformGroup

        assertEquals("Gmail", group.displayTitle)
    }

    @Test
    fun `displayTitle 组内标题全空时回退到域名品牌或包名`() {
        val webFallback = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "", "https://github.com")),
                wrapped(account(2, "   ", "https://gist.github.com"))
            )
        ).single() as AccountListRow.PlatformGroup
        assertEquals("github.com", webFallback.displayTitle)

        val brandFallback = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "", "https://163.com")),
                wrapped(account(2, "  ", "https://126.com"))
            )
        ).single() as AccountListRow.PlatformGroup
        assertEquals("网易邮箱", brandFallback.displayTitle)

        val appFallback = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "", "androidapp://com.netease.mail")),
                wrapped(account(2, " ", "androidapp://com.netease.mail"))
            )
        ).single() as AccountListRow.PlatformGroup
        assertEquals("com.netease.mail", appFallback.displayTitle)
    }

    // ---------------------------------------------------------- 11. 副标题预览

    @Test
    fun `subtitlePreview 两条成员不加省略号`() {
        val group = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱", "https://163.com", username = "alice")),
                wrapped(account(2, "网易邮箱 工作", "https://126.com", username = "bob"))
            )
        ).single() as AccountListRow.PlatformGroup

        assertEquals("alice · bob", group.subtitlePreview)
    }

    @Test
    fun `subtitlePreview 三条以上成员只取前两个并加省略号`() {
        val group = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱", "https://163.com", username = "alice")),
                wrapped(account(2, "网易邮箱 工作", "https://126.com", username = "bob")),
                wrapped(account(3, "网易邮箱 个人", "https://yeah.net", username = "carol"))
            )
        ).single() as AccountListRow.PlatformGroup

        assertEquals("alice · bob …", group.subtitlePreview)
    }

    @Test
    fun `subtitlePreview 跳过空白标识并回落到邮箱或标题`() {
        val group = AccountPlatformGrouper.buildListRows(
            listOf(
                wrapped(account(1, "网易邮箱", "https://163.com", username = "   ", email = "alice@163.com")),
                wrapped(account(2, "网易邮箱 工作", "https://126.com", username = "", email = null))
            )
        ).single() as AccountListRow.PlatformGroup

        assertEquals("alice@163.com · 网易邮箱 工作", group.subtitlePreview)
    }

    // ------------------------------------------------------- 12. 基础键与标识

    @Test
    fun `rawPlatformKey 各类网址的归属键`() {
        assertEquals(
            "web:github.com",
            AccountPlatformGrouper.rawPlatformKey(account(1, "GitHub", "https://gist.github.com/x"))
        )
        assertEquals(
            "web:github.com",
            AccountPlatformGrouper.rawPlatformKey(account(1, "GitHub", "  GitHub.COM  "))
        )
        assertEquals(
            "brand:netease-mail",
            AccountPlatformGrouper.rawPlatformKey(account(1, "网易", "https://mail.163.com"))
        )
        assertEquals(
            "app:com.netease.mail",
            AccountPlatformGrouper.rawPlatformKey(account(1, "网易", "androidapp://COM.Netease.Mail"))
        )
        assertEquals(
            "title:网易邮箱",
            AccountPlatformGrouper.rawPlatformKey(account(1, "  网易邮箱  "))
        )
        assertNull(AccountPlatformGrouper.rawPlatformKey(account(1, "   ", "   ")))
    }

    @Test
    fun `accountIdentifier 依次取用户名邮箱标题`() {
        assertEquals(
            "alice",
            AccountPlatformGrouper.accountIdentifier(
                account(1, "GitHub", username = "  alice  ", email = "alice@163.com")
            )
        )
        assertEquals(
            "alice@163.com",
            AccountPlatformGrouper.accountIdentifier(
                account(1, "GitHub", username = "   ", email = "  alice@163.com ")
            )
        )
        assertEquals(
            "GitHub",
            AccountPlatformGrouper.accountIdentifier(
                account(1, "  GitHub  ", username = "  ", email = "  ")
            )
        )
        assertEquals(
            "",
            AccountPlatformGrouper.accountIdentifier(
                account(1, "   ", username = "", email = null)
            )
        )
    }

    @Test
    fun `stableKey 单条按 id 折叠组按平台键`() {
        val single = AccountListRow.Single(wrapped(account(7, "GitHub", "https://github.com")))
        assertEquals("single:7", single.stableKey)

        val group = AccountListRow.PlatformGroup(
            groupKey = "web:github.com",
            displayTitle = "GitHub",
            subtitlePreview = "",
            anyPinned = false,
            items = emptyList()
        )
        assertEquals("group:web:github.com", group.stableKey)
    }

    // ----------------------------------------------------------- 13. 兄弟账号

    @Test
    fun `findSiblings 当前为空或已删除或不可分组时返回空`() {
        val github = account(1, "GitHub", "https://github.com")
        val other = account(2, "GitHub 备用", "https://github.com")

        assertTrue(AccountPlatformGrouper.findSiblings(null, listOf(github, other)).isEmpty())
        assertTrue(
            AccountPlatformGrouper.findSiblings(
                github.copy(deletedAt = 1_800_000_000_000L),
                listOf(github, other)
            ).isEmpty()
        )
        assertTrue(
            AccountPlatformGrouper.findSiblings(account(3, "   ", null), listOf(github, other)).isEmpty()
        )
        assertTrue(AccountPlatformGrouper.findSiblings(github, emptyList()).isEmpty())
    }

    @Test
    fun `findSiblings 同平台只有一条时返回空`() {
        val current = account(1, "GitHub", "https://github.com")
        val unrelated = account(2, "GitLab", "https://gitlab.com")

        assertTrue(
            AccountPlatformGrouper.findSiblings(current, listOf(current, unrelated)).isEmpty()
        )
    }

    @Test
    fun `findSiblings 按置顶最近使用更新时间与 id 排序`() {
        val current = account(1, "GitHub", "https://github.com", lastUsedAt = 100, updatedAt = 100)
        val accounts = listOf(
            current,
            account(2, "GitHub 置顶", "https://gist.github.com", pinned = true),
            account(3, "GitHub 常用", "https://github.com", lastUsedAt = 500),
            account(4, "GitHub 更新", "https://github.com", updatedAt = 900),
            account(5, "GitHub 更新 2", "https://github.com", updatedAt = 900)
        )

        val siblings = AccountPlatformGrouper.findSiblings(current, accounts)

        assertEquals(listOf(2L, 3L, 1L, 4L, 5L), siblings.map { it.entry.id })
        assertEquals(listOf("user2", "user3", "user1", "user4", "user5"), siblings.map { it.chipLabel })
    }

    @Test
    fun `findSiblings 排除软删除兄弟并按 id 去重`() {
        val current = account(1, "GitHub", "https://github.com")
        val accounts = listOf(
            current,
            account(2, "GitHub 已删除", "https://github.com", deletedAt = 1_800_000_000_000L),
            account(3, "GitHub 备用", "https://github.com"),
            account(3, "GitHub 备用 重复", "https://github.com")
        )

        val siblings = AccountPlatformGrouper.findSiblings(current, accounts)

        assertEquals(listOf(1L, 3L), siblings.map { it.entry.id })
    }

    @Test
    fun `findSiblings 当前不在列表中时自动补入`() {
        val current = account(9, "GitHub 刚编辑", "https://github.com")
        val accounts = listOf(account(1, "GitHub", "https://github.com"))

        val siblings = AccountPlatformGrouper.findSiblings(current, accounts)

        assertEquals(setOf(1L, 9L), siblings.map { it.entry.id }.toSet())
        assertTrue(siblings.any { it.entry.id == 9L })
    }

    @Test
    fun `findSiblings 复用 current 实例保证字段最新`() {
        val stale = account(1, "GitHub", "https://github.com", pinned = false)
        val current = stale.copy(pinned = true)
        val other = account(2, "GitHub 备用", "https://github.com")

        val siblings = AccountPlatformGrouper.findSiblings(current, listOf(stale, other))

        assertEquals(1L, siblings.first().entry.id)
        assertTrue(siblings.first().entry.pinned)
    }

    @Test
    fun `findSiblings 支持精确标题桥接`() {
        val current = account(2, "网易邮箱")
        val accounts = listOf(
            account(1, "网易邮箱", "https://mail.163.com"),
            current,
            account(3, "网易邮箱 - 工作", "https://126.com")
        )

        val siblings = AccountPlatformGrouper.findSiblings(current, accounts)

        assertEquals(setOf(1L, 2L, 3L), siblings.map { it.entry.id }.toSet())
    }

    @Test
    fun `findSiblings 跨域同名标题不桥接`() {
        val current = account(3, "后台")
        val accounts = listOf(
            account(1, "后台", "https://admin.alpha-corp.com"),
            account(2, "后台", "https://admin.beta-corp.com"),
            current
        )

        assertTrue(AccountPlatformGrouper.findSiblings(current, accounts).isEmpty())
    }

    @Test
    fun `findSiblings 胶囊标签重复时追加标题消歧`() {
        val current = account(1, "主号", "https://github.com", username = "alice")
        val accounts = listOf(
            current,
            account(2, "备用", "https://github.com", username = "alice")
        )

        val siblings = AccountPlatformGrouper.findSiblings(current, accounts)

        assertEquals(listOf("alice (主号)", "alice (备用)"), siblings.map { it.chipLabel })
        assertEquals(siblings.size, siblings.map { it.chipLabel.lowercase() }.toSet().size)
    }

    @Test
    fun `findSiblings 标签与标题相同时用序号消歧`() {
        val current = account(1, "alice", "https://github.com", username = "alice")
        val accounts = listOf(
            current,
            account(2, "alice", "https://github.com", username = "alice")
        )

        val siblings = AccountPlatformGrouper.findSiblings(current, accounts)

        assertEquals(listOf("alice #1", "alice #2"), siblings.map { it.chipLabel })
    }

    @Test
    fun `findSiblings 用户名为空时回落到邮箱标题或 id`() {
        val current = account(1, "网易邮箱", "https://163.com", username = "  ", email = "alice@163.com")
        val accounts = listOf(
            current,
            account(2, "网易邮箱 工作", "https://126.com", username = "", email = null),
            account(3, "网易邮箱 个人", "https://yeah.net", username = "", email = null)
        )

        val siblings = AccountPlatformGrouper.findSiblings(current, accounts)
        val labels = siblings.map { it.chipLabel }

        assertEquals("alice@163.com", labels[0])
        // 后两条主标签都回落到标题，互不相同 → 不追加任何消歧后缀。
        assertEquals(listOf("网易邮箱 工作", "网易邮箱 个人"), labels.drop(1))
        assertEquals(labels.size, labels.map { it.lowercase() }.toSet().size)
    }

    // --------------------------------------------------------------- 测试夹具

    private fun account(
        id: Long,
        title: String,
        websiteUrl: String? = null,
        username: String = "user$id",
        email: String? = null,
        pinned: Boolean = false,
        lastUsedAt: Long = 0,
        updatedAt: Long = 0,
        deletedAt: Long? = null
    ): AccountEntry = AccountEntry(
        id = id,
        title = title,
        username = username,
        password = "pass$id",
        email = email,
        websiteUrl = websiteUrl,
        pinned = pinned,
        lastUsedAt = lastUsedAt,
        createdAt = 0,
        updatedAt = updatedAt,
        deletedAt = deletedAt
    )

    private fun wrapped(entry: AccountEntry): AccountWithTags =
        AccountWithTags(entry = entry, tags = emptyList())
}
