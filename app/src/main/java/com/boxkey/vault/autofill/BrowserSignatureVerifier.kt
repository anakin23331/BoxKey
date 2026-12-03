package com.boxkey.vault.autofill

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import java.security.MessageDigest

/**
 * 浏览器来源核验等级（v0.21，由弱到强）。
 *
 * 等级只是「这条来源拿到了多少证据」的结论，最终是否允许免确认直出仍由
 * `AutofillMatcher.OriginTrust` 与各调用点白名单决定；这里只负责把
 * 「包名看起来像浏览器」升级为「签名 / 系统身份 / TOFU 指纹说得通」。
 */
enum class VerificationTier {
    /** Built-in major third-party browser verified against hardcoded official APK SHA-256 cert fingerprint(s). */
    CERT_PINNED,

    /** OEM preinstalled system browser verified via FLAG_SYSTEM / FLAG_UPDATED_SYSTEM_APP. */
    SYSTEM_APP,

    /** User-added custom browser verified against TOFU-pinned APK SHA-256 cert fingerprint. */
    TOFU_PINNED,

    /** Unpinned regional/multi-channel built-in browser verified via installed + non-empty signing cert + HTTPS BROWSABLE intent. */
    INTENT_ONLY,

    /** Rejected / unverified / tampered / not installed. */
    UNVERIFIED
}

