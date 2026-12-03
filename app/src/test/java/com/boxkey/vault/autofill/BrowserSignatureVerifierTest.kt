package com.boxkey.vault.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览器真伪判定的真值表（纯 JVM，不依赖 Robolectric / 真机）。
 *
 * 每一条用例都对应一个真实的攻击面：
 * - **侧载 OEM 包名**：在未预装 `com.vivo.browser` 的小米 / 像素机上改名占位，
 *   然后伪造 `webDomain` 骗取免确认直出；
 * - **签名仿冒（APK squatting）**：包名、https 浏览能力全都对得上，但签名证书是攻击者的 ——
 *   这是包名表 + Intent 探测**完全挡不住**的一层，必须靠证书 SHA-256 钉扎；
 * - **多签名混入**：正常官方签名 + 攻击者证书的「双签 APK」，只要有一个签名者不在白名单里就必须拒绝；
 * - **卸载残留 / TOFU**：用户加过的受信任浏览器被卸载后包名被抢注，签名与首次锁定的指纹不符；
 * - **空来源 / 无证书**：没有任何证据时绝不能给出「可信」结论（fail-closed）。
 */
class BrowserSignatureVerifierTest {

    private companion object {
        /** 官方 Chrome 稳定版签名证书 SHA-256（与 [BrowserSignatureVerifier.PINNED_BROWSER_SIGNATURES] 一致）。 */
        const val CHROME = "F0FD6C5B410F25CB25C3B53346C8972FAE30F8EE7411DF910480AD6B2D60DB83"

        /** 官方 Firefox 签名证书 SHA-256。 */
        const val FIREFOX = "A78B62A5165B4494B2FEAD9E76A280D22D937FEE6251AECE599446B2EA319B04"

        /** 官方 Brave 签名证书 SHA-256。 */
        const val BRAVE = "9C2DB70513515FDBFBBC585B3EDF3D7123D4DC67C94FFD306361C1D79BBF18AC"

        /** 官方 Edge 的两份历史签名证书之其一。 */
        const val EDGE_PRIMARY = "F6A17139956BE7C7DD0E537710025DD21690AE805B20B619EED9D6678AC46B28"
        const val EDGE_SECONDARY = "01E1999710A82C2749B4D50C445DC85D670B6136089D0A766A73827C82A1EAC9"

        /** 攻击者自签证书（不属于任何官方浏览器）；`repeat(64)` 保证长度精确，避免手写数错位数。 */
        val EVIL = "1".repeat(64)

        /** 另一份攻击者 / 第三份官方证书，用于多签名场景。 */
        val OTHER = "2".repeat(64)
    }

    /** 便捷构造：默认是一台「装了带真实证书的真浏览器」的正常机器。 */
    private fun tier(
        pkg: String?,
        custom: Boolean = false,
        builtIn: Boolean = true,
        installed: Boolean = true,
        systemApp: Boolean = false,
        https: Boolean = true,
        certs: Set<String> = emptySet(),
        pin: String? = null
    ): VerificationTier = BrowserSignatureVerifier.evaluateVerificationTier(
        packageName = pkg,
        isCustomTrusted = custom,
        isBuiltInBrowser = builtIn,
        isInstalled = installed,
        isSystemApp = systemApp,
        handlesHttpsBrowsable = https,
        actualCertSha256s = certs,
        customPinnedCertSha256 = pin
    )

    /** 布尔便捷封装：走兼容入口 [BrowserSignatureVerifier.evaluateBrowserLegitimacy]。 */
    private fun evaluate(
        pkg: String?,
        custom: Boolean = false,
        builtIn: Boolean = true,
        installed: Boolean = true,
        systemApp: Boolean = false,
        https: Boolean = true,
        certs: Set<String> = emptySet(),
        pin: String? = null
    ): Boolean = BrowserSignatureVerifier.evaluateBrowserLegitimacy(
        packageName = pkg,
        isCustomTrusted = custom,
        isBuiltInBrowser = builtIn,
        isInstalled = installed,
        isSystemApp = systemApp,
        handlesHttpsBrowsable = https,
        actualCertSha256s = certs,
        customPinnedCertSha256 = pin
    )

    /* ==================== 证书钉扎：官方内置浏览器 ==================== */

