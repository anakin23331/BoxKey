package com.boxkey.vault.autofill

import com.boxkey.vault.autofill.AutofillMatcher.OriginTrust
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.TotpEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AutofillMatcher] 的纯 JVM 单测（JUnit 4）。
 *
 * 这套断言锁死的是两件事：
 * 1. **域名归一**：主机 / 注册域 / 品牌词的切分必须稳定，否则同一站点会被拆成多组候选。
 * 2. **防钓鱼隔离**：浏览器拿不到域名、协议不是 http(s)、条目在回收站 —— 这三种情况必须
 *    一个候选都不返回。宁可少填一次，也不能把密码交给错误的站点。
 */
class AutofillMatcherTest {

    // ------------------------------------------------------------ 1. 注册域提取

    @Test
    fun `提取注册域：标准域名与多级子域`() {
        assertEquals("github.com", AutofillMatcher.extractBaseDomain("github.com"))
        assertEquals("github.com", AutofillMatcher.extractBaseDomain("login.github.com"))
        assertEquals("github.com", AutofillMatcher.extractBaseDomain("a.b.c.github.com"))
    }

    @Test
    fun `提取注册域：大写与首尾点空白被规范化`() {
        assertEquals("github.com", AutofillMatcher.extractBaseDomain("  GitHub.COM  "))
        assertEquals("github.com", AutofillMatcher.extractBaseDomain("www.github.com."))
    }

    @Test
    fun `提取注册域：www 前缀自然归并`() {
        assertEquals("github.com", AutofillMatcher.extractBaseDomain("www.github.com"))
    }

    @Test
    fun `提取注册域：两段公共后缀取最后三段`() {
        assertEquals("sina.com.cn", AutofillMatcher.extractBaseDomain("mail.sina.com.cn"))
        assertEquals("example.co.uk", AutofillMatcher.extractBaseDomain("login.example.co.uk"))
        assertEquals("yahoo.co.jp", AutofillMatcher.extractBaseDomain("www.yahoo.co.jp"))
        assertEquals("naver.co.kr", AutofillMatcher.extractBaseDomain("blog.naver.co.kr"))
    }

    @Test
    fun `提取注册域：IPv4 与 localhost 原样返回`() {
        assertEquals("192.168.1.1", AutofillMatcher.extractBaseDomain("192.168.1.1"))
        assertEquals("localhost", AutofillMatcher.extractBaseDomain("localhost"))
        assertEquals("intranet", AutofillMatcher.extractBaseDomain("intranet"))
    }

    @Test
    fun `品牌词取注册域第一段`() {
        assertEquals("github", AutofillMatcher.domainStem("github.com"))
        assertEquals("sina", AutofillMatcher.domainStem("sina.com.cn"))
        assertEquals("google", AutofillMatcher.domainStem("google.co.uk"))
    }

    // ------------------------------------------------------------ 2. 主机名提取

    @Test
    fun `提取主机：完整 URL 去掉路径查询与片段`() {
        assertEquals(
            "accounts.google.com",
            AutofillMatcher.extractHost("https://accounts.google.com/signin?a=1#top")
        )
        assertEquals("github.com", AutofillMatcher.extractHost("HTTP://GitHub.COM/Path"))
    }

    @Test
    fun `提取主机：纯域名与 host port 形式`() {
        assertEquals("github.com", AutofillMatcher.extractHost("github.com"))
        assertEquals("login.github.com", AutofillMatcher.extractHost("login.github.com:8443"))
        assertEquals("localhost", AutofillMatcher.extractHost("localhost:8080/admin"))
        assertEquals("192.168.1.1", AutofillMatcher.extractHost("192.168.1.1:8080/ui"))
    }

    @Test
    fun `提取主机：保留精确 www 不归并`() {
        assertEquals("www.github.com", AutofillMatcher.extractHost("https://www.github.com/x"))
    }

    @Test
    fun `提取主机：危险协议与空值返回 null`() {
        assertNull(AutofillMatcher.extractHost(null))
        assertNull(AutofillMatcher.extractHost("   "))
        assertNull(AutofillMatcher.extractHost("https://"))
        assertNull(AutofillMatcher.extractHost("javascript:alert(1)"))
        assertNull(AutofillMatcher.extractHost("file:///etc/hosts"))
        assertNull(AutofillMatcher.extractHost("mailto:a@b.com"))
        assertNull(AutofillMatcher.extractHost("about:blank"))
    }

    @Test
    fun `androidapp 协议不被当成 Web 主机`() {
        assertNull(AutofillMatcher.extractHost("androidapp://com.example.app"))
        assertEquals("com.example.app", AutofillMatcher.extractAndroidAppPackage("androidapp://com.example.app"))
        assertEquals(
            "com.github.android",
            AutofillMatcher.extractAndroidAppPackage("ANDROIDAPP://COM.GitHub.Android/")
        )
        assertNull(AutofillMatcher.extractAndroidAppPackage("https://github.com"))
        assertNull(AutofillMatcher.extractAndroidAppPackage("androidapp://"))
        assertNull(AutofillMatcher.extractAndroidAppPackage(null))
    }

    // ---------------------------------------------------------- 3. 浏览器 / 协议

    @Test
    fun `浏览器包名识别大小写不敏感`() {
        assertTrue(AutofillMatcher.isBrowserPackage("com.android.chrome"))
        assertTrue(AutofillMatcher.isBrowserPackage("COM.ANDROID.CHROME"))
        assertTrue(AutofillMatcher.isBrowserPackage("com.microsoft.emmx"))
        assertTrue(AutofillMatcher.isBrowserPackage("mark.via"))
        assertTrue(AutofillMatcher.isBrowserPackage("org.mozilla.firefox"))
        assertFalse(AutofillMatcher.isBrowserPackage("com.github.android"))
        assertFalse(AutofillMatcher.isBrowserPackage(""))
        assertFalse(AutofillMatcher.isBrowserPackage(null))
    }

