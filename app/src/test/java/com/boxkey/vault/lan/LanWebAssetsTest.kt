package com.boxkey.vault.lan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 校验局域网工作台拆分后的静态资源（`assets/lan/`）与组装逻辑：
 * - 6 个 JS 模块 + `index.html` + `styles.css` 存在且非空；
 * - 模板组装后无残留占位符、配置参数（盐 / 服务端公钥 / 迭代次数 / 推送开关）正确注入；
 * - 脚本按依赖顺序拼接；
 * - 严防脚本注入（拒绝非 Base64 的 salt / serverPub）与 `innerHTML` 回归。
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

    private fun readAsset(name: String): String = assetFile(name).readText(Charsets.UTF_8)

    private fun scriptBundle(): String = SCRIPT_FILES.joinToString("\n") { readAsset(it) }

    @Test
    fun `全部前端静态资源均存在且非空`() {
        for (name in ALL_FILES) {
            val text = readAsset(name)
            assertTrue("$name must not be empty", text.isNotBlank())
        }
    }

    @Test
    fun `静态资源组装后完整内联且无残留占位符`() {
        val rendered = LanWebAssets.composeIndexHtml(
            template = readAsset("index.html"),
            styles = readAsset("styles.css"),
            script = scriptBundle(),
            saltBase64 = "AQIDBAUGBwgJCgsMDQ4PEA==",
            serverPubBase64 = SERVER_PUB_SAMPLE,
            iterations = LanCrypto.KDF_ITERATIONS,
            allowPush = true
        )

        assertTrue(rendered.contains("<!doctype html>"))
        assertTrue(rendered.contains("salt: 'AQIDBAUGBwgJCgsMDQ4PEA=='"))
        assertTrue(rendered.contains("serverPub: '$SERVER_PUB_SAMPLE'"))
        assertTrue(rendered.contains("iterations: ${LanCrypto.KDF_ITERATIONS}"))
        assertTrue(rendered.contains("allowPush: true"))
        assertTrue(rendered.contains("function chacha20Xor("))
        assertTrue(rendered.contains("function x25519("))
        assertTrue(rendered.contains("function deriveEcdhSessionKeys("))
        assertTrue(rendered.contains("function hkdfExtract("))
        assertFalse(rendered.contains("/*{{BOXKEY_STYLES}}*/"))
        assertFalse(rendered.contains("/*{{BOXKEY_CONFIG}}*/"))
        assertFalse(rendered.contains("/*{{BOXKEY_SCRIPT}}*/"))
    }

    @Test
    fun `脚本按依赖顺序拼接`() {
        val rendered = LanWebAssets.composeIndexHtml(
            template = "/*{{BOXKEY_SCRIPT}}*/",
            styles = "s",
            script = scriptBundle(),
            saltBase64 = "AQIDBA==",
            serverPubBase64 = SERVER_PUB_SAMPLE,
            iterations = 20_000,
            allowPush = false
        )

        // 顺序断言不依赖注释头，直接用各文件首个具名函数的出现顺序：
        // crypto → i18n → ui-core → render-detail → render-boards → app。
        val anchors = listOf(
            "function sha256(",
            "function detectLang(",
            "function svgIcon(",
            "function renderAccountDetail(",
            "function renderSidebar(",
            "async function connect("
        )
        val indices = anchors.map { rendered.indexOf(it) }
        for (i in indices.indices) {
            assertTrue("anchor '${anchors[i]}' must be present", indices[i] >= 0)
            if (i > 0) {
                assertTrue(
                    "anchor '${anchors[i]}' must come after '${anchors[i - 1]}'",
                    indices[i] > indices[i - 1]
                )
            }
        }
    }

    @Test
    fun `六个 JS 模块与模板严禁出现裸 innerHTML`() {
        for (name in SCRIPT_FILES + "index.html") {
            val text = readAsset(name)
            assertFalse("$name must never use innerHTML", text.contains("innerHTML"))
        }
    }

    /**
     * 模块化约束：任何单个模块都不得独占整个 bundle（旧版 111 KB 单体 `app.js` 的直接回归）。
     * 用相对占比而非绝对字节数断言，避免中英文案增删导致测试脆弱。
     */
    @Test
    fun `没有任何单个 JS 模块占据超过 bundle 的四成`() {
        val sizes = SCRIPT_FILES.associateWith { assetFile(it).length() }
        val total = sizes.values.sum()
        assertTrue("bundle total is suspiciously small ($total bytes)", total > 40 * 1024)
        for (name in SCRIPT_FILES) {
            val bytes = sizes.getValue(name)
            assertTrue("$name must not be empty", bytes > 0)
            assertTrue(
                "$name is $bytes bytes = ${bytes * 100 / total}% of the bundle; split it further",
                bytes * 10 <= total * 4
            )
        }
    }

    @Test
    fun `非法 salt、非法 serverPub 或迭代次数被组装器直接拒绝`() {
        assertThrows(IllegalArgumentException::class.java) {
            LanWebAssets.composeIndexHtml("t", "s", "j", "abc';alert(1);//", SERVER_PUB_SAMPLE, 20_000, true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LanWebAssets.composeIndexHtml("t", "s", "j", "AQIDBA==", "pub';alert(1);//", 20_000, true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LanWebAssets.composeIndexHtml("t", "s", "j", "AQIDBA==", SERVER_PUB_SAMPLE, 0, true)
        }
    }

    private companion object {
        val SCRIPT_FILES = listOf(
            "crypto.js",
            "i18n.js",
            "ui-core.js",
            "render-detail.js",
            "render-boards.js",
            "app.js"
        )
        val ALL_FILES = SCRIPT_FILES + listOf("index.html", "styles.css")
        const val SERVER_PUB_SAMPLE = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
    }
}