    @Test
    fun `官方签名的内置浏览器逐款通过证书钉扎`() {
        // 逐条对照内置指纹表：任何一条写错（少一位 / 前导零丢失）都会让正版浏览器被拒。
        val official = BrowserSignatureVerifier.PINNED_BROWSER_SIGNATURES
        assertTrue("Chrome 应判为 CERT_PINNED", tier("com.android.chrome", certs = setOf(CHROME)) == VerificationTier.CERT_PINNED)
        assertTrue("Firefox 应判为 CERT_PINNED", tier("org.mozilla.firefox", certs = setOf(FIREFOX)) == VerificationTier.CERT_PINNED)
        assertTrue("Brave 应判为 CERT_PINNED", tier("com.brave.browser", certs = setOf(BRAVE)) == VerificationTier.CERT_PINNED)
        assertTrue(
            "Edge 的任一份官方指纹都应通过",
            tier("com.microsoft.emmx", certs = setOf(EDGE_SECONDARY)) == VerificationTier.CERT_PINNED
        )
        // 表内每一款都必须能用其自身指纹通过 —— 覆盖 Opera / Vivaldi / DuckDuckGo / Tor / Kiwi 等。
        official.forEach { (pkg, pins) ->
            val cert = pins.first()
            assertEquals(
                "$pkg 的官方指纹应通过钉扎",
                VerificationTier.CERT_PINNED,
                tier(pkg, certs = setOf(cert))
            )
        }
    }

    @Test
    fun `证书钉扎与布尔兼容入口结论一致`() {
        assertTrue(evaluate("com.android.chrome", certs = setOf(CHROME)))
        assertFalse(
            "签名不符时布尔入口也必须拒绝",
            evaluate("com.android.chrome", certs = setOf(EVIL))
        )
    }

    @Test
    fun `内置浏览器缺少签名证书时 fail-closed`() {
        assertEquals(
            "拿不到证书（查询失败 / 未签名）必须判 UNVERIFIED，而不是退回只看包名",
            VerificationTier.UNVERIFIED,
            tier("com.android.chrome", certs = emptySet())
        )
        assertFalse(evaluate("org.mozilla.firefox", certs = emptySet()))
    }

    @Test
    fun `内置浏览器不响应 https 时即使签名正确也被拒绝`() {
        assertEquals(
            "签名对但不能浏览 https，说明它并不真的是浏览器",
            VerificationTier.UNVERIFIED,
            tier("com.android.chrome", https = false, certs = setOf(CHROME))
        )
    }

    /* ==================== 签名仿冒（包名占位） ==================== */

    @Test
    fun `包名占位仿冒官方签名浏览器一律拒绝`() {
        // 包名对、https 对，唯独签名是攻击者的：这是 S1C 之后最主要的新增攻击面。
        assertEquals(
            "Firefox 包名 + 攻击者证书必须拒绝",
            VerificationTier.UNVERIFIED,
            tier("org.mozilla.firefox", certs = setOf(EVIL))
        )
        assertEquals(
            "Brave 包名 + 攻击者证书必须拒绝",
            VerificationTier.UNVERIFIED,
            tier("com.brave.browser", certs = setOf(EVIL))
        )
        assertFalse(evaluate("com.android.chrome", certs = setOf(EVIL)))
        assertFalse(evaluate("com.microsoft.emmx", certs = setOf(OTHER)))
        assertFalse(evaluate("com.opera.browser", certs = setOf(EVIL)))
        assertFalse(evaluate("com.vivaldi.browser", certs = setOf(EVIL)))
        assertFalse(evaluate("com.duckduckgo.mobile.android", certs = setOf(EVIL)))
        assertFalse(evaluate("org.torproject.torbrowser", certs = setOf(EVIL)))
        assertFalse(evaluate("com.kiwibrowser.browser", certs = setOf(EVIL)))
    }

    @Test
    fun `别的官方浏览器证书也不能通过本款钉扎`() {
        // Firefox 的证书放在 Chrome 包名下同样必须拒绝：指纹白名单是「按包名」而非「按浏览器品牌」。
        assertEquals(
            VerificationTier.UNVERIFIED,
            tier("com.android.chrome", certs = setOf(FIREFOX))
        )
        assertEquals(
            VerificationTier.UNVERIFIED,
            tier("org.mozilla.firefox", certs = setOf(CHROME))
        )
    }

