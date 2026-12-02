package com.boxkey.vault.lan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 校验局域网工作台拆分后的静态资源（`assets/lan/`）与组装逻辑：
 * - 三个静态文件存在且非空；
 * - 模板组装后无残留占位符、配置参数正确注入；
 * - 严防脚本注入（拒绝非 Base64 的 salt）与 `innerHTML` 回归。
 */
class LanWebAssetsTest {

    private fun assetFile(name: String): File {
        val candidates = listOf(
            File("src/main/assets/lan/$name"),
            File("app/src/main/assets/lan/$name")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("LAN asset not found: $name (cwd=${File(".").absolutePath})")
    }

    @Test
    fun `静态资源组装后完整内联且无残留占位符`() {
        val template = assetFile("index.html").readText(Charsets.UTF_8)
        val styles = assetFile("styles.css").readText(Charsets.UTF_8)
        val script = assetFile("app.js").readText(Charsets.UTF_8)

        val rendered = LanWebAssets.composeIndexHtml(
            template = template,
            styles = styles,
            script = script,
            saltBase64 = "AQIDBAUGBwgJCgsMDQ4PEA==",
            iterations = LanCrypto.KDF_ITERATIONS,
            allowPush = true
        )

        assertTrue(rendered.contains("<!doctype html>"))
        assertTrue(rendered.contains("salt: 'AQIDBAUGBwgJCgsMDQ4PEA=='"))
        assertTrue(rendered.contains("iterations: 20000"))
        assertTrue(rendered.contains("allowPush: true"))
        assertTrue(rendered.contains("function chacha20Xor("))
        assertFalse(rendered.contains("/*{{BOXKEY_STYLES}}*/"))
        assertFalse(rendered.contains("/*{{BOXKEY_CONFIG}}*/"))
        assertFalse(rendered.contains("/*{{BOXKEY_SCRIPT}}*/"))
    }

    @Test
    fun `前端脚本严禁出现裸 innerHTML 调用`() {
        val script = assetFile("app.js").readText(Charsets.UTF_8)
        assertFalse("LAN frontend must never use innerHTML", script.contains("innerHTML"))
    }

    @Test
    fun `非法 salt 或迭代次数被组装器直接拒绝`() {
        assertThrows(IllegalArgumentException::class.java) {
            LanWebAssets.composeIndexHtml("t", "s", "j", "abc';alert(1);//", 20_000, true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LanWebAssets.composeIndexHtml("t", "s", "j", "AQIDBA==", 0, true)
        }
    }
}
