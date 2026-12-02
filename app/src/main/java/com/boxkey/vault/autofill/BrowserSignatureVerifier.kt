package com.boxkey.vault.autofill

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build

/**
 * 浏览器「真伪」核验（波次 S1C）。
 *
 * ## 为什么仅靠包名表不够
 *
 * `AutofillMatcher.isBrowserPackage` 只是一张**字符串表**：它回答了「这个名字看起来是不是浏览器」，
 * 却回答不了「这台手机上真正装着它吗、它真的是系统浏览器吗」。于是留下两个可被利用的缺口：
 *
 * 1. **包名占位仿冒**：`com.vivo.browser` / `com.huawei.browser` 这类厂商浏览器并非每台机器都装。
 *    恶意应用只要把自己的包名注册成 `com.huawei.browser`（在小米 / 像素等未安装该浏览器的机型上
 *    完全可以做到），再把自己的 WebView 的 `webDomain` 声明成 `github.com`，就能拿到
 *    [AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS]，把明文密码**免确认直出**给钓鱼页面。
 * 2. **未安装包名占位**：用户手动添加过的「受信任浏览器」被卸载后，包名可能被别的应用抢注。
 *
 * 因此这里在「字符串命中」之上再加两道**运行时**证据：
 * - 该包名**确实已安装**（`PackageManager#getApplicationInfo` 成功）；
 * - 厂商预装浏览器**必须是系统应用**（`FLAG_SYSTEM` / `FLAG_UPDATED_SYSTEM_APP`）；
 *   非 OEM 的第三方浏览器（Chrome / Firefox / Cromite …）**必须真的在系统注册了**
 *   `ACTION_VIEW` + `CATEGORY_BROWSABLE` + `https://`，能接手网页浏览。
 *
 * ## 设计约束
 *
 * - 判定规则全部收敛在纯 JDK 的 [evaluateBrowserLegitimacy]：单测可以直接穷举真值表，
 *   不需要 Robolectric / 真机；
 * - 所有 `PackageManager` 调用都包在 `runCatching` 里：查询失败（权限、并发卸载、OEM 异常）
 *   一律按「拿不到证据」处理，绝不因为异常把填充服务带崩。
 */
object BrowserSignatureVerifier {