    @Test
    fun `多签名 APK 中只要混入一个陌生签名就拒绝`() {
        // 官方签名 + 攻击者签名的「双签 APK」：全部活跃签名者都必须命中白名单。
        assertEquals(
            "Chrome 官方签名 + 攻击者签名必须拒绝",
            VerificationTier.UNVERIFIED,
            tier("com.android.chrome", certs = setOf(CHROME, EVIL))
        )
        assertFalse(evaluate("org.mozilla.firefox", certs = setOf(FIREFOX, OTHER)))
        // 两份都属于该包的官方集合（Edge 历史双签）时才允许通过。
        assertEquals(
            VerificationTier.CERT_PINNED,
            tier("com.microsoft.emmx", certs = setOf(EDGE_PRIMARY, EDGE_SECONDARY))
        )
    }

    /* ==================== 厂商预装系统浏览器 ==================== */

    @Test
    fun `厂商预装浏览器在系统态通过`() {
        assertEquals(
            "华为预装浏览器是系统应用，应判 SYSTEM_APP",
            VerificationTier.SYSTEM_APP,
            tier("com.huawei.browser", systemApp = true)
        )
        assertTrue(
            "vivo 预装浏览器是系统应用，应放行",
            evaluate("com.vivo.browser", systemApp = true)
        )
    }

    @Test
    fun `侧载的厂商包名即使用 https 也被拒绝`() {
        assertEquals(
            "非系统应用的 com.huawei.browser 是侧载占位仿冒",
            VerificationTier.UNVERIFIED,
            tier("com.huawei.browser", systemApp = false, https = true, certs = setOf(EVIL))
        )
        assertFalse(
            "非系统应用的 com.vivo.browser 即使能响应 https 也必须拒绝",
            evaluate("com.vivo.browser", systemApp = false, https = true, certs = setOf(EVIL))
        )
    }

    @Test
    fun `厂商包名大小写与空白不影响系统态判定`() {
        assertTrue(evaluate("  COM.VIVO.BROWSER  ", systemApp = true))
        assertFalse(evaluate("  COM.VIVO.BROWSER  ", systemApp = false))
    }

    @Test
    fun `OEM 系统浏览器清单包含全部已知厂商包名`() {
        val expected = setOf(
            "com.huawei.browser",
            "com.honor.browser",
            "com.hihonor.browser",
            "com.oplus.browser",
            "com.coloros.browser",
            "com.nearme.browser",
            "com.heytap.browser",
            "com.vivo.browser",
            "com.mi.globalbrowser",
            "com.android.browser",
            "com.sec.android.app.sbrowser"
        )
        assertEquals(expected, BrowserSignatureVerifier.OEM_SYSTEM_BROWSERS)
        assertTrue(
            "清单必须全部小写，否则大小写规范化后的比对会漏掉",
            BrowserSignatureVerifier.OEM_SYSTEM_BROWSERS.all { it == it.lowercase() }
        )
    }

    /* ==================== 未钉扎的地域 / 多通道浏览器 ==================== */

    @Test
    fun `未钉扎地域浏览器具备证书与 https 能力时降级为 INTENT_ONLY`() {
        assertEquals(
            "Quark 没有官方硬编码指纹，只能靠安装 + 证书 + https 证据",
            VerificationTier.INTENT_ONLY,
            tier("com.quark.browser", certs = setOf(EVIL))
        )
        assertTrue(evaluate("com.uc.browser.en", certs = setOf(EVIL)))
        assertTrue(evaluate("org.cromite.cromite", certs = setOf(EVIL)))
    }

    @Test
    fun `未钉扎浏览器缺少证书或不响应 https 时拒绝`() {
        assertEquals(
            "无签名证书 = 没有证据",
            VerificationTier.UNVERIFIED,
            tier("com.quark.browser", certs = emptySet())
        )
        assertFalse(
            "不能响应 https 的包名不是浏览器",
            evaluate("com.quark.browser", https = false, certs = setOf(EVIL))
        )
    }

    @Test
    fun `未安装的浏览器包名被拒绝`() {
        assertFalse("Chrome 未安装时无法作为可信来源", evaluate("com.android.chrome", installed = false, certs = setOf(CHROME)))
        assertFalse(
            "OEM 包名未安装时即使是系统应用标记也不可信",
            evaluate("com.mi.globalbrowser", installed = false, systemApp = true)
        )
    }