/**
 * 浏览器「真伪」核验（波次 S1C，v0.21 增加 APK 签名证书 SHA-256 钉扎）。
 *
 * ## 为什么仅靠包名表不够
 *
 * `AutofillMatcher.isBrowserPackage` 只是一张**字符串表**：它回答了「这个名字看起来是不是浏览器」，
 * 却回答不了「这台手机上真正装着它吗、它真的是系统浏览器吗、它的签名是不是官方那一份」。
 * 于是留下两个可被利用的缺口：
 *
 * 1. **包名占位仿冒**：`com.vivo.browser` / `com.huawei.browser` 这类厂商浏览器并非每台机器都装。
 *    恶意应用只要把自己的包名注册成 `com.huawei.browser`（在小米 / 像素等未安装该浏览器的机型上
 *    完全可以做到），再把自己的 WebView 的 `webDomain` 声明成 `github.com`，就能拿到
 *    [AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS]，把明文密码**免确认直出**给钓鱼页面。
 * 2. **未安装包名占位**：用户手动添加过的「受信任浏览器」被卸载后，包名可能被别的应用抢注。
 *
 * 因此这里在「字符串命中」之上再加三道**运行时**证据：
 * - 该包名**确实已安装**（`PackageManager#getApplicationInfo` 成功）；
 * - 厂商预装浏览器**必须是系统应用**（`FLAG_SYSTEM` / `FLAG_UPDATED_SYSTEM_APP`）；
 * - 第三方浏览器**必须真的在系统注册了** `ACTION_VIEW` + `CATEGORY_BROWSABLE` + `https://`，
 *   且其 **APK 签名证书 SHA-256** 必须与官方内置指纹 / 用户 TOFU 指纹完全一致。
 *
 * ## 设计约束
 *
 * - 判定规则全部收敛在纯 JDK 的 [evaluateVerificationTier]：单测可以直接穷举真值表，
 *   不需要 Robolectric / 真机；
 * - 所有 `PackageManager` 调用都包在 `runCatching` 里：查询失败（权限、并发卸载、OEM 异常）
 *   一律按「拿不到证据」处理，绝不因为异常把填充服务带崩；
 * - **fail-closed**：任一证据缺失（无证书 / 证书不匹配 / 未安装）都退回
 *   [VerificationTier.UNVERIFIED]，绝不「猜它是真的」。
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

    /**
     * 内置主流第三方浏览器的**官方 APK 签名证书 SHA-256** 指纹（大写、无冒号、64 位十六进制）。
     *
     * 采用 `Map<包名, Set<指纹>>`：Edge 等浏览器存在稳定版 / 多签名的历史遗留，
     * 一个包名对应多份**官方**指纹；APK 的**全部**活跃签名者都必须落在集合内才算通过
     * （多签名 APK 里混入一个攻击者证书同样拒绝）。
     *
     * 注意：这些值随官方发版轮换，升级内置表时必须同步更新
     * `BrowserSignatureVerifierTest` 中的真值表，否则正常浏览器会被 fail-closed 拒绝。
     */
    val PINNED_BROWSER_SIGNATURES: Map<String, Set<String>> = mapOf(
        "com.android.chrome" to setOf(
            "F0FD6C5B410F25CB25C3B53346C8972FAE30F8EE7411DF910480AD6B2D60DB83"
        ),
        "com.chrome.beta" to setOf(
            "DA633D34B69E63AE2103B49D53CE052FC5F7F3C53AAB94FDC2A208BDFD14249C"
        ),
        "org.mozilla.firefox" to setOf(
            "A78B62A5165B4494B2FEAD9E76A280D22D937FEE6251AECE599446B2EA319B04"
        ),
        "org.mozilla.firefox_beta" to setOf(
            "A78B62A5165B4494B2FEAD9E76A280D22D937FEE6251AECE599446B2EA319B04"
        ),
        "org.mozilla.fenix" to setOf(
            "5004779088E7F988D5BC5CC5F8798FEBF4F8CD084A1B2A46EFD4C8EE4AEAF211"
        ),
        "org.mozilla.focus" to setOf(
            "6203A473BE36D64EE37F87FA500EDBC79EAB930610AB9B9FA4CA7D5C1F1B4FFC"
        ),
        "com.brave.browser" to setOf(
            "9C2DB70513515FDBFBBC585B3EDF3D7123D4DC67C94FFD306361C1D79BBF18AC"
        ),
        "com.microsoft.emmx" to setOf(
            "F6A17139956BE7C7DD0E537710025DD21690AE805B20B619EED9D6678AC46B28",
            "01E1999710A82C2749B4D50C445DC85D670B6136089D0A766A73827C82A1EAC9"
        ),
        "com.duckduckgo.mobile.android" to setOf(
            "BB7BB31C573C46A1DA7FC5C528A6ACF432108456FEEC50810C7F33694EB3D2D4"
        ),
        "com.opera.browser" to setOf(
            "5D6AFBF87F652AF04647ADA0DF634CF22370900B164B09D50BD23AA2CB5285B8"
        ),
        "com.opera.mini.native" to setOf(
            "57ACBC525F1B2EBD19196CD6F014397CC910FD18841E0AE850FEBC3E1E593FF2"
        ),
        "com.vivaldi.browser" to setOf(
            "E8A78544655BA8C09817F732768F5689B1662EC4B2BC5A0BC0EC138D33CA3D1E"
        ),
        "org.torproject.torbrowser" to setOf(
            "20061F045E737C67375C17794CFEDB436A03CEC6BACB7CB9F96642205CA2CEC8"
        ),
        "com.kiwibrowser.browser" to setOf(
            "C069EA966332E91E0A0C3CC577E6F509FE3D9DDAF7015AD0C5C5EF8FDA3F8628"
        )
    )

    /** 核验时用于探测「是否真的能浏览网页」的探针地址（不会真正发起任何网络请求）。 */
    private const val PROBE_HTTPS_URL = "https://example.com"

    /** 合法的 SHA-256 指纹：恰好 64 位大写十六进制，无冒号 / 空格。 */
    private val FINGERPRINT_REGEX = Regex("^[0-9A-F]{64}$")

    private const val HEX_CHARS = "0123456789ABCDEF"

    /**
     * 归一化证书指纹：去掉 `:` 与所有空白后转大写。
     *
     * @return 恰好 64 位 `[0-9A-F]` 时返回归一化结果，否则 `null`（调用方按「没有证据」处理）。
     */
    fun normalizeFingerprint(raw: String?): String? {
        val cleaned = raw?.filterNot { it == ':' || it.isWhitespace() }?.uppercase() ?: return null
        return cleaned.takeIf { FINGERPRINT_REGEX.matches(it) }
    }

    /** 指纹的 UI 简短形式：前 8 位 + `…` + 后 4 位（大写）。非法输入原样大写返回，绝不抛异常。 */
    fun shortFingerprint(sha256: String): String {
        val hex = normalizeFingerprint(sha256) ?: return sha256.trim().uppercase()
        return "${hex.take(8)}…${hex.takeLast(4)}"
    }

    /**
     * 纯 JDK 判定（真值表见 `BrowserSignatureVerifierTest`）。
     *
     * 规则顺序即优先级，每一层都在收窄而不是放宽：
     * 1. 包名为空 / 未安装 → [VerificationTier.UNVERIFIED]；
     * 2. 归一化实际签名证书集合（去冒号 / 空白 / 小写→大写，非法值直接丢弃）；
     * 3. 用户显式信任（`extraBrowsers`）：
     *    - 有 TOFU 指纹 → **全部**活跃签名者都必须等于该指纹，否则 UNVERIFIED
     *      （防卸载后被抢注：包名相同、签名不同的 APK 一律拒绝）；
     *    - 无指纹（v0.21 之前添加的旧条目）→ 只要求「有签名证书」，降级为 INTENT_ONLY；
     * 4. 不在内置浏览器表 → UNVERIFIED；
     * 5. OEM 预装浏览器 → 必须 `isSystemApp`；
     * 6. 内置证书钉扎浏览器 → 必须响应 https 浏览、有证书、且全部签名者都在官方指纹集合内；
     * 7. 其余未钉扎的内置浏览器（Quark / UC / QQ / Via / Cromite / Yandex …）
     *    → 必须响应 https 浏览 + 有证书，给 INTENT_ONLY（仅证明「它确实是一个已签名的浏览器」）。
     *
     * @param isCustomTrusted 用户是否在设置里显式添加并信任该包名。
     * @param isBuiltInBrowser `AutofillMatcher.isBrowserPackage` 的判定结果（内置表命中）。
     * @param isInstalled 包名是否真的安装在本机。
     * @param isSystemApp 是否系统应用（含系统应用升级）。
     * @param handlesHttpsBrowsable 是否响应该包的 `https://` 浏览请求。
     * @param actualCertSha256s 该包 APK 的全部活跃签名证书 SHA-256（原始格式，内部归一化）。
     * @param customPinnedCertSha256 用户添加该浏览器时 TOFU 锁定的证书指纹（可为原始格式）。
     */
    fun evaluateVerificationTier(
        packageName: String?,
        isCustomTrusted: Boolean,
        isBuiltInBrowser: Boolean,
        isInstalled: Boolean,
        isSystemApp: Boolean,
        handlesHttpsBrowsable: Boolean,
        actualCertSha256s: Set<String> = emptySet(),
        customPinnedCertSha256: String? = null
    ): VerificationTier {
        val pkg = packageName?.trim()?.lowercase() ?: return VerificationTier.UNVERIFIED
        if (pkg.isEmpty() || !isInstalled) return VerificationTier.UNVERIFIED

        val actual = actualCertSha256s.mapNotNull(::normalizeFingerprint).toSet()

        // 用户显式信任：意图优先于内置表与 OEM 系统态要求，但仍必须证明「签名没变」。
        if (isCustomTrusted) {
            if (customPinnedCertSha256 != null) {
                // 指纹损坏 / 非 64 位十六进制：按 fail-closed 直接拒绝，绝不退化成「无指纹」放行。
                val expected = normalizeFingerprint(customPinnedCertSha256)
                    ?: return VerificationTier.UNVERIFIED
                if (actual.isEmpty()) return VerificationTier.UNVERIFIED
                // 全部活跃签名者都必须等于 TOFU 指纹：多签名 APK 混入攻击者证书同样拒绝。
                if (!actual.all { it == expected }) return VerificationTier.UNVERIFIED
                return VerificationTier.TOFU_PINNED
            }
            // 旧版本（v0.21 之前）添加的条目还没有指纹：只要求确实有签名证书，降级为 INTENT_ONLY。
            return if (actual.isNotEmpty()) {
                VerificationTier.INTENT_ONLY
            } else {
                VerificationTier.UNVERIFIED
            }
        }

        if (!isBuiltInBrowser) return VerificationTier.UNVERIFIED

        // OEM 预装浏览器：只认系统应用。侧载的 `com.vivo.browser` 即使能响应 https 也必须拒绝 ——
        // 它可能只是把自己伪装成浏览器来骗取 webDomain 免确认直出。
        if (pkg in OEM_SYSTEM_BROWSERS) {
            return if (isSystemApp) VerificationTier.SYSTEM_APP else VerificationTier.UNVERIFIED
        }

        val pinned = PINNED_BROWSER_SIGNATURES[pkg]
        if (pinned != null) {
            // 官方证书钉扎：https 浏览能力、非空证书、全部签名者命中官方指纹，三者缺一不可。
            // 少了签名钉扎，任何把包名改成 `com.android.chrome` 的侧载 APK 都能骗过包名表。
            val matches = handlesHttpsBrowsable &&
                actual.isNotEmpty() &&
                actual.all { it in pinned }
            return if (matches) VerificationTier.CERT_PINNED else VerificationTier.UNVERIFIED
        }

        // 未钉扎的区域 / 多通道内置浏览器：只能证明「已安装 + 有签名 + 真能浏览 https」。
        return if (handlesHttpsBrowsable && actual.isNotEmpty()) {
            VerificationTier.INTENT_ONLY
        } else {
            VerificationTier.UNVERIFIED
        }
    }

    /**
     * 纯 JDK 兼容入口：`true` 当且仅当 [evaluateVerificationTier] 不是 [VerificationTier.UNVERIFIED]。
     *
     * 新增的两个尾参都有默认值，历史 6 参调用点无需修改即可编译；
     * 但**没有证书**的调用现在会得到 `false`（fail-closed），这正是本次加固的目的。
     */
    fun evaluateBrowserLegitimacy(
        packageName: String?,
        isCustomTrusted: Boolean,
        isBuiltInBrowser: Boolean,
        isInstalled: Boolean,
        isSystemApp: Boolean,
        handlesHttpsBrowsable: Boolean,
        actualCertSha256s: Set<String> = emptySet(),
        customPinnedCertSha256: String? = null
    ): Boolean = evaluateVerificationTier(
        packageName = packageName,
        isCustomTrusted = isCustomTrusted,
        isBuiltInBrowser = isBuiltInBrowser,
        isInstalled = isInstalled,
        isSystemApp = isSystemApp,
        handlesHttpsBrowsable = handlesHttpsBrowsable,
        actualCertSha256s = actualCertSha256s,
        customPinnedCertSha256 = customPinnedCertSha256
    ) != VerificationTier.UNVERIFIED

    /**
     * 读取该包 APK 的全部活跃签名者证书，输出大写 64 位十六进制 SHA-256 集合。
     *
     * 优先 `apkContentsSigners`（当前 APK 的真实签名者，包含多签名 / 轮换签名）；
     * 只有它为空 / 缺失时才回退 `signingCertificateHistory`（历史签名，典型于密钥轮换）。
     * 任何异常（未安装、权限、OEM 实现缺陷）都按「拿不到证书」返回空集合，由上层 fail-closed。
     */
    @Suppress("DEPRECATION") // minSdk 29 分支只能用 Int flags 重载
    fun getSigningCertSha256s(context: Context, packageName: String): Set<String> =
        runCatching<Set<String>> {
            val pkg = packageName.trim()
            if (pkg.isEmpty()) return@runCatching emptySet<String>()
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(
                        PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                    )
                )
            } else {
                pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            val signingInfo = info.signingInfo ?: return@runCatching emptySet<String>()
            val signers = signingInfo.apkContentsSigners?.takeIf { it.isNotEmpty() }
                ?: signingInfo.signingCertificateHistory?.takeIf { it.isNotEmpty() }
                ?: return@runCatching emptySet<String>()
            signers.asSequence()
                .mapNotNull { signature -> sha256Hex(signature.toByteArray()) }
                .toSet()
        }.getOrDefault(emptySet())

    /**
     * Android 入口：返回该包名当前达到的核验等级。
     *
     * @param extraBrowsers 用户在设置里显式添加并信任的浏览器包名（大小写 / 空白不敏感）。
     * @param customCertPins 用户添加自定义浏览器时 TOFU 锁定的 `包名 -> SHA-256` 指纹。
     */
    fun verifyBrowser(
        context: Context,
        packageName: String?,
        extraBrowsers: Set<String> = emptySet(),
        customCertPins: Map<String, String> = emptyMap()
    ): VerificationTier {
        val pkg = packageName?.trim()?.lowercase() ?: return VerificationTier.UNVERIFIED
        if (pkg.isEmpty()) return VerificationTier.UNVERIFIED

        val isCustom = extraBrowsers.any { it.trim().equals(pkg, ignoreCase = true) }
        val isBuiltIn = AutofillMatcher.isBrowserPackage(pkg)
        // 既不是内置浏览器、也不在用户的信任列表里：连查询都不必做，直接拒绝。
        if (!isCustom && !isBuiltIn) return VerificationTier.UNVERIFIED

        return runCatching<VerificationTier> {
            val pm = context.packageManager

            val appInfo = runCatching { applicationInfoOf(pm, pkg) }.getOrNull()
            val isInstalled = appInfo != null
            val isSystem = appInfo != null && isSystemApp(appInfo)
            // 查询异常按「没有 https 浏览能力」处理：OEM 系统浏览器本来就不依赖这一项，
            // 其余等级缺证据则会 fail-closed 掉到 UNVERIFIED。
            val handlesHttps = runCatching { resolvesHttpsBrowsable(pm, pkg) }.getOrDefault(false)
            // 未安装时不查证书：既省一次 binder，也避免把「查询异常」误当成「有证书」。
            val actualCerts = if (isInstalled) getSigningCertSha256s(context, pkg) else emptySet()
            val customPin = if (isCustom) {
                customCertPins.entries
                    .firstOrNull { it.key.trim().equals(pkg, ignoreCase = true) }
                    ?.value
            } else {
                null
            }

            evaluateVerificationTier(
                packageName = pkg,
                isCustomTrusted = isCustom,
                isBuiltInBrowser = isBuiltIn,
                isInstalled = isInstalled,
                isSystemApp = isSystem,
                handlesHttpsBrowsable = handlesHttps,
                actualCertSha256s = actualCerts,
                customPinnedCertSha256 = customPin
            )
        }.getOrDefault(VerificationTier.UNVERIFIED)
    }

    /**
     * Android 入口：核验 `packageName` 是否是**可信浏览器**。
     *
     * 只做「这是不是一个真正的浏览器进程」的判断，不改变任何域名 / 协议规则 ——
     * 即便返回 `true`，后续仍要过 [AutofillMatcher.assessOriginTrust] 的 HTTPS 与域名检查。
     *
     * @param extraBrowsers 用户在设置里显式添加并信任的浏览器包名（大小写 / 空白不敏感）。
     * @param customCertPins 用户添加自定义浏览器时 TOFU 锁定的 `包名 -> SHA-256` 指纹。
     * @return 包名为空、未安装、是侧载的 OEM 包名、签名与官方 / TOFU 指纹不符、
     *         或第三方浏览器不具备 https 浏览能力时 `false`。
     */
    fun isVerifiedBrowser(
        context: Context,
        packageName: String?,
        extraBrowsers: Set<String> = emptySet(),
        customCertPins: Map<String, String> = emptyMap()
    ): Boolean = verifyBrowser(context, packageName, extraBrowsers, customCertPins) !=
        VerificationTier.UNVERIFIED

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

    /** 单个签名者字节 → 大写 64 位十六进制 SHA-256。 */
    private fun sha256Hex(bytes: ByteArray): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            out.append(HEX_CHARS[value ushr 4]).append(HEX_CHARS[value and 0x0F])
        }
        out.toString()
    }.getOrNull()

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
