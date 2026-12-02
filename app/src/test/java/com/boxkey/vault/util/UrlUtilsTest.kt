package com.boxkey.vault.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [UrlUtils.normalizeLaunchUrl] 的纯 JVM 单测（JUnit 4）。
 *
 * 这层校验的存在意义：详情页「打开」按钮会把字符串交给系统 `ACTION_VIEW`，
 * 所以规范化必须是「白名单 + 兜底 null」，而不是尽力修补 —— 任何漏网的
 * `javascript:` / `file:` / `intent:` 都可能变成一次危险的跨应用跳转。
 */
class UrlUtilsTest {

    // ---------- 1. 无协议头自动补全 https:// ----------

    @Test
    fun `裸域名补全 https`() {
        assertEquals("https://github.com", UrlUtils.normalizeLaunchUrl("github.com"))
    }

    @Test
    fun `裸域名带路径与查询补全 https`() {
        assertEquals(
            "https://example.com/login?next=/home",
            UrlUtils.normalizeLaunchUrl("example.com/login?next=/home")
        )
    }

    @Test
    fun `localhost 加端口不会被误判为协议`() {
        assertEquals("https://localhost:8080", UrlUtils.normalizeLaunchUrl("localhost:8080"))
        assertEquals(
            "https://localhost:8080/admin",
            UrlUtils.normalizeLaunchUrl("localhost:8080/admin")
        )
    }

    @Test
    fun `IPv4 加端口补全 https`() {
        assertEquals(
            "https://192.168.1.1:8080/ui",
            UrlUtils.normalizeLaunchUrl("192.168.1.1:8080/ui")
        )
    }

    @Test
    fun `裸域名带端口与片段补全 https`() {
        assertEquals(
            "https://example.com:8443/a#frag",
            UrlUtils.normalizeLaunchUrl("example.com:8443/a#frag")
        )
    }

    // ---------- 2. 已有协议：保留协议，仅 scheme 小写 ----------

    @Test
    fun `http 协议保留`() {
        assertEquals("http://example.com", UrlUtils.normalizeLaunchUrl("http://example.com"))
        assertEquals(
            "http://example.com/a/b?x=1",
            UrlUtils.normalizeLaunchUrl("http://example.com/a/b?x=1")
        )
    }

    @Test
    fun `https 协议保留且路径大小写不变`() {
        assertEquals(
            "https://example.com/Path/To?Q=A#Top",
            UrlUtils.normalizeLaunchUrl("https://example.com/Path/To?Q=A#Top")
        )
    }

    @Test
    fun `大写 scheme 被规范化为小写而其余原样保留`() {
        assertEquals(
            "https://Example.COM/Path?a=1#top",
            UrlUtils.normalizeLaunchUrl("HTTPS://Example.COM/Path?a=1#top")
        )
        assertEquals(
            "http://Example.COM/X",
            UrlUtils.normalizeLaunchUrl("HtTp://Example.COM/X")
        )
    }

    // ---------- 3. 首尾空白 ----------

    @Test
    fun `首尾空格被 trim`() {
        assertEquals("https://github.com", UrlUtils.normalizeLaunchUrl("  github.com  "))
        assertEquals(
            "https://example.com/a",
            UrlUtils.normalizeLaunchUrl("\t https://example.com/a \n")
        )
    }

    // ---------- 4. 空值 / 非法输入一律 null ----------

    @Test
    fun `空值与纯空白返回 null`() {
        assertNull(UrlUtils.normalizeLaunchUrl(null))
        assertNull(UrlUtils.normalizeLaunchUrl(""))
        assertNull(UrlUtils.normalizeLaunchUrl("   "))
        assertNull(UrlUtils.normalizeLaunchUrl("\t\n "))
    }

    @Test
    fun `内部含空白或控制字符返回 null`() {
        assertNull(UrlUtils.normalizeLaunchUrl("git hub.com"))
        assertNull(UrlUtils.normalizeLaunchUrl("https://exa mple.com"))
        assertNull(UrlUtils.normalizeLaunchUrl("github.com/lo\ngin"))
        assertNull(UrlUtils.normalizeLaunchUrl("javascript:\u0000alert(1)"))
    }

    @Test
    fun `无 host 返回 null`() {
        assertNull(UrlUtils.normalizeLaunchUrl("https://"))
        assertNull(UrlUtils.normalizeLaunchUrl("http://"))
        assertNull(UrlUtils.normalizeLaunchUrl("://foo"))
        assertNull(UrlUtils.normalizeLaunchUrl("://"))
    }

    // ---------- 5. 危险 / 非网页协议严格拦截 ----------

    @Test
    fun `javascript 协议被拦截`() {
        assertNull(UrlUtils.normalizeLaunchUrl("javascript:alert(1)"))
        assertNull(UrlUtils.normalizeLaunchUrl("JavaScript:alert(1)"))
        assertNull(UrlUtils.normalizeLaunchUrl("  javascript:alert(document.cookie)  "))
    }

    @Test
    fun `file 协议被拦截`() {
        assertNull(UrlUtils.normalizeLaunchUrl("file:///etc/hosts"))
        assertNull(UrlUtils.normalizeLaunchUrl("file:///etc/passwd"))
    }

    @Test
    fun `content 与 intent 协议被拦截`() {
        assertNull(UrlUtils.normalizeLaunchUrl("content://a/b"))
        assertNull(UrlUtils.normalizeLaunchUrl("intent://x"))
    }

    @Test
    fun `data 协议被拦截`() {
        assertNull(UrlUtils.normalizeLaunchUrl("data:text/plain,hi"))
        assertNull(UrlUtils.normalizeLaunchUrl("data:text/html,<h1>x</h1>"))
    }

    @Test
    fun `mailto 与 tel 协议被拦截`() {
        assertNull(UrlUtils.normalizeLaunchUrl("mailto:a@b.com"))
        assertNull(UrlUtils.normalizeLaunchUrl("tel:+8613800000000"))
    }

    @Test
    fun `ftp 协议被拦截`() {
        assertNull(UrlUtils.normalizeLaunchUrl("ftp://a.com"))
        assertNull(UrlUtils.normalizeLaunchUrl("FTP://a.com/x"))
    }
}