    /* ==================== 用户显式信任 + TOFU 指纹 ==================== */

    @Test
    fun `自定义浏览器 TOFU 指纹匹配时通过`() {
        assertEquals(
            "首次添加时锁定的指纹与当前 APK 一致，应判 TOFU_PINNED",
            VerificationTier.TOFU_PINNED,
            tier("com.example.mybrowser", custom = true, builtIn = false, certs = setOf(EVIL), pin = EVIL)
        )
        assertTrue(
            "自定义浏览器即便不在内置表、不响应 https 探针，用户意图 + 指纹一致即放行",
            evaluate("com.example.mybrowser", custom = true, builtIn = false, https = false, certs = setOf(EVIL), pin = EVIL)
        )
    }

    @Test
    fun `自定义浏览器的 APK 被替换成不同签名时拒绝`() {
        // 卸载后包名被恶意应用抢注：包名一样，签名不一样。
        assertEquals(
            "签名与 TOFU 指纹不符必须拒绝",
            VerificationTier.UNVERIFIED,
            tier("com.example.mybrowser", custom = true, builtIn = false, certs = setOf(OTHER), pin = EVIL)
        )
        assertFalse(
            "指纹 + 陌生签名的多签 APK 同样拒绝",
            evaluate("com.example.mybrowser", custom = true, builtIn = false, certs = setOf(EVIL, OTHER), pin = EVIL)
        )
    }

    @Test
    fun `自定义浏览器已卸载时即使有指纹也拒绝`() {
        assertEquals(
            "未安装的包名可能被抢注，指纹也无从核对",
            VerificationTier.UNVERIFIED,
            tier("com.example.mybrowser", custom = true, builtIn = false, installed = false, certs = setOf(EVIL), pin = EVIL)
        )
        assertFalse(
            "布尔入口同样拒绝卸载后的自定义浏览器",
            evaluate("com.example.mybrowser", custom = true, builtIn = false, installed = false, pin = EVIL)
        )
    }

    @Test
    fun `自定义浏览器有指纹但拿不到证书时拒绝`() {
        assertEquals(
            "无法读取证书时不能假定它还是原来那个 APK",
            VerificationTier.UNVERIFIED,
            tier("com.example.mybrowser", custom = true, builtIn = false, certs = emptySet(), pin = EVIL)
        )
    }

    @Test
    fun `自定义浏览器指纹非法时按 fail-closed 拒绝`() {
        // 持久化数据损坏 / 被截断：绝不能退化成「无指纹」而放行。
        assertEquals(
            VerificationTier.UNVERIFIED,
            tier("com.example.mybrowser", custom = true, builtIn = false, certs = setOf(EVIL), pin = "ABC123")
        )
        assertEquals(
            VerificationTier.UNVERIFIED,
            tier("com.example.mybrowser", custom = true, builtIn = false, certs = setOf(EVIL), pin = "not-a-fingerprint")
        )
    }

    @Test
    fun `旧版本无指纹的自定义浏览器降级为 INTENT_ONLY`() {
        // v0.21 之前添加的条目没有指纹：只要求「确实有签名证书」，等级低于 TOFU_PINNED。
        assertEquals(
            VerificationTier.INTENT_ONLY,
            tier("com.example.mybrowser", custom = true, builtIn = false, certs = setOf(OTHER))
        )
        assertEquals(
            "没有证书同样拒绝",
            VerificationTier.UNVERIFIED,
            tier("com.example.mybrowser", custom = true, builtIn = false, certs = emptySet())
        )
    }

    @Test
    fun `用户显式信任优先于厂商侧载判定`() {
        assertTrue(
            "用户明确添加并信任后，已安装且指纹一致即放行（用户意图优先于 OEM 系统应用要求）",
            evaluate("com.vivo.browser", custom = true, installed = true, systemApp = false, certs = setOf(EVIL), pin = EVIL)
        )
    }

    /* ==================== 空来源 / 非浏览器 ==================== */

    @Test
    fun `空包名与空白包名一律拒绝`() {
        assertFalse(evaluate(null))
        assertFalse(evaluate(""))
        assertFalse(evaluate("   "))
        assertFalse("自定义信任也不能救活空包名", evaluate("  ", custom = true))
    }

