package com.boxkey.vault.lan

import android.content.res.AssetManager

/**
 * 局域网工作台前端静态资源装配器。
 *
 * 前端源码以标准文件形式拆分存放在 `app/src/main/assets/lan/`：
 * `index.html` / `styles.css` / `crypto.js` / `i18n.js` / `ui-core.js` /
 * `render-detail.js` / `render-boards.js` / `app.js`。
 * 方便 IDE 语法高亮、格式化与社区贡献；运行时一次性读取并缓存，按固定顺序拼接后
 * 内联组装成单个自包含 HTML 响应，保持零外链、零 CDN、严格 CSP
 * （`default-src 'self' 'unsafe-inline'`）与纯 JS 端到端加密。
 */
object LanWebAssets {

    private const val ASSET_DIR = "lan"
    private const val PLACEHOLDER_STYLES = "/*{{BOXKEY_STYLES}}*/"
    private const val PLACEHOLDER_CONFIG = "/*{{BOXKEY_CONFIG}}*/"
    private const val PLACEHOLDER_SCRIPT = "/*{{BOXKEY_SCRIPT}}*/"

    /**
     * 脚本装配顺序即依赖顺序，不可随意调整：
     * `crypto` → `i18n` → `ui-core`（状态 / DOM 基元）→ `render-detail`（数据模型 + 详情）
     * → `render-boards`（侧栏 / 列表 / 看板）→ `app`（配对、会话、键盘、启动）。
     */
    private val SCRIPT_BUNDLE = listOf(
        "crypto.js",
        "i18n.js",
        "ui-core.js",
        "render-detail.js",
        "render-boards.js",
        "app.js"
    )

    private val BASE64_REGEX = Regex("^[A-Za-z0-9+/=]+$")

    /**
     * 占位服务端公钥（32 字节全零，标准 Base64）。
     *
     * 仅供尚未传入真实 X25519 公钥的调用方使用：全零 u 坐标是低阶点，
     * 浏览器端 `x25519()` 会得到全零共享密钥并由 `isAllZero()` 直接拒绝握手，
     * 因此这是一个「安全失败」的占位值，绝不会退化到弱加密。
     */
    private const val PLACEHOLDER_SERVER_PUB = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="

    private data class Bundle(val template: String, val styles: String, val script: String)

    @Volatile
    private var cachedBundle: Bundle? = null

    /**
     * 渲染自包含工作台 HTML。
     *
     * @param assets Android [AssetManager]，用于从 `assets/lan/` 加载前端源码
     * @param saltBase64 本次会话的 16 字节随机盐（标准 Base64）
     * @param serverPubBase64 手机端静态 X25519 公钥（32 字节，标准 Base64）
     * @param iterations PBKDF2-HMAC-SHA256 迭代次数，必须与 [LanCrypto.KDF_ITERATIONS] 一致
     * @param allowPush 是否显示「推送到手机」工作台
     */
    fun renderIndexHtml(
        assets: AssetManager,
        saltBase64: String,
        serverPubBase64: String = PLACEHOLDER_SERVER_PUB,
        iterations: Int,
        allowPush: Boolean
    ): String {
        val bundle = loadBundle(assets)
        return composeIndexHtml(
            template = bundle.template,
            styles = bundle.styles,
            script = bundle.script,
            saltBase64 = saltBase64,
            serverPubBase64 = serverPubBase64,
            iterations = iterations,
            allowPush = allowPush
        )
    }

    /**
     * 纯 JVM 可测的模板组装入口：校验 Base64 盐与服务端公钥的字符集防止脚本注入，
     * 再内联样式、配置与脚本。
     */
    internal fun composeIndexHtml(
        template: String,
        styles: String,
        script: String,
        saltBase64: String,
        serverPubBase64: String,
        iterations: Int,
        allowPush: Boolean
    ): String {
        require(BASE64_REGEX.matches(saltBase64)) { "saltBase64 contains illegal characters" }
        require(BASE64_REGEX.matches(serverPubBase64)) { "serverPubBase64 contains illegal characters" }
        require(iterations > 0) { "iterations must be positive" }

        val configScript = "window.__BOXKEY_CONFIG__ = { salt: '$saltBase64', " +
            "serverPub: '$serverPubBase64', iterations: $iterations, allowPush: $allowPush };"

        return template
            .replace(PLACEHOLDER_STYLES, styles)
            .replace(PLACEHOLDER_CONFIG, configScript)
            .replace(PLACEHOLDER_SCRIPT, script)
    }

    private fun loadBundle(assets: AssetManager): Bundle {
        cachedBundle?.let { return it }
        return synchronized(this) {
            cachedBundle ?: Bundle(
                template = readAssetText(assets, "$ASSET_DIR/index.html"),
                styles = readAssetText(assets, "$ASSET_DIR/styles.css"),
                script = SCRIPT_BUNDLE.joinToString("\n") { readAssetText(assets, "$ASSET_DIR/$it") }
            ).also { cachedBundle = it }
        }
    }

    private fun readAssetText(assets: AssetManager, path: String): String =
        assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
}