    @Test
    fun `安全 Web 协议只放行 http https 与缺省`() {
        assertTrue(AutofillMatcher.isSafeWebScheme(null))
        assertTrue(AutofillMatcher.isSafeWebScheme(""))
        assertTrue(AutofillMatcher.isSafeWebScheme("   "))
        assertTrue(AutofillMatcher.isSafeWebScheme("https"))
        assertTrue(AutofillMatcher.isSafeWebScheme("HTTPS"))
        assertTrue(AutofillMatcher.isSafeWebScheme("http"))
        assertFalse(AutofillMatcher.isSafeWebScheme("javascript"))
        assertFalse(AutofillMatcher.isSafeWebScheme("file"))
        assertFalse(AutofillMatcher.isSafeWebScheme("data"))
        assertFalse(AutofillMatcher.isSafeWebScheme("content"))
        assertFalse(AutofillMatcher.isSafeWebScheme("about"))
    }

    // ---------------------------------------------------------- 4. 包名品牌词

    @Test
    fun `包名品牌词过滤通用段与短段`() {
        assertEquals(listOf("github"), AutofillMatcher.extractPackageTokens("com.github.android"))
        assertEquals(listOf("zhihu"), AutofillMatcher.extractPackageTokens("com.zhihu.android"))
        assertEquals(listOf("example"), AutofillMatcher.extractPackageTokens("com.example.my.app"))
        assertEquals(listOf("github"), AutofillMatcher.extractPackageTokens("COM.GITHUB.ANDROID"))
        assertTrue(AutofillMatcher.extractPackageTokens("com.android.app").isEmpty())
        assertTrue(AutofillMatcher.extractPackageTokens(null).isEmpty())
    }

    // ------------------------------------------------------------ 5. 网页账号匹配

    @Test
    fun `网页匹配：精确主机优于同主域子域优于标题词干`() {
        val entries = listOf(
            account(1, "GitHub 主号", "https://github.com/login"),
            account(2, "Gist 备份", "https://gist.github.com/x"),
            account(3, "github", null),
            account(4, "淘宝", "https://taobao.com")
        )
        val matched = AutofillMatcher.matchAccounts(entries, "github.com", "https")
        assertEquals(listOf(1L, 2L, 3L), matched.map { it.id })
    }

    @Test
    fun `网页匹配：www 前缀视为同一主机仍得最高分`() {
        val entries = listOf(
            account(1, "GitHub 带 www", "https://www.github.com"),
            account(2, "GitHub 子域", "https://gist.github.com")
        )
        val matched = AutofillMatcher.matchAccounts(entries, "github.com", "https")
        assertEquals(listOf(1L, 2L), matched.map { it.id })
    }

    @Test
    fun `网页匹配：同主域跨子域相互命中`() {
        val entries = listOf(
            account(1, "Google 邮箱", "https://mail.google.com"),
            account(2, "其它站点", "https://example.com")
        )
        val matched = AutofillMatcher.matchAccounts(entries, "https://accounts.google.com/signin", "https")
        assertEquals(listOf(1L), matched.map { it.id })
    }

    @Test
    fun `网页匹配：标题包含品牌词得低分且排在精准之后`() {
        // 低分兜底只对「没填网址」的账号生效：它们本来就不绑定任何站点，只能靠标题提示。
        val entries = listOf(
            account(1, "GitHub 工作号"),
            account(2, "github")
        )
        val matched = AutofillMatcher.matchAccounts(entries, "github.com", "https")
        // 标题精确 65 > 标题包含 50。
        assertEquals(listOf(2L, 1L), matched.map { it.id })
    }

    @Test
    fun `网页匹配：备注包含域名也可命中`() {
        // 同上：只有未绑定网址的账号才允许用备注里的域名做低分提示。
        val entries = listOf(
            account(1, "工作邮箱", notes = "GitHub 企业版：github.com")
        )
        val matched = AutofillMatcher.matchAccounts(entries, "login.github.com", "https")
        assertEquals(listOf(1L), matched.map { it.id })
    }

    @Test
    fun `防钓鱼：已绑定 github 的账号绝不被相似钓鱼域通过标题命中`() {
        val entries = listOf(
            account(1, "GitHub 主号", "https://github.com"),
            account(2, "GitHub 备用", "https://github.com", notes = "github 主号的备用"),
            account(3, "GitHub 工作号", "https://gitlab.com")
        )
        // 钓鱼站：标题 / 备注里的 github 再多，也不给任何分数。
        listOf("github.evil.xyz", "github.com.evil.tld", "github-login.xyz").forEach { host ->
            assertTrue(
                "已绑定域名的账号不得被 $host 命中",
                AutofillMatcher.matchAccounts(entries, host, "https").isEmpty()
            )
        }
        // 真正回到 github.com 时仍然正常命中。
        assertEquals(listOf(1L, 2L), AutofillMatcher.matchAccounts(entries, "github.com", "https").map { it.id })
    }

    @Test
    fun `防钓鱼：已绑定 gitlab 的账号绝不被 github 通过标题命中`() {
        val entries = listOf(
            account(1, "GitHub 工作号", "https://gitlab.com"),
            account(2, "GitHub 工作号（备注版）", "https://gitlab.com", notes = "github.com 镜像")
        )
        assertTrue(AutofillMatcher.matchAccounts(entries, "github.com", "https").isEmpty())
        // 访问 gitlab.com 时才命中。
        assertEquals(listOf(1L, 2L), AutofillMatcher.matchAccounts(entries, "gitlab.com", "https").map { it.id })
    }

    @Test
    fun `网页匹配：同分时 pinned 优先于 lastUsedAt`() {
        val entries = listOf(
            account(1, "A", "https://a.github.com", pinned = false, lastUsedAt = 500),
            account(2, "B", "https://b.github.com", pinned = true, lastUsedAt = 0),
            account(3, "C", "https://c.github.com", pinned = false, lastUsedAt = 900)
        )
        val matched = AutofillMatcher.matchAccounts(entries, "github.com", "https")
        assertEquals(listOf(2L, 3L, 1L), matched.map { it.id })
    }

    @Test
    fun `网页匹配：低分置顶条目不能越过精准主机`() {
        val entries = listOf(
            account(1, "Gist 备份", "https://gist.github.com", pinned = true, lastUsedAt = 9_999),
            account(2, "GitHub 主号", "https://github.com")
        )
        val matched = AutofillMatcher.matchAccounts(entries, "github.com", "https")
        // 分数优先于 pinned：85 分的置顶条目仍排在 100 分之后。
        assertEquals(listOf(2L, 1L), matched.map { it.id })
    }