    /**
     * 厂商预装系统浏览器包名（小写）。
     *
     * 命中本表的包名**必须**是系统应用才放行：这些包名几乎不会通过应用商店安装，
     * 一旦以普通应用身份出现，就只可能是侧载占位仿冒。
     */
    val OEM_SYSTEM_BROWSERS: Set<String> = setOf(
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

    /** 核验时用于探测「是否真的能浏览网页」的探针地址（不会真正发起任何网络请求）。 */
    private const val PROBE_HTTPS_URL = "https://example.com"

    /**
     * 纯 JDK 判定（真值表见 `BrowserSignatureVerifierTest`）。
     *
     * 规则顺序即优先级，每一层都在收窄而不是放宽：
     * 1. 包名为空 → `false`（没有来源就没有可信度）；
     * 2. 用户显式信任（`extraBrowsers`）→ 只要**已安装**即放行（用户意图优先，但卸载后失效）；
     * 3. 既非内置浏览器表命中、又未安装 → `false`；
     * 4. OEM 预装浏览器 → 必须 `isSystemApp`；
     * 5. 其余第三方浏览器 → 必须真的注册了 `ACTION_VIEW` + `BROWSABLE` + `https://`。
     *
     * @param isCustomTrusted 用户是否在设置里显式添加并信任该包名。
     * @param isBuiltInBrowser `AutofillMatcher.isBrowserPackage` 的判定结果（内置表命中）。
     * @param isInstalled 包名是否真的安装在本机。
     * @param isSystemApp 是否系统应用（含系统应用升级）。
     * @param handlesHttpsBrowsable 是否响应该包的 `https://` 浏览请求。
     */
    fun evaluateBrowserLegitimacy(
        packageName: String?,
        isCustomTrusted: Boolean,
        isBuiltInBrowser: Boolean,
        isInstalled: Boolean,
        isSystemApp: Boolean,
        handlesHttpsBrowsable: Boolean
    ): Boolean {
        val pkg = packageName?.trim()?.lowercase() ?: return false
        if (pkg.isEmpty()) return false

        // 用户显式信任：意图优先，但包名必须真实存在（防卸载后被抢注 / 残留配置）。
        if (isCustomTrusted) return isInstalled

        if (!isBuiltInBrowser || !isInstalled) return false

        // OEM 预装浏览器：只认系统应用。侧载的 `com.vivo.browser` 即使能响应 https 也必须拒绝 ——
        // 它可能只是把自己伪装成浏览器来骗取 webDomain 免确认直出。
        if (pkg in OEM_SYSTEM_BROWSERS) return isSystemApp

        // 第三方浏览器：必须真的在系统注册了 https 浏览能力。
        // 占位仿冒者通常只是把自己的包名改成 `com.huawei.browser` 之类，
        // 并不会（也来不及）补齐 ACTION_VIEW + BROWSABLE + https 的完整 Intent Filter；
        // 即便补齐，也还要求它确实安装在本机（第 3 条已校验）。
        return handlesHttpsBrowsable
    }

    /**
     * Android 入口：核验 `packageName` 是否是**可信浏览器**。
     *
     * 只做「这是不是一个真正的浏览器进程」的判断，不改变任何域名 / 协议规则 ——
     * 即便返回 `true`，后续仍要过 [AutofillMatcher.assessOriginTrust] 的 HTTPS 与域名检查。
     *
     * @param extraBrowsers 用户在设置里显式添加并信任的浏览器包名（大小写 / 空白不敏感）。
     * @return 包名为空、未安装、是侧载的 OEM 包名、或第三方浏览器不具备 https 浏览能力时 `false`。
     */
    fun isVerifiedBrowser(
        context: Context,
        packageName: String?,
        extraBrowsers: Set<String> = emptySet()
    ): Boolean {
        val pkg = packageName?.trim()?.lowercase() ?: return false
        if (pkg.isEmpty()) return false

        val isCustom = extraBrowsers.any { it.trim().equals(pkg, ignoreCase = true) }
        val isBuiltIn = AutofillMatcher.isBrowserPackage(pkg)
        // 既不是内置浏览器、也不在用户的信任列表里：连查询都不必做，直接拒绝。
        if (!isCustom && !isBuiltIn) return false

        val pm = runCatching { context.packageManager }.getOrNull() ?: return false

        val appInfo = runCatching { applicationInfoOf(pm, pkg) }.getOrNull()
        val isInstalled = appInfo != null
        val isSystem = appInfo != null && isSystemApp(appInfo)
        val handlesHttps = runCatching { resolvesHttpsBrowsable(pm, pkg) }.getOrDefault(false)

        return evaluateBrowserLegitimacy(
            packageName = pkg,
            isCustomTrusted = isCustom,
            isBuiltInBrowser = isBuiltIn,
            isInstalled = isInstalled,
            isSystemApp = isSystem,
            handlesHttpsBrowsable = handlesHttps
        )
    }

    /** 系统应用判定：`FLAG_SYSTEM` 或「系统应用被商店升级」后的 `FLAG_UPDATED_SYSTEM_APP`。 */
    private fun isSystemApp(appInfo: ApplicationInfo): Boolean =
        (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    /**
     * 该包名是否响应 `ACTION_VIEW` + `CATEGORY_BROWSABLE` + `https://`。
     *
     * 用 `setPackage` 把查询限定到单个包名：既能避免枚举全部浏览器（省 binder 开销），
     * 也保证结果不会被别的浏览器"代为应答"。
     */
    private fun resolvesHttpsBrowsable(pm: PackageManager, pkg: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PROBE_HTTPS_URL))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(pkg)
        return queryIntentActivitiesCompat(pm, intent).isNotEmpty()
    }

    /** `getApplicationInfo` 的版本分支（API 33+ 走类型安全的 Flags 重载）。 */
    @Suppress("DEPRECATION") // minSdk 29 分支只能用 Int flags 重载
    private fun applicationInfoOf(pm: PackageManager, pkg: String): ApplicationInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        } else {
            pm.getApplicationInfo(pkg, 0)
        }

    /** `queryIntentActivities` 的版本分支（API 33+ 走 `ResolveInfoFlags`）。 */
    @Suppress("DEPRECATION") // minSdk 29 分支只能用 Int flags 重载
    private fun queryIntentActivitiesCompat(pm: PackageManager, intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
}
