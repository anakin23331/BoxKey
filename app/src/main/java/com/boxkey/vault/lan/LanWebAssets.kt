package com.boxkey.vault.lan

import android.content.res.AssetManager

/**
 * 局域网工作台前端静态资源装配器。
 *
 * 前端源码以标准文件形式拆分存放在 `app/src/main/assets/lan/`（`index.html` / `styles.css` / `app.js`），
 * 方便 IDE 语法高亮、格式化与社区贡献；运行时一次性读取并缓存，内联组装成单个自包含 HTML 响应，
 * 保持零外链、零 CDN、严格 CSP（`default-src 'self' 'unsafe-inline'`）与纯 JS 端到端加密。
 */
object LanWebAssets {

    private const val ASSET_DIR = "lan"
    private const val PLACEHOLDER_STYLES = "/*{{BOXKEY_STYLES}}*/"
    private const val PLACEHOLDER_CONFIG = "/*{{BOXKEY_CONFIG}}*/"
    private const val PLACEHOLDER_SCRIPT = "/*{{BOXKEY_SCRIPT}}*/"

    private val BASE64_REGEX = Regex("^[A-Za-z0-9+/=]+$")

    private data class Bundle(val template: String, val styles: String, val script: String)

    @Volatile
    private var cachedBundle: Bundle? = null

    /**
     * 渲染自包含工作台 HTML。
     *
     * @param assets Android [AssetManager]，用于从 `assets/lan/` 加载前端源码
     * @param saltBase64 本次会话的 16 字节随机盐（标准 Base64）
     * @param iterations PBKDF2-HMAC-SHA256 迭代次数，必须与 [LanCrypto.KDF_ITERATIONS] 一致
     * @param allowPush 是否显示「推送到手机」工作台
     */
    fun renderIndexHtml(
        assets: AssetManager,
        saltBase64: String,
        iterations: Int,
        allowPush: Boolean
    ): String {
        val bundle = loadBundle(assets)
        return composeIndexHtml(
            template = bundle.template,
            styles = bundle.styles,
            script = bundle.script,
            saltBase64 = saltBase64,
            iterations = iterations,
            allowPush = allowPush
        )
    }

    /** 纯 JVM 可测的模板组装入口：校验 Base64 盐字符集防止脚本注入，再内联样式、配置与脚本。 */
    internal fun composeIndexHtml(
        template: String,
        styles: String,
        script: String,
        saltBase64: String,
        iterations: Int,
        allowPush: Boolean
    ): String {
        require(BASE64_REGEX.matches(saltBase64)) { "saltBase64 contains illegal characters" }
        require(iterations > 0) { "iterations must be positive" }

        val configScript =
            "window.__BOXKEY_CONFIG__ = { salt: '$saltBase64', iterations: $iterations, allowPush: $allowPush };"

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
                script = readAssetText(assets, "$ASSET_DIR/app.js")
            ).also { cachedBundle = it }
        }
    }

    private fun readAssetText(assets: AssetManager, path: String): String =
        assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
}