    @Test
    fun `网页匹配：同分时 updatedAt 与 id 依次决胜`() {
        val entries = listOf(
            account(7, "X", "https://x.github.com", updatedAt = 100),
            account(5, "Y", "https://y.github.com", updatedAt = 200),
            account(9, "Z", "https://z.github.com", updatedAt = 200)
        )
        val matched = AutofillMatcher.matchAccounts(entries, "github.com", "https")
        // Y 与 Z 的 updatedAt 相同，按 id 升序；X 的 updatedAt 最小。
        assertEquals(listOf(5L, 9L, 7L), matched.map { it.id })
    }

    // --------------------------------------------------------- 6. 防钓鱼隔离

    @Test
    fun `防钓鱼：浏览器没有域名时绝不按标题或应用名匹配`() {
        val entries = listOf(
            account(1, "Chrome"),
            account(2, "Google Chrome 账号"),
            account(3, "Chrome 密码")
        )
        listOf("com.android.chrome", "com.microsoft.emmx", "mark.via").forEach { pkg ->
            assertTrue(
                "浏览器包名 $pkg 在无域名时必须返回空",
                AutofillMatcher.matchAccounts(entries, null, null, pkg, "Chrome").isEmpty()
            )
        }
        // 空白域名（空白页 / 解析失败）同样按「无域名」处理。
        assertTrue(
            AutofillMatcher.matchAccounts(entries, "   ", null, "com.android.chrome", "Chrome").isEmpty()
        )
    }

    @Test
    fun `防钓鱼：不安全协议即使域名命中也不匹配`() {
        val entries = listOf(account(1, "GitHub", "https://github.com"))
        assertEquals(1, AutofillMatcher.matchAccounts(entries, "github.com", "https").size)
        listOf("javascript", "file", "data", "content", "about").forEach { scheme ->
            assertTrue(
                "scheme=$scheme 必须隔离",
                AutofillMatcher.matchAccounts(entries, "github.com", scheme).isEmpty()
            )
        }
    }

    @Test
    fun `防钓鱼：浏览器拿到域名时只按网页规则匹配`() {
        val entries = listOf(
            account(1, "GitHub", "https://github.com"),
            account(2, "Chrome", null)
        )
        val matched = AutofillMatcher.matchAccounts(
            entries, "github.com", "https", "com.android.chrome", "Chrome"
        )
        assertEquals(listOf(1L), matched.map { it.id })
    }

    @Test
    fun `回收站条目绝不出现在匹配结果中`() {
        val entries = listOf(
            account(1, "GitHub 已删除", "https://github.com", deletedAt = 1_800_000_000_000L),
            account(2, "GitHub 备用", "https://github.com")
        )
        val matched = AutofillMatcher.matchAccounts(entries, "github.com", "https")
        assertEquals(listOf(2L), matched.map { it.id })
    }

    // ------------------------------------------------------------ 7. 原生 App 匹配

    @Test
    fun `原生匹配：androidapp 精确包名得最高分`() {
        val entries = listOf(
            account(1, "GitHub 主号", "androidapp://com.github.android"),
            account(2, "GitHub 网页", "https://github.com")
        )
        val matched = AutofillMatcher.matchAccounts(
            entries, null, null, "com.github.android", "GitHub"
        )
        assertEquals(listOf(1L, 2L), matched.map { it.id })
    }

    @Test
    fun `原生匹配：包名品牌词命中标题与注册域`() {
        val entries = listOf(
            account(1, "知乎", "https://www.zhihu.com"),
            account(2, "Zhihu", null),
            account(3, "知乎日报", null),
            account(4, "淘宝", "https://taobao.com")
        )
        val matched = AutofillMatcher.matchAccounts(
            entries, null, null, "com.zhihu.android", "知乎"
        )
        // 注册域品牌词 80 > 标题精确 75 > 标题包含 55。
        assertEquals(listOf(1L, 2L, 3L), matched.map { it.id })
    }

    @Test
    fun `原生匹配：中文应用名精确与包含`() {
        val entries = listOf(
            account(1, "微信"),
            account(2, "微信小号"),
            account(3, "支付宝")
        )
        val matched = AutofillMatcher.matchAccounts(
            entries, null, null, "com.tencent.mm", "微信"
        )
        assertEquals(listOf(1L, 2L), matched.map { it.id })
    }

    @Test
    fun `原生匹配：备注包含包名可命中`() {
        val entries = listOf(
            account(1, "工作账号", null, notes = "备用：com.github.android")
        )
        val matched = AutofillMatcher.matchAccounts(
            entries, null, null, "com.github.android", "GitHub"
        )
        assertEquals(listOf(1L), matched.map { it.id })
    }

    // ---------------------------------------------------------------- 8. 2FA

    @Test
    fun `2FA 网页：注册域品牌词精确匹配优于包含`() {
        val entries = listOf(
            totp(1, "GitHub"),
            totp(2, "GitHub Work"),
            totp(3, "Google")
        )
        val matched = AutofillMatcher.matchTotps(entries, "github.com", "https")
        assertEquals(listOf(1L, 2L), matched.map { it.id })
    }

    @Test
    fun `2FA 网页：pinned 与 lastUsedAt 决胜`() {
        val entries = listOf(
            totp(1, "GitHub", lastUsedAt = 900),
            totp(2, "GitHub", pinned = true)
        )
        val matched = AutofillMatcher.matchTotps(entries, "github.com", "https")
        assertEquals(listOf(2L, 1L), matched.map { it.id })
    }

    @Test
    fun `2FA 网页：备注命中域名得低分`() {
        val entries = listOf(
            totp(1, "工作备用", notes = "github.com 二次验证"),
            totp(2, "支付宝")
        )
        val matched = AutofillMatcher.matchTotps(entries, "login.github.com", "https")
        assertEquals(listOf(1L), matched.map { it.id })
    }

