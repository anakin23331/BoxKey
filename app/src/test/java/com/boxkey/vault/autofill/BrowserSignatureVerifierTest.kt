package com.boxkey.vault.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览器真伪判定的真值表（纯 JVM，不依赖 Robolectric / 真机）。
 *
 * 每一条用例都对应一个真实的攻击面：
 * - **侧载 OEM 包名**：在未预装 `com.vivo.browser` 的小米 / 像素机上改名占位，
 *   然后伪造 `webDomain` 骗取免确认直出；
 * - **假浏览器占位**：包名在浏览器表里，但从不响应 `https://` 浏览请求；
 * - **卸载残留**：用户加过的受信任浏览器被卸载，包名被别的应用抢注；
 * - **空来源**：没有任何包名时绝不能给出「可信」结论。
 */
class BrowserSignatureVerifierTest {

    /** 便捷构造：默认是一台「装了真浏览器」的正常机器。 */
    private fun evaluate(
        pkg: String?,
        custom: Boolean = false,
        builtIn: Boolean = true,
        installed: Boolean = true,
        systemApp: Boolean = false,
        https: Boolean = true
    ): Boolean = BrowserSignatureVerifier.evaluateBrowserLegitimacy(
        packageName = pkg,
        isCustomTrusted = custom,
        isBuiltInBrowser = builtIn,
        isInstalled = installed,
        isSystemApp = systemApp,
        handlesHttpsBrowsable = https
    )

    /* ==================== 厂商预装系统浏览器 ==================== */

    @Test
    fun `厂商预装浏览器在系统态通过`() {
        assertTrue(
            "华为预装浏览器是系统应用，应放行",
            evaluate("com.huawei.browser", systemApp = true)
        )
        assertTrue(
            "vivo 预装浏览器是系统应用，应放行",
            evaluate("com.vivo.browser", systemApp = true)
        )
    }

    @Test
    fun `侧载的厂商包名即使用 https 也被拒绝`() {
        assertFalse(
            "非系统应用的 com.huawei.browser 是侧载占位仿冒，必须拒绝",
            evaluate("com.huawei.browser", systemApp = false, https = true)
        )
        assertFalse(
            "非系统应用的 com.vivo.browser 即使能响应 https 也必须拒绝",
            evaluate("com.vivo.browser", systemApp = false, https = true)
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

    /* ==================== 第三方内置浏览器 ==================== */

    @Test
    fun `第三方内置浏览器具备 https 浏览能力时通过`() {
        assertTrue("Chrome 应放行", evaluate("com.android.chrome"))
        assertTrue("Cromite 应放行", evaluate("org.cromite.cromite"))
        assertTrue("Firefox 应放行", evaluate("org.mozilla.firefox"))
    }

    @Test
    fun `第三方内置浏览器不具备 https 浏览能力时被拒绝`() {
        assertFalse(
            "包名占位但从不响应 https 的假浏览器必须拒绝",
            evaluate("com.android.chrome", https = false)
        )
        assertFalse(
            "Cromite 假占位必须拒绝",
            evaluate("org.cromite.cromite", https = false)
        )
    }

    @Test
    fun `未安装的浏览器包名被拒绝`() {
        assertFalse("Chrome 未安装时无法作为可信来源", evaluate("com.android.chrome", installed = false))
        assertFalse(
            "OEM 包名未安装时即使是系统应用标记也不可信",
            evaluate("com.mi.globalbrowser", installed = false, systemApp = true)
        )
    }

    /* ==================== 用户显式信任 ==================== */

    @Test
    fun `用户显式信任的已安装浏览器通过`() {
        assertTrue(
            "自定义浏览器即使不在内置表里，已安装即放行",
            evaluate("com.example.mybrowser", custom = true, builtIn = false)
        )
        assertTrue(
            "自定义浏览器即便不响应 https 探针，用户意图优先",
            evaluate("com.example.mybrowser", custom = true, builtIn = false, https = false)
        )
    }

    @Test
    fun `用户显式信任但已卸载的包名被拒绝`() {
        assertFalse(
            "卸载后的包名可能被抢注，必须拒绝",
            evaluate("com.example.mybrowser", custom = true, builtIn = false, installed = false)
        )
    }

    @Test
    fun `用户显式信任优先于厂商侧载判定`() {
        assertTrue(
            "用户明确添加并信任后，已安装即放行（用户意图优先于 OEM 系统应用要求）",
            evaluate("com.vivo.browser", custom = true, installed = true, systemApp = false)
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
        assertFalse(
            "既不在内置表、也不在信任列表的普通 App 不是浏览器",
            evaluate("com.example.chat", builtIn = false)
        )
        assertFalse(
            "普通 App 即使能响应 https 也不能被当成浏览器",
            evaluate("com.example.chat", builtIn = false, https = true)
        )
    }
}