    @Test
    fun `非浏览器包名被拒绝`() {
        assertEquals(
            "既不在内置表、也不在信任列表的普通 App 不是浏览器",
            VerificationTier.UNVERIFIED,
            tier("com.example.chat", builtIn = false, certs = setOf(CHROME))
        )
        assertFalse(
            "普通 App 即使能响应 https、证书合法也不能被当成浏览器",
            evaluate("com.example.chat", builtIn = false, https = true, certs = setOf(CHROME))
        )
    }

    /* ==================== 指纹归一化 ==================== */

    @Test
    fun `normalizeFingerprint 接受冒号分隔与小写并统一为大写无分隔`() {
        val colonLower = "f0:fd:6c:5b:41:0f:25:cb:25:c3:b5:33:46:c8:97:2f" +
            "ae:30:f8:ee:74:11:df:91:04:80:ad:6b:2d:60:db:83"
        assertEquals(CHROME, BrowserSignatureVerifier.normalizeFingerprint(colonLower))
        assertEquals(CHROME, BrowserSignatureVerifier.normalizeFingerprint(CHROME.lowercase()))
        assertEquals("首尾空白必须被忽略", CHROME, BrowserSignatureVerifier.normalizeFingerprint("  $CHROME  "))
        assertEquals(
            "换行 / 制表符等任意空白都必须被忽略",
            CHROME,
            BrowserSignatureVerifier.normalizeFingerprint("$CHROME\n\t")
        )
    }

    @Test
    fun `normalizeFingerprint 拒绝过短过长与非十六进制输入`() {
        assertNull("空串没有证据", BrowserSignatureVerifier.normalizeFingerprint(""))
        assertNull(BrowserSignatureVerifier.normalizeFingerprint(null))
        assertNull(BrowserSignatureVerifier.normalizeFingerprint("ABC123"))
        assertNull(
            "63 位（少一位）必须拒绝，不能容忍截断指纹",
            BrowserSignatureVerifier.normalizeFingerprint(CHROME.dropLast(1))
        )
        assertNull(
            "65 位（多一位）必须拒绝",
            BrowserSignatureVerifier.normalizeFingerprint(CHROME + "0")
        )
        assertNull(
            "非十六进制字符必须拒绝",
            BrowserSignatureVerifier.normalizeFingerprint("Z" + CHROME.drop(1))
        )
        assertNull(
            "带非冒号分隔符的串必须拒绝",
            BrowserSignatureVerifier.normalizeFingerprint(CHROME.chunked(2).joinToString("-"))
        )
    }

    @Test
    fun `shortFingerprint 只暴露首 8 位与末 4 位`() {
        assertEquals("F0FD6C5B…DB83", BrowserSignatureVerifier.shortFingerprint(CHROME))
        assertEquals("F0FD6C5B…DB83", BrowserSignatureVerifier.shortFingerprint(CHROME.lowercase()))
    }

    /* ==================== 指纹表自身的完整性 ==================== */

    @Test
    fun `内置指纹表全部是合法的大写 64 位十六进制`() {
        val table = BrowserSignatureVerifier.PINNED_BROWSER_SIGNATURES
        assertTrue("指纹表不能为空", table.isNotEmpty())
        table.forEach { (pkg, pins) ->
            assertEquals("包名必须小写：$pkg", pkg, pkg.lowercase())
            assertTrue("$pkg 至少要有一份官方指纹", pins.isNotEmpty())
            pins.forEach { pin ->
                assertEquals(
                    "$pkg 的指纹必须是归一化后的大写 64 位十六进制：$pin",
                    pin,
                    BrowserSignatureVerifier.normalizeFingerprint(pin)
                )
            }
        }
    }

    @Test
    fun `内置指纹表覆盖主流第三方浏览器`() {
        val table = BrowserSignatureVerifier.PINNED_BROWSER_SIGNATURES
        listOf(
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.brave.browser",
            "com.microsoft.emmx",
            "com.opera.browser",
            "com.vivaldi.browser",
            "com.duckduckgo.mobile.android",
            "org.torproject.torbrowser",
            "com.kiwibrowser.browser"
        ).forEach { pkg ->
            assertTrue("$pkg 必须有官方签名钉扎", table.containsKey(pkg))
        }
    }
}