    @Test
    fun `2FA 防钓鱼：浏览器无域名返回空且不安全协议返回空`() {
        val entries = listOf(totp(1, "Chrome"), totp(2, "Google"))
        listOf("com.android.chrome", "com.microsoft.emmx", "mark.via").forEach { pkg ->
            assertTrue(
                AutofillMatcher.matchTotps(entries, null, null, pkg, "Chrome").isEmpty()
            )
        }
        val githubTotp = listOf(totp(1, "GitHub"))
        assertTrue(AutofillMatcher.matchTotps(githubTotp, "github.com", "javascript").isEmpty())
        assertTrue(AutofillMatcher.matchTotps(githubTotp, "github.com", "file").isEmpty())
    }

    @Test
    fun `2FA 原生：应用名与包名品牌词匹配`() {
        val entries = listOf(
            totp(1, "知乎"),
            totp(2, "Zhihu"),
            totp(3, "微信")
        )
        val matched = AutofillMatcher.matchTotps(
            entries, null, null, "com.zhihu.android", "知乎"
        )
        assertEquals(listOf(1L, 2L), matched.map { it.id })
    }

    @Test
    fun `2FA 回收站条目被忽略`() {
        val entries = listOf(
            totp(1, "GitHub", deletedAt = 1L),
            totp(2, "GitHub")
        )
        val matched = AutofillMatcher.matchTotps(entries, "github.com", "https")
        assertEquals(listOf(2L), matched.map { it.id })
    }

    // ---------------------------------------------------------- 9. 标题建议

    @Test
    fun `标题建议：网页子域归一为注册域`() {
        assertEquals("github.com", AutofillMatcher.suggestTitle("login.github.com", null, null))
        assertEquals(
            "sina.com.cn",
            AutofillMatcher.suggestTitle("https://mail.sina.com.cn/inbox", null, null)
        )
        assertEquals("192.168.1.1", AutofillMatcher.suggestTitle("192.168.1.1", null, null))
    }

    @Test
    fun `标题建议：原生应用名与非浏览器包名`() {
        assertEquals(
            "GitHub",
            AutofillMatcher.suggestTitle(null, "GitHub", "com.github.android")
        )
        assertEquals("微信", AutofillMatcher.suggestTitle(null, " 微信 ", "com.tencent.mm"))
    }

    @Test
    fun `标题建议：品牌词与兜底`() {
        assertEquals("zhihu", AutofillMatcher.suggestTitle(null, null, "com.zhihu.android"))
        assertEquals("新账号", AutofillMatcher.suggestTitle(null, null, null))
        assertEquals("新账号", AutofillMatcher.suggestTitle("  ", "   ", "  "))
        // 浏览器包名不拿应用名当标题（否则会存出一堆「Chrome」），退到包名品牌词。
        assertEquals("chrome", AutofillMatcher.suggestTitle(null, "Chrome", "com.android.chrome"))
    }

    // ------------------------------------------------- 10. 多租户后缀隔离

    @Test
    fun `多租户后缀：子域注册域互相隔离`() {
        assertEquals("evil.github.io", AutofillMatcher.extractBaseDomain("evil.github.io"))
        assertEquals("good.github.io", AutofillMatcher.extractBaseDomain("good.github.io"))
        assertNotEquals(
            AutofillMatcher.extractBaseDomain("evil.github.io"),
            AutofillMatcher.extractBaseDomain("good.github.io")
        )
        // 更深的子域也只取最后三段，仍然各自隔离。
        assertEquals("evil.github.io", AutofillMatcher.extractBaseDomain("login.evil.github.io"))

        assertEquals("a.vercel.app", AutofillMatcher.extractBaseDomain("a.vercel.app"))
        assertEquals("b.vercel.app", AutofillMatcher.extractBaseDomain("b.vercel.app"))
        assertNotEquals(
            AutofillMatcher.extractBaseDomain("a.vercel.app"),
            AutofillMatcher.extractBaseDomain("b.vercel.app")
        )

        // 后缀本身（两段）不该被进一步切分。
        assertEquals("github.io", AutofillMatcher.extractBaseDomain("github.io"))
        assertTrue(AutofillMatcher.isMultiTenantHost("evil.github.io"))
        assertTrue(AutofillMatcher.isMultiTenantHost("github.vercel.app"))
        assertFalse(AutofillMatcher.isMultiTenantHost("github.com"))
        assertFalse(AutofillMatcher.isMultiTenantHost("github.io"))
    }

    @Test
    fun `多租户后缀：不同租户的账号互不匹配`() {
        val pages = listOf(account(1, "我的博客", "https://good.github.io"))
        assertTrue(
            AutofillMatcher.matchAccounts(pages, "https://evil.github.io", "https").isEmpty()
        )
        assertEquals(
            listOf(1L),
            AutofillMatcher.matchAccounts(pages, "https://good.github.io", "https").map { it.id }
        )

        val vercel = listOf(
            account(1, "A 站", "https://a.vercel.app"),
            account(2, "B 站", "https://b.vercel.app")
        )
        assertEquals(
            listOf(2L),
            AutofillMatcher.matchAccounts(vercel, "https://b.vercel.app", "https").map { it.id }
        )
    }

    // --------------------------------------------------- 11. 来源可信度评估

    @Test
    fun `本机与内网主机判定`() {
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("localhost"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("  LocalHost:8080  "))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("dev.localhost"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("nas.local"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("127.0.0.1"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("10.1.2.3:443"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("192.168.0.10"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("172.16.0.1"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("172.31.255.255"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("[::1]"))
        assertTrue(AutofillMatcher.isLocalOrPrivateHost("::1"))

        assertFalse(AutofillMatcher.isLocalOrPrivateHost(null))
        assertFalse(AutofillMatcher.isLocalOrPrivateHost(""))
        assertFalse(AutofillMatcher.isLocalOrPrivateHost("github.com"))
        assertFalse(AutofillMatcher.isLocalOrPrivateHost("127.0.0.1.evil.com"))
        assertFalse(AutofillMatcher.isLocalOrPrivateHost("128.0.0.1"))
        assertFalse(AutofillMatcher.isLocalOrPrivateHost("172.15.0.1"))
        assertFalse(AutofillMatcher.isLocalOrPrivateHost("172.32.0.1"))
        assertFalse(AutofillMatcher.isLocalOrPrivateHost("192.169.0.1"))
        // 非法 IPv4 段值不应被当成内网地址。
        assertFalse(AutofillMatcher.isLocalOrPrivateHost("10.0.0.999"))
    }

    @Test
    fun `来源可信度：Chrome HTTPS 为最高可信`() {
        assertEquals(
            OriginTrust.TRUSTED_BROWSER_HTTPS,
            AutofillMatcher.assessOriginTrust("https://github.com/login", "https", "com.android.chrome")
        )
        // 缺 scheme 时按 https 处理（部分定制 ROM 不传）。
        assertEquals(
            OriginTrust.TRUSTED_BROWSER_HTTPS,
            AutofillMatcher.assessOriginTrust("github.com", null, "com.android.chrome")
        )
    }

    @Test
    fun `来源可信度：浏览器访问本机与内网 HTTP 仍可信`() {
        listOf("localhost:8080", "https://192.168.1.1", "10.0.0.5", "172.20.1.1", "[::1]:8080").forEach { host ->
            assertEquals(
                "host=$host 应为本机内网 HTTP",
                OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP,
                AutofillMatcher.assessOriginTrust(host, "http", "com.android.chrome")
            )
        }
    }

    @Test
    fun `来源可信度：公网 HTTP 不可信`() {
        assertEquals(
            OriginTrust.UNTRUSTED_PUBLIC_HTTP,
            AutofillMatcher.assessOriginTrust("http://github.com", "http", "com.android.chrome")
        )
        // 172.32 / 172.15 不属于 172.16-172.31 私有段，必须拒绝。
        assertEquals(
            OriginTrust.UNTRUSTED_PUBLIC_HTTP,
            AutofillMatcher.assessOriginTrust("172.32.0.1", "http", "com.android.chrome")
        )
        assertEquals(
            OriginTrust.UNTRUSTED_PUBLIC_HTTP,
            AutofillMatcher.assessOriginTrust("127.0.0.1.evil.com", "http", "com.android.chrome")
        )
    }

    @Test
    fun `来源可信度：非浏览器 App 带域名视为内嵌 WebView`() {
        assertEquals(
            OriginTrust.EMBEDDED_WEBVIEW_IN_APP,
            AutofillMatcher.assessOriginTrust("https://github.com", "https", "com.evil.app")
        )
        assertEquals(
            OriginTrust.EMBEDDED_WEBVIEW_IN_APP,
            AutofillMatcher.assessOriginTrust("https://github.com", "https", "com.github.android")
        )
    }

    @Test
    fun `来源可信度：原生 App 与浏览器无域名`() {
        assertEquals(
            OriginTrust.NATIVE_APP,
            AutofillMatcher.assessOriginTrust(null, null, "com.github.android")
        )
        assertEquals(
            OriginTrust.NATIVE_APP,
            AutofillMatcher.assessOriginTrust("   ", null, null)
        )
        assertEquals(
            OriginTrust.BLOCKED,
            AutofillMatcher.assessOriginTrust(null, null, "com.android.chrome")
        )
        assertEquals(
            OriginTrust.BLOCKED,
            AutofillMatcher.assessOriginTrust("   ", null, "mark.via")
        )
    }

    @Test
    fun `来源可信度：javascript 与 file 协议一律 BLOCKED`() {
        assertEquals(
            OriginTrust.BLOCKED,
            AutofillMatcher.assessOriginTrust("javascript:alert(1)", "javascript", "com.android.chrome")
        )
        assertEquals(
            OriginTrust.BLOCKED,
            AutofillMatcher.assessOriginTrust("https://github.com", "javascript", "com.android.chrome")
        )
        assertEquals(
            OriginTrust.BLOCKED,
            AutofillMatcher.assessOriginTrust("file:///etc/hosts", "file", "com.android.chrome")
        )
        assertEquals(
            OriginTrust.BLOCKED,
            AutofillMatcher.assessOriginTrust("github.com", "file", "com.android.chrome")
        )
    }

    // ------------------------------------------- 12. 免确认直出：账号

    @Test
    fun `自动填充账号：Chrome HTTPS 只直出 85 分以上`() {
        val entries = listOf(
            account(1, "GitHub 主号", "https://github.com"),
            account(2, "Gist 备份", "https://gist.github.com"),
            account(3, "github", null),                       // 标题精确 65 → 不直出
            account(4, "GitHub 工作号", null, notes = "github.com"), // 备注 40 → 不直出
            account(5, "GitLab", "https://gitlab.com")
        )
        val matched = AutofillMatcher.matchAccountsForAutoFill(
            entries, "https://github.com/login", "https", "com.android.chrome", "Chrome"
        )
        assertEquals(listOf(1L, 2L), matched.map { it.id })
    }

    @Test
    fun `自动填充账号：钓鱼站与无网址标题词均不直出`() {
        val entries = listOf(
            account(1, "GitHub 主号", "https://github.com"),
            account(2, "github", null)
        )
        listOf("github.evil.xyz", "github.com.evil.tld", "github.io.evil.xyz").forEach { host ->
            assertTrue(
                "钓鱼站 $host 不得直出任何账号",
                AutofillMatcher.matchAccountsForAutoFill(
                    entries, host, "https", "com.android.chrome", "Chrome"
                ).isEmpty()
            )
        }
    }

    @Test
    fun `自动填充账号：公网 HTTP 与内嵌 WebView 一律空`() {
        val entries = listOf(account(1, "GitHub 主号", "https://github.com"))
        assertTrue(
            AutofillMatcher.matchAccountsForAutoFill(
                entries, "http://github.com", "http", "com.android.chrome"
            ).isEmpty()
        )
        // 非浏览器包名上报 webDomain → 内嵌 WebView，绝不直出。
        assertTrue(
            AutofillMatcher.matchAccountsForAutoFill(
                entries, "https://github.com", "https", "com.evil.app"
            ).isEmpty()
        )
        // 浏览器无域名 → BLOCKED。
        assertTrue(
            AutofillMatcher.matchAccountsForAutoFill(
                entries, null, null, "com.android.chrome", "Chrome"
            ).isEmpty()
        )
        // 不安全协议 → BLOCKED。
        assertTrue(
            AutofillMatcher.matchAccountsForAutoFill(
                entries, "https://github.com", "javascript", "com.android.chrome"
            ).isEmpty()
        )
    }

    @Test
    fun `自动填充账号：本机 HTTP 可直出精确匹配`() {
        val entries = listOf(
            account(1, "本地开发", "http://localhost:8080"),
            account(2, "内网管理", "http://192.168.1.1")
        )
        assertEquals(
            listOf(1L),
            AutofillMatcher.matchAccountsForAutoFill(
                entries, "localhost:8080", "http", "com.android.chrome"
            ).map { it.id }
        )
        assertEquals(
            listOf(2L),
            AutofillMatcher.matchAccountsForAutoFill(
                entries, "http://192.168.1.1/login", "http", "com.android.chrome"
            ).map { it.id }
        )
    }

    @Test
    fun `自动填充账号：恶意 App 伪造应用名不直出`() {
        val entries = listOf(
            account(1, "GitHub", null),
            account(2, "GitHub 账号", null),
            account(3, "GitHub 主号", "https://github.com")
        )
        // 包名与标题毫无关系，仅把应用名伪装成 GitHub：一条都不能直出。
        assertTrue(
            AutofillMatcher.matchAccountsForAutoFill(
                entries, null, null, "com.evil.app", "GitHub"
            ).isEmpty()
        )
    }

    @Test
    fun `自动填充账号：原生 App 仅精确 androidapp 绑定直出`() {
        val entries = listOf(
            account(1, "GitHub App", "androidapp://com.github.android"),
            account(2, "GitHub 网页", "https://github.com"),
            account(3, "GitHub", null)
        )
        val matched = AutofillMatcher.matchAccountsForAutoFill(
            entries, null, null, "com.github.android", "GitHub"
        )
        assertEquals(listOf(1L), matched.map { it.id })
    }

    @Test
    fun `自动填充账号：回收站条目被过滤`() {
        val entries = listOf(
            account(1, "GitHub 已删除", "https://github.com", deletedAt = 1L),
            account(2, "GitHub 备用", "https://github.com")
        )
        val matched = AutofillMatcher.matchAccountsForAutoFill(
            entries, "github.com", "https", "com.android.chrome"
        )
        assertEquals(listOf(2L), matched.map { it.id })
    }

    // --------------------------------------------- 13. 免确认直出：2FA

    @Test
    fun `自动填充 2FA：Chrome HTTPS 仅精确域名直出`() {
        val entries = listOf(
            totp(1, "GitHub"),
            totp(2, "github.com"),
            totp(3, "GitHub Work"),      // 包含匹配不得直出
            totp(4, "工作备用", notes = "github.com 二次验证"), // 备注不得直出
            totp(5, "Google")
        )
        val matched = AutofillMatcher.matchTotpsForAutoFill(
            entries, "https://github.com/session", "https", "com.android.chrome", "Chrome"
        )
        assertEquals(listOf(2L, 1L), matched.map { it.id })
    }

    @Test
    fun `自动填充 2FA：claws com 不误匹配 aws`() {
        val entries = listOf(totp(1, "aws"), totp(2, "AWS"))
        assertTrue(
            AutofillMatcher.matchTotpsForAutoFill(
                entries, "claws.com", "https", "com.android.chrome"
            ).isEmpty()
        )
        // 认证确认页同样不得反向包含命中。
        assertTrue(AutofillMatcher.matchTotps(entries, "claws.com", "https").isEmpty())
        // 真正访问 aws.com 时才命中（品牌词精确匹配）。
        assertEquals(
            listOf(1L, 2L),
            AutofillMatcher.matchTotpsForAutoFill(
                entries, "https://aws.com", "https", "com.android.chrome"
            ).map { it.id }
        )
    }

    @Test
    fun `自动填充 2FA：公网 HTTP 与内嵌 WebView 一律空`() {
        val entries = listOf(totp(1, "GitHub"))
        assertTrue(
            AutofillMatcher.matchTotpsForAutoFill(
                entries, "http://github.com", "http", "com.android.chrome"
            ).isEmpty()
        )
        assertTrue(
            AutofillMatcher.matchTotpsForAutoFill(
                entries, "https://github.com", "https", "com.evil.app"
            ).isEmpty()
        )
        assertTrue(
            AutofillMatcher.matchTotpsForAutoFill(
                entries, null, null, "com.android.chrome", "Chrome"
            ).isEmpty()
        )
        assertTrue(
            AutofillMatcher.matchTotpsForAutoFill(
                entries, "https://github.com", "file", "com.android.chrome"
            ).isEmpty()
        )
    }

    @Test
    fun `自动填充 2FA：多租户子域不靠品牌词直出`() {
        val entries = listOf(totp(1, "GitHub"), totp(2, "github"))
        // github.vercel.app 上的「github」品牌词毫无所有权含义。
        assertTrue(
            AutofillMatcher.matchTotpsForAutoFill(
                entries, "https://github.vercel.app", "https", "com.android.chrome"
            ).isEmpty()
        )
        assertTrue(
            AutofillMatcher.matchTotpsForAutoFill(
                entries, "https://github.evil.github.io", "https", "com.android.chrome"
            ).isEmpty()
        )
        // 非多租户域的品牌词精确匹配仍然放行。
        assertEquals(
            listOf(1L, 2L),
            AutofillMatcher.matchTotpsForAutoFill(
                entries, "https://github.com", "https", "com.android.chrome"
            ).map { it.id }
        )
    }

    @Test
    fun `自动填充 2FA：恶意 App 伪造应用名不直出`() {
        val entries = listOf(totp(1, "GitHub"), totp(2, "github"))
        assertTrue(
            AutofillMatcher.matchTotpsForAutoFill(
                entries, null, null, "com.evil.app", "GitHub"
            ).isEmpty()
        )
    }

    @Test
    fun `自动填充 2FA：原生 App 仅 issuer 等于包名时直出`() {
        val entries = listOf(
            totp(1, "com.github.android"),
            totp(2, "GitHub"),
            totp(3, "com.tencent.mm")
        )
        val matched = AutofillMatcher.matchTotpsForAutoFill(
            entries, null, null, "com.github.android", "GitHub"
        )
        assertEquals(listOf(1L), matched.map { it.id })
    }

    // ------------------------------------------------ 14. 自定义受信任浏览器

    @Test
    fun `自定义浏览器：extraBrowsers 被识别为可信浏览器`() {
        val extra = setOf("com.example.browser")
        assertTrue(AutofillMatcher.isBrowserPackage("com.example.browser", extra))
        assertTrue(AutofillMatcher.isBrowserPackage("  COM.Example.Browser  ", extra))
        assertFalse(AutofillMatcher.isBrowserPackage("com.example.browser"))
        // 自定义浏览器 + https 域名 → 与内置浏览器同级的可信来源。
        assertEquals(
            OriginTrust.TRUSTED_BROWSER_HTTPS,
            AutofillMatcher.assessOriginTrust("https://github.com", "https", "com.example.browser", extra)
        )
        // 自定义浏览器但拿不到域名 → BLOCKED（绝不按标题 / 应用名猜）。
        assertEquals(
            OriginTrust.BLOCKED,
            AutofillMatcher.assessOriginTrust(null, null, "com.example.browser", extra)
        )
        assertEquals(
            OriginTrust.BLOCKED,
            AutofillMatcher.assessOriginTrust("   ", null, "com.example.browser", extra)
        )
    }

    @Test
    fun `自定义浏览器：未配置时按内嵌 WebView 拒绝且不免确认直出`() {
        val entries = listOf(account(1, "GitHub 主号", "https://github.com"))
        assertEquals(
            OriginTrust.EMBEDDED_WEBVIEW_IN_APP,
            AutofillMatcher.assessOriginTrust("https://github.com", "https", "com.example.browser")
        )
        assertTrue(
            AutofillMatcher.matchAccountsForAutoFill(
                entries, "https://github.com", "https", "com.example.browser", "Example"
            ).isEmpty()
        )
    }

    @Test
    fun `自定义浏览器：配置后网页与 2FA 均可匹配`() {
        val extra = setOf("com.example.browser")
        val accounts = listOf(account(1, "GitHub 主号", "https://github.com"))
        val totps = listOf(totp(1, "github.com"))
        assertTrue(AutofillMatcher.matchAccounts(accounts, null, null, "com.example.browser", "Example").isEmpty())
        // 有域名时按网页规则正常匹配。
        assertEquals(
            listOf(1L),
            AutofillMatcher.matchAccounts(
                accounts, "https://github.com", "https", "com.example.browser", "Example", extra
            ).map { it.id }
        )
        assertEquals(
            listOf(1L),
            AutofillMatcher.matchAccountsForAutoFill(
                accounts, "https://github.com", "https", "com.example.browser", "Example", extra
            ).map { it.id }
        )
        assertEquals(
            listOf(1L),
            AutofillMatcher.matchTotpsForAutoFill(
                totps, "https://github.com", "https", "com.example.browser", "Example", extra
            ).map { it.id }
        )
    }

    @Test
    fun `内置浏览器数量可查询`() {
        assertTrue(AutofillMatcher.builtInBrowserCount() >= 30)
        assertTrue(AutofillMatcher.isBrowserPackage("com.android.chrome", emptySet()))
        assertTrue(AutofillMatcher.builtInBrowserCount() < 1000)
    }

    // -------------------------------------------- 15. 显式关联绑定（appendBinding）

    @Test
    fun `关联绑定：无网址账号绑定网页直写 websiteUrl 且幂等`() {
        val entry = account(1, "GitHub")
        val bound = AutofillMatcher.appendBinding(
            entry, "https://github.com/login", "https", "com.android.chrome"
        )
        assertEquals("https://github.com", bound.websiteUrl)
        assertEquals("GitHub", bound.title)
        assertNull(bound.notes)
        // 重复调用同一来源：不重复追加、不再改动。
        assertEquals(
            bound,
            AutofillMatcher.appendBinding(bound, "github.com", "https", "com.android.chrome")
        )
        // 本机内网 HTTP 保留 http 协议。
        val local = AutofillMatcher.appendBinding(
            account(2, "本地开发"), "localhost:8080", "http", "com.android.chrome"
        )
        assertEquals("http://localhost", local.websiteUrl)
    }

    @Test
    fun `关联绑定：无网址账号绑定 App 直写 androidapp 且幂等`() {
        val entry = account(1, "GitHub")
        val bound = AutofillMatcher.appendBinding(entry, null, null, "com.github.android")
        assertEquals("androidapp://com.github.android", bound.websiteUrl)
        assertEquals(
            bound,
            AutofillMatcher.appendBinding(bound, null, null, "COM.GitHub.Android")
        )
        // 包名为空的原生来源不写入绑定。
        assertEquals(entry, AutofillMatcher.appendBinding(entry, null, null, "   "))
    }

    @Test
    fun `关联绑定：已有官网时绑定 App 保留官网并在备注追加`() {
        val entry = account(1, "GitHub 主号", "https://github.com")
        val bound = AutofillMatcher.appendBinding(entry, null, null, "com.github.android")
        // 官网绝不被覆盖。
        assertEquals("https://github.com", bound.websiteUrl)
        assertEquals("androidapp://com.github.android", bound.notes)
        // 重复调用幂等。
        assertEquals(
            bound,
            AutofillMatcher.appendBinding(bound, null, null, "com.github.android")
        )
        // 已有普通备注时另起一行追加。
        val withNotes = AutofillMatcher.appendBinding(
            account(2, "GitHub 备用", "https://github.com", notes = "工作账号"),
            null, null, "com.github.android"
        )
        assertEquals("工作账号\nandroidapp://com.github.android", withNotes.notes)
    }

    @Test
    fun `关联绑定：已有其它官网时网页绑定写入关联站点行`() {
        val entry = account(1, "工作号", "https://example.com")
        val bound = AutofillMatcher.appendBinding(
            entry, "https://login.github.com/oauth", "https", "com.android.chrome"
        )
        assertEquals("https://example.com", bound.websiteUrl)
        assertEquals("关联站点: https://login.github.com", bound.notes)
        assertEquals(
            bound,
            AutofillMatcher.appendBinding(
                bound, "https://login.github.com", "https", "com.android.chrome"
            )
        )
        // 已绑定同一主机（www 视为同一主机）时不再追加。
        val wwwBound = account(2, "同站", "https://www.github.com")
        assertEquals(
            wwwBound,
            AutofillMatcher.appendBinding(wwwBound, "https://github.com", "https", "com.android.chrome")
        )
    }

    @Test
    fun `关联绑定：公网 HTTP 与内嵌 WebView 一律拒绝写入`() {
        val entry = account(1, "GitHub 主号", "https://github.com", notes = "原备注")
        assertEquals(
            entry,
            AutofillMatcher.appendBinding(entry, "http://github.com", "http", "com.android.chrome")
        )
        assertEquals(
            entry,
            AutofillMatcher.appendBinding(entry, "https://github.com", "https", "com.evil.app")
        )
        // 无网址账号同样不能借公网 HTTP 写入。
        val noUrl = account(2, "GitHub")
        assertEquals(
            noUrl,
            AutofillMatcher.appendBinding(noUrl, "http://github.com", "http", "com.android.chrome")
        )
        // 不安全协议直接 BLOCKED。
        assertEquals(
            noUrl,
            AutofillMatcher.appendBinding(noUrl, "https://github.com", "javascript", "com.android.chrome")
        )
    }

    @Test
    fun `关联绑定：备注提取关联站点与 App 包名`() {
        val entry = account(
            1,
            "GitHub",
            "https://github.com",
            notes = "第一行说明\n关联站点: https://accounts.google.com/signin\nsite: https://gitlab.com\nSite: https://example.com/path\n普通备注 github.com"
        )
        assertEquals(
            setOf("accounts.google.com", "gitlab.com", "example.com"),
            AutofillMatcher.extractLinkedWebHosts(entry)
        )
        assertEquals(
            setOf("com.github.android", "com.example.app"),
            AutofillMatcher.extractLinkedAndroidPackages(
                account(2, "App", "androidapp://com.github.android", notes = "备用 ANDROIDAPP://COM.EXAMPLE.APP")
            )
        )
        assertTrue(
            AutofillMatcher.extractLinkedAndroidPackages(account(3, "普通", "https://github.com")).isEmpty()
        )
        assertTrue(
            AutofillMatcher.extractLinkedWebHosts(account(4, "普通", notes = "github.com 镜像")).isEmpty()
        )
    }

    @Test
    fun `关联绑定：绑定后官网与原生 App 双侧均可免确认直出`() {
        // 一个账号：官网 github.com + 关联 App com.github.android（notes 追加）。
        val bound = AutofillMatcher.appendBinding(
            account(1, "GitHub 主号", "https://github.com"),
            null, null, "com.github.android"
        )
        assertEquals(
            listOf(1L),
            AutofillMatcher.matchAccountsForAutoFill(
                listOf(bound), "https://github.com/login", "https", "com.android.chrome", "Chrome"
            ).map { it.id }
        )
        assertEquals(
            listOf(1L),
            AutofillMatcher.matchAccountsForAutoFill(
                listOf(bound), null, null, "com.github.android", "GitHub"
            ).map { it.id }
        )

        // 网页绑定（无网址账号直写 websiteUrl）后同样立刻可直出。
        val webBound = AutofillMatcher.appendBinding(
            account(2, "GitHub 备用"), "https://github.com", "https", "com.android.chrome"
        )
        assertEquals(
            listOf(2L),
            AutofillMatcher.matchAccountsForAutoFill(
                listOf(webBound), "https://github.com", "https", "com.android.chrome"
            ).map { it.id }
        )
    }

    @Test
    fun `关联绑定：已绑定站点绝不降级走标题或普通备注模糊匹配`() {
        val entry = account(1, "GitHub 主号", notes = "关联站点: https://github.com")
        listOf("github.evil.xyz", "github.com.evil.tld", "github-login.xyz").forEach { host ->
            assertTrue(
                "已绑定站点不得被 $host 命中",
                AutofillMatcher.matchAccounts(listOf(entry), host, "https").isEmpty()
            )
            assertTrue(
                "已绑定站点不得被 $host 直出",
                AutofillMatcher.matchAccountsForAutoFill(
                    listOf(entry), host, "https", "com.android.chrome"
                ).isEmpty()
            )
        }
        assertEquals(
            listOf(1L),
            AutofillMatcher.matchAccounts(listOf(entry), "https://github.com", "https").map { it.id }
        )
    }

    @Test
    fun `关联绑定：自定义浏览器也可写入网页绑定`() {
        val extra = setOf("com.example.browser")
        val entry = account(1, "GitHub")
        // 未配置自定义浏览器 → 内嵌 WebView，拒绝写入。
        assertEquals(
            entry,
            AutofillMatcher.appendBinding(entry, "https://github.com", "https", "com.example.browser")
        )
        val bound = AutofillMatcher.appendBinding(
            entry, "https://github.com", "https", "com.example.browser", extra
        )
        assertEquals("https://github.com", bound.websiteUrl)
    }

    // ---------------------------------------------------------------- 测试夹具

    private fun account(
        id: Long,
        title: String,
        websiteUrl: String? = null,
        notes: String? = null,
        pinned: Boolean = false,
        lastUsedAt: Long = 0,
        createdAt: Long = 0,
        updatedAt: Long = 0,
        deletedAt: Long? = null
    ): AccountEntry = AccountEntry(
        id = id,
        title = title,
        username = "user$id",
        password = "pass$id",
        websiteUrl = websiteUrl,
        notes = notes,
        pinned = pinned,
        lastUsedAt = lastUsedAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt
    )

    private fun totp(
        id: Long,
        issuer: String,
        notes: String? = null,
        pinned: Boolean = false,
        lastUsedAt: Long = 0,
        createdAt: Long = 0,
        updatedAt: Long = 0,
        deletedAt: Long? = null
    ): TotpEntry = TotpEntry(
        id = id,
        issuer = issuer,
        secret = "JBSWY3DPEHPK3PXP",
        notes = notes,
        pinned = pinned,
        lastUsedAt = lastUsedAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt
    )
}
