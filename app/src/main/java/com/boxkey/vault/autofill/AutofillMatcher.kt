package com.boxkey.vault.autofill

import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.TotpEntry

/**
 * 自动填充的候选匹配引擎（v0.14.0）。
 *
 * 纯 JDK 实现：**不引用任何 `android.*`**，因此可以放进普通 JVM 单测直接跑。
 * 它只回答一个问题：「当前这个网页 / 这个 App，应该把哪几条账号（或 2FA）排在前面？」
 *
 * ## 为什么这里几乎每一条规则都在强调「隔离」
 *
 * 自动填充一旦猜错，就是**把密码交给错误的站点**，代价远高于「少填一次」。所以本引擎
 * 刻意选择保守策略：
 * - **浏览器场景只认域名**。浏览器进程里拿到的包名永远是 Chrome / Edge / Via 之类，
 *   而账号标题里常常写着「Chrome」「谷歌浏览器」；如果允许用包名或标题去猜，就会出现
 *   「任意网页 → 匹配到标题含 Chrome 的账号」这种跨站泄漏。因此浏览器包名下若没拿到
 *   域名（空白页、`about:blank`、域名解析失败），一律返回空列表。
 * - **协议白名单**。`javascript:`、`file:`、`data:` 之类不是「网页」，出现即视为异常输入，
 *   整个匹配直接放弃（返回空），而不是退化成按标题模糊匹配。
 * - **只比注册域（eTLD+1 简化版）**。`gist.github.com` 与 `github.com` 视为同一主域，
 *   `github.com.evil.tld` 的注册域是 `evil.tld`，于是不会命中 GitHub 的账号。
 * - **已绑定域名的条目绝不降级**。条目填了 `https://github.com` 就只剩两种命中方式：
 *   精确主机 100 / 同注册域 85。标题含「github」、备注写「github.com」都不算 ——
 *   否则 `github.evil.xyz` 这类钓鱼站会以 50 / 40 的低分混进「可能匹配」。
 * - **多租户托管后缀单独隔离**。`evil.github.io` 的注册域是 `evil.github.io`，
 *   而不是与 `good.github.io` 共享的 `github.io`（见 [MULTI_TENANT_SUFFIXES]）。
 *
 * ## 两套出口
 *
 * - [matchAccounts] / [matchTotps]：给**认证确认页**用，允许低分候选作为「可能匹配」展示，
 *   用户点击才填充。
 * - [matchAccountsForAutoFill] / [matchTotpsForAutoFill]：**免确认直出**，只放行高置信度
 *   命中（见 [AUTO_FILL_MIN_WEB_SCORE] / [AUTO_FILL_MIN_NATIVE_SCORE]），且先过
 *   [assessOriginTrust] —— 公网明文 HTTP、普通 App 内嵌 WebView、非法协议一律空。
 *
 * 评分只用于**排序**（高分在前），不用于「是否可信」的二元判断 —— 调用方可以按自己的
 * 安全等级决定要不要只取 85 分以上的候选。所有评分取单条最高命中分。
 */
object AutofillMatcher {

    /**
     * 常见 Android 浏览器包名（小写，精确匹配）。
     *
     * 这张表是「防钓鱼隔离」的判据：命中它就说明当前是**浏览器进程**，此时只能靠
     * Web 域名匹配，绝不能拿包名 / 应用名去猜账号。
     */
    private val BROWSER_PACKAGES: Set<String> = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.microsoft.emmx",
        "com.microsoft.emmx.canary",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.fenix",
        "org.mozilla.focus",
        "com.brave.browser",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.vivaldi.browser",
        "com.kiwibrowser.browser",
        "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android",
        "org.torproject.torbrowser",
        "com.quark.browser",
        "com.ucmobile",
        "com.uc.browser.en",
        "mark.via",
        "mark.via.gp",
        "com.android.browser",
        "com.mi.globalbrowser",
        "com.heytap.browser",
        "com.vivo.browser",
        "com.huawei.browser",
        "com.tencent.mtt",
        "com.baidu.searchbox",
        "com.alohamobile.browser",
        "com.yandex.browser",
        "com.ecosia.android",
        "org.cromite.cromite",
        "com.kiwibrowser.browser.dev",
        "com.honor.browser",
        "com.hihonor.browser",
        "com.oplus.browser",
        "com.coloros.browser",
        "com.nearme.browser"
    )

    /**
     * 两段式公共后缀（简化版公共后缀表）。
     *
     * 只需要覆盖「最后两段本身就是一个后缀」的情形：`sina.com.cn` 的注册域是
     * `sina.com.cn` 而不是 `com.cn`。多租户托管后缀（`github.io` 等）由
     * [MULTI_TENANT_SUFFIXES] 单独处理；两张表都没有列进来的多段后缀按最后两段处理，
     * 宁可把注册域算大一点（更难命中），也不要算小（更容易误命中）。
     */
    private val TWO_LEVEL_SUFFIXES: Set<String> = setOf(
        "co.uk", "org.uk", "ac.uk",
        "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn",
        "com.hk", "com.tw", "edu.tw",
        "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp",
        "com.au", "org.au", "net.au", "com.sg", "co.kr", "com.br", "co.in", "com.mx", "com.tr",
        "com.my", "co.nz", "co.za"
    )

    /**
     * 多租户托管后缀（全部小写）。
     *
     * 这类后缀下**每一个子域都是不同主体**：`evil.github.io` 与 `good.github.io`
     * 共享 `github.io`，但绝不能共享「注册域」。若按最后两段算注册域，两者的注册域都会
     * 变成 `github.io`，于是攻击者只要注册一个 `github.io` 子域，就能拿到同注册域 85 分，
     * 直接命中用户真实保存的 GitHub Pages 账号 —— 这是最典型的 WebDomain Spoofing。
     *
     * 因此命中本表时注册域取最后**三**段（`evil.github.io`），与真实站点彻底隔离。
     */
    private val MULTI_TENANT_SUFFIXES: Set<String> = setOf(
        "github.io",
        "gitlab.io",
        "pages.dev",
        "vercel.app",
        "netlify.app",
        "workers.dev",
        "appspot.com",
        "azurewebsites.net",
        "herokuapp.com",
        "amazonaws.com",
        "firebaseapp.com",
        "web.app",
        "fly.dev",
        "onrender.com",
        "cloudfront.net"
    )

    /**
     * 包名里的通用段：只表达「这是个 App」「这是公司域」或渠道信息，不携带品牌。
     *
     * 例如 `com.zhihu.android` 的有效品牌词只有 `zhihu`；若不过滤，`android` 这种段会
     * 命中大量无关账号的标题。
     */
    private val PACKAGE_STOP_WORDS: Set<String> = setOf(
        "com", "org", "net", "io", "co", "cn", "gov", "edu",
        "app", "android", "mobile", "client", "official", "lite", "hd", "pro",
        "global", "intl", "release", "beta", "dev", "www", "m", "my", "the",
        "inc", "ltd"
    )

    /** 仅这两种协议被当成「网页」。空 scheme 另行放行（部分浏览器不传）。 */
    private val SAFE_WEB_SCHEMES: Set<String> = setOf("http", "https")

    private val SCHEME_WITH_AUTHORITY = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*)://")
    private val SCHEME_LIKE = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*):")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    private const val ANDROID_APP_SCHEME = "androidapp://"

    /** 备注里「关联站点」行的标准前缀（中文冒号，`site:` 也识别）。 */
    const val LINKED_SITE_PREFIX = "关联站点: "

    /**
     * 备注 / 网址里出现的 `androidapp://<pkg>` 链接（大小写不敏感）。
     *
     * 用于「填充时顺便关联此应用」：一个账号原本只绑定了官网，追加一行
     * `androidapp://com.example.app` 后即可在原生 App 侧精确命中，且不覆盖官网。
     */
    val ANDROID_APP_LINK_REGEX = Regex("(?i)androidapp://([a-zA-Z0-9._]+)")

    /**
     * 免确认自动填充的网站最低分：只放行「精确主机 100」与「同注册域 85」。
     *
     * 标题 / 备注兜底（65 / 50 / 40）永远够不到这条线 —— 它们只能出现在认证确认页的
     * 「可能匹配」里，由用户点头。
     */
    const val AUTO_FILL_MIN_WEB_SCORE: Int = 85

    /** 免确认自动填充的原生 App 最低分：只放行 `androidapp://<pkg>` 精确绑定。 */
    const val AUTO_FILL_MIN_NATIVE_SCORE: Int = 100

    /* ============================ 1. 浏览器包名识别 ============================ */

    /** 内置浏览器包名数量（供设置页展示「已内置 N 个」）。 */
    fun builtInBrowserCount(): Int = BROWSER_PACKAGES.size

    /**
     * 是否是已知的浏览器包名（大小写不敏感）。
     *
     * 命中意味着「当前页面在浏览器里」，调用方必须改用 Web 域名匹配；
     * 拿不到域名时应直接放弃填充（见 [matchAccounts] / [matchTotps] 的分支 2）。
     *
     * [extraBrowsers] 是用户在设置里显式添加的受信任浏览器（大小写 / 空白不敏感），
     * 与内置表同等对待 —— 只影响「这是不是浏览器」的判定，不放宽任何域名规则。
     */
    fun isBrowserPackage(packageName: String?, extraBrowsers: Set<String> = emptySet()): Boolean {
        val normalized = packageName?.trim()?.lowercase() ?: return false
        if (normalized.isEmpty()) return false
        if (normalized in BROWSER_PACKAGES) return true
        return extraBrowsers.any { it.trim().equals(normalized, ignoreCase = true) }
    }

    /* ============================ 2. 安全 Web 协议校验 ============================ */

    /**
     * scheme 是否是「安全的网页协议」。
     *
     * - `null` / 空白 → `true`：部分浏览器（尤其定制 ROM）不传 scheme，此时按 https 处理，
     *   再由域名规则兜底，不能因为缺参数就一律拒绝。
     * - 只放行 `http` / `https`（大小写不敏感）。
     * - 其余（`javascript`、`file`、`data`、`content`、`about`、`intent` …）全部 `false`：
     *   这些不是网页，出现即视为异常，匹配引擎应当直接放弃。
     */
    fun isSafeWebScheme(scheme: String?): Boolean {
        if (scheme.isNullOrBlank()) return true
        // 容错 `https://` / `https:` 这类带分隔符的写法，其余一律按白名单判定。
        return scheme.trim().lowercase().trimEnd(':', '/') in SAFE_WEB_SCHEMES
    }

    /* ========================= 3. 来源可信度评估 ========================= */

    /**
     * 当前填充来源的可信级别。自动填充（免确认直出）只放行前两种 + 原生 App。
     */
    enum class OriginTrust {
        /** 已知浏览器 + https：最高可信，只有精确主机 / 同注册域才直出。 */
        TRUSTED_BROWSER_HTTPS,

        /** 已知浏览器 + http，但主机是本机 / 内网：开发调试场景，允许直出但仅限精确匹配。 */
        TRUSTED_BROWSER_LOCAL_HTTP,

        /** 已知浏览器 + 公网 http：明文可被中间人篡改页面，禁止直出。 */
        UNTRUSTED_PUBLIC_HTTP,

        /** 普通 App 内嵌 WebView 却上报了 webDomain：可能是恶意 App 伪造域名，禁止直出。 */
        EMBEDDED_WEBVIEW_IN_APP,

        /** 原生 App（无 Web 域名，且不是浏览器进程）。 */
        NATIVE_APP,

        /** 协议非法 / 浏览器无域名：整个场景作废。 */
        BLOCKED
    }

    /**
     * 是否本机 / 内网主机（已 `trim` / 小写 / 去端口）。
     *
     * - `localhost`、`*.localhost`、`*.local`、`[::1]`、`::1`
     * - 合法 IPv4 的 `127.*`、`10.*`、`192.168.*`、`172.16.*` ~ `172.31.*`
     *
     * 只认这几种「不可能被公网注册」的地址，其余一律 `false`：`127.0.0.1.evil.com`
     * 这类拼接域名必须以 `.com` 结尾的普通域名身份被拒。
     */
    fun isLocalOrPrivateHost(host: String?): Boolean {
        var raw = host?.trim()?.lowercase() ?: return false
        if (raw.isEmpty()) return false

        // IPv6 字面量：只认 `::1` / `[::1]`。端口写在方括号之后。
        if (raw == "::1" || raw == "[::1]") return true
        if (raw.startsWith("[")) {
            val close = raw.indexOf(']')
            if (close < 0) return false
            return raw.substring(0, close + 1) == "[::1]"
        }
        // 去端口（`localhost:8080`、`192.168.1.1:8080`）。
        if (raw.contains(':')) {
            val idx = raw.lastIndexOf(':')
            val port = raw.substring(idx + 1)
            if (port.isEmpty() || !port.all { it.isDigit() }) return false
            raw = raw.substring(0, idx)
        }
        raw = raw.trimEnd('.')
        if (raw.isEmpty()) return false

        if (raw == "localhost" || raw.endsWith(".localhost")) return true
        if (raw.endsWith(".local")) return true

        if (IPV4.matches(raw)) {
            val segments = raw.split('.').map { it.toIntOrNull() ?: return false }
            if (segments.any { it !in 0..255 }) return false
            val a = segments[0]
            val b = segments[1]
            return a == 127 ||
                a == 10 ||
                (a == 192 && b == 168) ||
                (a == 172 && b in 16..31)
        }
        return false
    }

    /**
     * 评估当前填充来源的可信度（防 WebDomain Spoofing + 防明文 HTTP 降级）。
     *
     * 关键点：**只有已知浏览器上报的 webDomain 才算数**。Android 上任何 App 都能把自己的
     * WebView 声明成 `https://github.com`，若不校验包名，一个恶意 App 就能让密码管理器把
     * GitHub 密码直接「自动填充」进它的输入框。而浏览器进程拿不到域名时也一律
     * [OriginTrust.BLOCKED]，绝不退化成按标题猜。
     */
    fun assessOriginTrust(
        webDomain: String?,
        webScheme: String?,
        appPackage: String?,
        extraBrowsers: Set<String> = emptySet()
    ): OriginTrust {
        val normHost = extractHost(webDomain)
        if (normHost != null) {
            // 协议不白名单（javascript: / file: / data: …）→ 整个场景作废。
            if (!isSafeWebScheme(webScheme)) return OriginTrust.BLOCKED
            // 非浏览器包名却上报了网页域名 → 内嵌 WebView，按不可信处理。
            if (!appPackage.isNullOrBlank() && !isBrowserPackage(appPackage, extraBrowsers)) {
                return OriginTrust.EMBEDDED_WEBVIEW_IN_APP
            }
            val scheme = webScheme?.trim()?.lowercase()?.trimEnd(':', '/')
            if (scheme == "http") {
                return if (isLocalOrPrivateHost(normHost)) {
                    OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP
                } else {
                    OriginTrust.UNTRUSTED_PUBLIC_HTTP
                }
            }
            return OriginTrust.TRUSTED_BROWSER_HTTPS
        }

        // 没有可用主机：浏览器（空白页 / 解析失败）必须放弃，其它按原生 App 处理。
        return if (isBrowserPackage(appPackage, extraBrowsers)) OriginTrust.BLOCKED else OriginTrust.NATIVE_APP
    }

    /* ========================= 4. 主机名 / 注册域提取 ========================= */

    /**
     * 从「纯域名」或「完整 URL」里提取**精确主机名**：小写、无端口、无路径 / 查询 / 片段。
     *
     * 注意：
     * - **不去掉 `www.`**（`https://www.github.com` → `www.github.com`）。保留精确主机才能
     *   在后续评分里区分「就是本人填的那个主机」与「同主域的其它子域」。
     * - `androidapp://<pkg>` 不是 Web 主机，返回 `null`（由 [extractAndroidAppPackage] 解析）。
     * - 非 `http` / `https` 的显式协议（`javascript:` / `file:` / `mailto:` …）返回 `null`，
     *   不让危险协议伪装成主机名。
     * - 纯 `host:port`（`login.github.com:8443`、`localhost:8080`、`192.168.1.1:8080`）按主机 +
     *   端口处理，不会把 `login.github.com` 误当协议。
     */
    fun extractHost(rawUrlOrDomain: String?): String? {
        val raw = rawUrlOrDomain?.trim() ?: return null
        if (raw.isEmpty()) return null
        if (raw.startsWith(ANDROID_APP_SCHEME, ignoreCase = true)) return null

        val authority: String = when {
            SCHEME_WITH_AUTHORITY.containsMatchIn(raw) -> {
                val match = SCHEME_WITH_AUTHORITY.find(raw) ?: return null
                val scheme = match.groupValues[1].lowercase()
                // 显式协议不是 http(s) 时一律不当 Web 主机。
                if (scheme !in SAFE_WEB_SCHEMES) return null
                raw.substring(match.range.last + 1)
            }

            raw.startsWith("//") -> raw.substring(2)

            else -> {
                val match = SCHEME_LIKE.find(raw)
                if (match == null) {
                    raw
                } else {
                    val prefix = match.groupValues[1]
                    val rest = raw.substring(match.range.last + 1)
                    when {
                        // 形如 `https:example.com`（缺 //）的容错。
                        prefix.lowercase() in SAFE_WEB_SCHEMES -> rest
                        isHostWithPort(prefix, rest) -> raw
                        else -> return null
                    }
                }
            }
        }

        var host = authority
        val cut = host.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cut >= 0) host = host.substring(0, cut)
        // userinfo（极少见，但 URI 合法）：host 从最后一个 '@' 之后开始。
        val at = host.lastIndexOf('@')
        if (at >= 0) host = host.substring(at + 1)
        host = host.trim().lowercase()
        if (host.isEmpty()) return null

        host = if (host.startsWith("[")) {
            // IPv6 字面量：保留方括号，丢弃 :port。
            val close = host.indexOf(']')
            if (close < 0) return null
            host.substring(0, close + 1)
        } else {
            val colon = host.indexOf(':')
            if (colon >= 0) host.substring(0, colon) else host
        }

        host = host.trimEnd('.')
        if (host.isEmpty()) return null
        if (host.any { it.isWhitespace() || it.isISOControl() }) return null
        if (host.any { it == '/' || it == '?' || it == '#' || it == '@' || it == '\\' }) return null
        // 至少要有一个字母或数字，挡掉 "."、"-"、"::" 之类空壳。
        if (host.none { it.isLetterOrDigit() }) return null
        return host
    }

    /**
     * 解析 `androidapp://<pkg>`（大小写不敏感），返回小写包名；其它形式返回 `null`。
     *
     * 这是原生 App 账号最可靠的标识：用户在「网站 / 导入」里保存的 App 账号，
     * 其 `websiteUrl` 可能被写成 `androidapp://com.github.android`。
     */
    fun extractAndroidAppPackage(rawUrl: String?): String? {
        val raw = rawUrl?.trim() ?: return null
        if (!raw.startsWith(ANDROID_APP_SCHEME, ignoreCase = true)) return null
        if (raw.length <= ANDROID_APP_SCHEME.length) return null

        var pkg = raw.substring(ANDROID_APP_SCHEME.length)
        val cut = pkg.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cut >= 0) pkg = pkg.substring(0, cut)
        pkg = pkg.trim().lowercase()
        if (pkg.isEmpty()) return null
        if (pkg.any { it.isWhitespace() || it.isISOControl() }) return null
        if (pkg.none { it.isLetterOrDigit() }) return null
        return pkg
    }

    /**
     * 提取「注册域」（eTLD+1 的简化版）：`login.github.com` → `github.com`，
     * `mail.sina.com.cn` → `sina.com.cn`。
     *
     * - IPv4 / `localhost` / 不含 `.` 的主机原样返回（本机与内网地址没有「注册域」概念，
     *   硬取两段会把 `192.168.1.1` 变成 `1.1`，反而制造误匹配）。
     * - 命中 [TWO_LEVEL_SUFFIXES] **或** [MULTI_TENANT_SUFFIXES] 且总段数 ≥ 3 时取最后三
     *   段，否则取最后两段。`evil.github.io` → `evil.github.io`（而不是 `github.io`）。
     */
    fun extractBaseDomain(host: String?): String? {
        var raw = host?.trim()?.trim('.')?.lowercase() ?: return null
        if (raw.isEmpty()) return null
        // IPv6 字面量不切分（方括号内的冒号不是端口）。
        if (raw.startsWith("[")) return raw
        // 容错带端口的输入：注册域里不应出现端口。
        if (raw.contains(':')) {
            raw = raw.substringBefore(':').trimEnd('.')
            if (raw.isEmpty()) return null
        }
        if (IPV4.matches(raw)) return raw
        if (raw == "localhost") return raw
        if (!raw.contains('.')) return raw

        val parts = raw.split('.').filter { it.isNotEmpty() }
        if (parts.size < 2) return parts.firstOrNull() ?: raw
        if (parts.size >= 3) {
            val lastTwo = parts.takeLast(2).joinToString(".")
            // 多租户托管域必须取三段，否则 `evil.github.io` 与 `good.github.io` 会共享注册域。
            if (lastTwo in TWO_LEVEL_SUFFIXES || lastTwo in MULTI_TENANT_SUFFIXES) {
                return parts.takeLast(3).joinToString(".")
            }
        }
        return parts.takeLast(2).joinToString(".")
    }

    /**
     * 主机是否落在多租户托管后缀下（`github.vercel.app`、`evil.github.io` …）。
     *
     * 这类域名上的「品牌词」完全由租户自己起，**不携带任何所有权证明**：任何人都能开
     * `github.vercel.app`。所以自动填充宁可放弃这一条，也不靠品牌词去猜。
     */
    fun isMultiTenantHost(host: String?): Boolean {
        val raw = host?.trim()?.trim('.')?.lowercase() ?: return false
        if (raw.isEmpty()) return false
        val withoutPort = if (!raw.startsWith("[") && raw.contains(':')) {
            raw.substringBefore(':')
        } else {
            raw
        }
        val parts = withoutPort.split('.').filter { it.isNotEmpty() }
        if (parts.size < 3) return false
        return parts.takeLast(2).joinToString(".") in MULTI_TENANT_SUFFIXES
    }

    /**
     * 取注册域的第一段，作为「品牌词」：`github.com` → `github`，`sina.com.cn` → `sina`。
     *
     * IP / `localhost` / 单段主机原样返回：它们的「第一段」没有品牌含义
     * （`192`），拿去匹配标题只会制造噪音。
     */
    fun domainStem(baseDomain: String): String {
        var domain = baseDomain.trim().trim('.').lowercase()
        if (domain.isEmpty()) return domain
        if (domain.startsWith("[")) return domain
        if (domain.contains(':')) domain = domain.substringBefore(':').trimEnd('.')
        if (domain.isEmpty()) return domain
        // IP / localhost / 单段主机的「第一段」没有品牌含义（`192`），原样返回。
        if (IPV4.matches(domain) || domain == "localhost" || !domain.contains('.')) return domain
        return domain.substringBefore('.')
    }

    /* ========================= 5. 原生包名品牌词提取 ========================= */

    /**
     * 从原生 App 包名里提取有效品牌词（小写、去重、保序）。
     *
     * 按 `.` 拆分后过滤通用段（[PACKAGE_STOP_WORDS]）与长度 < 2 的段：
     * `com.github.android` → `[github]`，`com.zhihu.android` → `[zhihu]`。
     */
    fun extractPackageTokens(packageName: String?): List<String> {
        val raw = packageName?.trim()?.lowercase() ?: return emptyList()
        if (raw.isEmpty()) return emptyList()

        val tokens = LinkedHashSet<String>()
        raw.split('.').forEach { segment ->
            val token = segment.trim()
            if (token.length >= 2 && token !in PACKAGE_STOP_WORDS) tokens.add(token)
        }
        return tokens.toList()
    }

    /* ============================ 6. 账号匹配排序 ============================ */

    /**
     * 按当前 Web 域名 / 原生 App 上下文，给出应该自动填充的账号候选（高分在前）。
     *
     * 严格顺序：
     * 1. 过滤回收站（`deletedAt != null`）。
     * 2. 网页场景（能规范化出主机）：先校验协议，再按「精确主机 100 > 同注册域 85 >
     *    标题品牌词 65 / 50 > 备注 40」打分；但**条目已显式填了域名时只认前两档**。
     *    **协议不安全时直接返回空**。
     * 3. 浏览器但没域名：**直接返回空**（绝不拿浏览器包名 / 应用名去猜）。
     * 4. 原生 App 场景：按 `androidapp://` 包名 > 注册域品牌词 > 标题 > 备注打分。
     *
     * 排序：`score DESC` → `pinned DESC` → `lastUsedAt DESC` → `updatedAt DESC` → `id ASC`。
     */
    fun matchAccounts(
        entries: List<AccountEntry>,
        webDomain: String?,
        webScheme: String? = null,
        appPackage: String? = null,
        appLabel: String? = null,
        extraBrowsers: Set<String> = emptySet()
    ): List<AccountEntry> {
        val active = entries.filter { it.deletedAt == null }
        if (active.isEmpty()) return emptyList()

        val normDomain = extractHost(webDomain)

        val scored: List<Pair<AccountEntry, Int>> = if (normDomain != null) {
            // 分支 1：网页场景。协议不白名单 → 整个场景作废。
            if (!isSafeWebScheme(webScheme)) return emptyList()
            val targetBase = extractBaseDomain(normDomain)
            val targetStem = targetBase?.let { domainStem(it) }
            active.map { entry -> entry to webScore(entry, normDomain, targetBase, targetStem) }
        } else {
            // 分支 2：浏览器但没拿到域名（空白页 / 解析失败）→ 放弃，防跨站误填。
            if (isBrowserPackage(appPackage, extraBrowsers)) return emptyList()

            // 分支 3：原生 App 场景。
            val tokens = extractPackageTokens(appPackage)
            val cleanLabel = appLabel?.trim()?.lowercase()?.takeIf { it.length >= 2 }
            val cleanPkg = appPackage?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            active.map { entry -> entry to nativeScore(entry, cleanPkg, tokens, cleanLabel) }
        }

        return scored
            .filter { it.second > 0 }
            .sortedWith(accountComparator())
            .map { it.first }
    }

    private fun accountComparator(): Comparator<Pair<AccountEntry, Int>> =
        compareByDescending<Pair<AccountEntry, Int>> { it.second }
            .thenByDescending { it.first.pinned }
            .thenByDescending { it.first.lastUsedAt }
            .thenByDescending { it.first.updatedAt }
            .thenBy { it.first.id }

    /**
     * 网页评分：取单条最高命中分。
     *
     * **安全红线**：条目一旦显式填了网站域名，就只能靠域名拿分（精确 100 / 同注册域 85），
     * 其余情况直接 0。绝不允许「已绑定 github.com 的账号」因为标题或备注里出现某个词，
     * 就被 `github.evil.xyz` 这类钓鱼站以 50 / 40 的低分命中 —— 认证页会把低分候选展示成
     * 「可能匹配」，用户一次误点就交出了密码。因此低分兜底只保留给**没填网址**的条目
     * （它们本来就不绑定任何站点，只能靠标题 / 备注提示）。
     */
    private fun webScore(
        entry: AccountEntry,
        normDomain: String,
        targetBase: String?,
        targetStem: String?
    ): Int {
        // 显式绑定主机 = 主网址 + 备注里「关联站点:」行（一个账号可同时绑官网与 App）。
        val boundHosts = buildList {
            extractHost(entry.websiteUrl)?.let { add(it) }
            addAll(extractLinkedWebHosts(entry))
        }
        if (boundHosts.isNotEmpty()) {
            // 100：就是同一个绑定主机（`www.` 视为同一主机）。
            if (boundHosts.any { stripWww(it) == stripWww(normDomain) }) return 100
            // 85：同注册域的不同子域（accounts.google.com ↔ mail.google.com）。
            if (targetBase != null && boundHosts.any { extractBaseDomain(it) == targetBase }) return 85
            // 已绑定其它站点：不降级、不猜、不给任何分数。
            return 0
        }

        val title = entry.title.trim()
        val titleLower = title.lowercase()
        // 65：标题就是品牌词（「GitHub」）。
        if (targetStem != null && targetStem.length >= 3 &&
            title.equals(targetStem, ignoreCase = true)
        ) {
            return 65
        }
        // 50：标题包含品牌词（「GitHub 主号」）。
        if (targetStem != null && targetStem.length >= 3 && titleLower.contains(targetStem)) return 50

        // 40：备注里写明了域名。
        val notes = entry.notes?.lowercase()
        if (notes != null && notes.isNotEmpty()) {
            if (notes.contains(normDomain)) return 40
            if (targetBase != null && targetBase.length >= 4 && notes.contains(targetBase)) return 40
        }
        return 0
    }

    /** 原生 App 评分：取单条最高命中分。 */
    private fun nativeScore(
        entry: AccountEntry,
        cleanPkg: String?,
        tokens: List<String>,
        cleanLabel: String?
    ): Int {
        // 100：条目本身 / 显式关联绑定里就是这个 App（官网 + App 双绑不互相覆盖）。
        if (cleanPkg != null && cleanPkg in extractLinkedAndroidPackages(entry)) return 100

        // 80：条目网址的注册域品牌词 = 包名品牌词 / 应用名（com.zhihu.android ↔ zhihu.com）。
        val entryBase = extractHost(entry.websiteUrl)?.let { extractBaseDomain(it) }
        val entryStem = entryBase?.let { domainStem(it) }
        if (entryStem != null) {
            if (tokens.any { it.length >= 3 && it == entryStem }) return 80
            if (cleanLabel != null && entryStem == cleanLabel) return 80
        }

        val titleLower = entry.title.trim().lowercase()
        // 75：标题精确等于应用名 / 包名品牌词（「知乎」「zhihu」）。
        if (cleanLabel != null && titleLower == cleanLabel) return 75
        if (tokens.any { it.length >= 3 && titleLower == it }) return 75
        // 55：标题与应用名互相包含（「知乎日报」/「微信小号」）。
        if (cleanLabel != null && titleLower.length >= 2 &&
            (titleLower.contains(cleanLabel) || cleanLabel.contains(titleLower))
        ) {
            return 55
        }
        // 45：标题包含包名品牌词。
        if (tokens.any { it.length >= 3 && titleLower.contains(it) }) return 45
        // 40：备注里写了包名。
        val notes = entry.notes?.lowercase()
        if (cleanPkg != null && notes != null && notes.contains(cleanPkg)) return 40
        return 0
    }

    /* ============================ 7. 2FA / TOTP 匹配 ============================ */

    /**
     * 2FA 候选排序：规则与 [matchAccounts] 同源（同样的防钓鱼隔离），
     * 只是主体换成 `TotpEntry.issuer`。
     *
     * 网页场景：`issuer` 与注册域品牌词 / 注册域 / 精确主机比对 —— 精确 90、包含 65、
     * 备注命中域名 45。原生 App 场景：`issuer` 与应用名 / 包名品牌词比对。
     */
    fun matchTotps(
        entries: List<TotpEntry>,
        webDomain: String?,
        webScheme: String? = null,
        appPackage: String? = null,
        appLabel: String? = null,
        extraBrowsers: Set<String> = emptySet()
    ): List<TotpEntry> {
        val active = entries.filter { it.deletedAt == null }
        if (active.isEmpty()) return emptyList()

        val normDomain = extractHost(webDomain)

        val scored: List<Pair<TotpEntry, Int>> = if (normDomain != null) {
            if (!isSafeWebScheme(webScheme)) return emptyList()
            val targetBase = extractBaseDomain(normDomain)
            val targetStem = targetBase?.let { domainStem(it) }
            active.map { entry -> entry to totpWebScore(entry, normDomain, targetBase, targetStem) }
        } else {
            if (isBrowserPackage(appPackage, extraBrowsers)) return emptyList()
            val tokens = extractPackageTokens(appPackage)
            val cleanLabel = appLabel?.trim()?.lowercase()?.takeIf { it.length >= 2 }
            val cleanPkg = appPackage?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            active.map { entry -> entry to totpNativeScore(entry, cleanPkg, tokens, cleanLabel) }
        }

        return scored
            .filter { it.second > 0 }
            .sortedWith(totpComparator())
            .map { it.first }
    }

    private fun totpComparator(): Comparator<Pair<TotpEntry, Int>> =
        compareByDescending<Pair<TotpEntry, Int>> { it.second }
            .thenByDescending { it.first.pinned }
            .thenByDescending { it.first.lastUsedAt }
            .thenByDescending { it.first.updatedAt }
            .thenBy { it.first.id }

    /* ====================== 7.1 免确认直出（高置信度） ====================== */

    /**
     * **免确认自动填充**的账号候选（会直接填进输入框，不再弹确认框）。
     *
     * 与 [matchAccounts] 的区别不是「更聪明」，而是「更保守」：
     * - 先判来源可信度；`UNTRUSTED_PUBLIC_HTTP` / `EMBEDDED_WEBVIEW_IN_APP` / `BLOCKED`
     *   一律返回空（明文页面可被注入，内嵌 WebView 可能由恶意 App 伪造域名）。
     * - 网页场景只放行 [AUTO_FILL_MIN_WEB_SCORE]（100 精确主机 / 85 同注册域），
     *   标题与备注兜底**永远不参与直出**。
     * - 原生 App 场景只放行 [AUTO_FILL_MIN_NATIVE_SCORE]（`androidapp://<pkg>` 精确绑定），
     *   应用名 / 品牌词猜测一律不直出，防「伪装成 GitHub 的 App」拿走密码。
     */
    fun matchAccountsForAutoFill(
        entries: List<AccountEntry>,
        webDomain: String?,
        webScheme: String? = null,
        appPackage: String? = null,
        appLabel: String? = null,
        extraBrowsers: Set<String> = emptySet()
    ): List<AccountEntry> {
        val active = entries.filter { it.deletedAt == null }
        if (active.isEmpty()) return emptyList()

        val trust = assessOriginTrust(webDomain, webScheme, appPackage, extraBrowsers)
        val scored: List<Pair<AccountEntry, Int>> = when (trust) {
            OriginTrust.TRUSTED_BROWSER_HTTPS,
            OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP -> {
                val normDomain = extractHost(webDomain) ?: return emptyList()
                val targetBase = extractBaseDomain(normDomain)
                val targetStem = targetBase?.let { domainStem(it) }
                active
                    .map { entry -> entry to webScore(entry, normDomain, targetBase, targetStem) }
                    .filter { it.second >= AUTO_FILL_MIN_WEB_SCORE }
            }

            OriginTrust.NATIVE_APP -> {
                val tokens = extractPackageTokens(appPackage)
                val cleanLabel = appLabel?.trim()?.lowercase()?.takeIf { it.length >= 2 }
                val cleanPkg = appPackage?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                active
                    .map { entry -> entry to nativeScore(entry, cleanPkg, tokens, cleanLabel) }
                    .filter { it.second >= AUTO_FILL_MIN_NATIVE_SCORE }
            }

            OriginTrust.UNTRUSTED_PUBLIC_HTTP,
            OriginTrust.EMBEDDED_WEBVIEW_IN_APP,
            OriginTrust.BLOCKED -> return emptyList()
        }

        return scored.sortedWith(accountComparator()).map { it.first }
    }

    /**
     * **免确认自动填充**的 2FA 候选。
     *
     * 比账号更严格：一次性验证码本身就是「第二因素」，一旦被钓鱼站拿到就等于 2FA 失效，
     * 所以这里**只认精确域名**（或非多租户托管域上的品牌词精确匹配），
     * 不做包含匹配、不看备注、不认 `appLabel`。
     */
    fun matchTotpsForAutoFill(
        entries: List<TotpEntry>,
        webDomain: String?,
        webScheme: String? = null,
        appPackage: String? = null,
        appLabel: String? = null,
        extraBrowsers: Set<String> = emptySet()
    ): List<TotpEntry> {
        val active = entries.filter { it.deletedAt == null }
        if (active.isEmpty()) return emptyList()

        val trust = assessOriginTrust(webDomain, webScheme, appPackage, extraBrowsers)
        val scored: List<Pair<TotpEntry, Int>> = when (trust) {
            OriginTrust.TRUSTED_BROWSER_HTTPS,
            OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP -> {
                val normDomain = extractHost(webDomain) ?: return emptyList()
                val targetBase = extractBaseDomain(normDomain)
                val targetStem = targetBase?.let { domainStem(it) }
                // 多租户托管域下品牌词毫无所有权含义（谁都能开 github.vercel.app）。
                val multiTenant = isMultiTenantHost(normDomain)
                active.mapNotNull { entry ->
                    val issuer = entry.issuer.trim().lowercase()
                    if (issuer.isEmpty()) return@mapNotNull null
                    val score = when {
                        issuer == normDomain -> 100
                        targetBase != null && issuer == targetBase -> 95
                        targetStem != null && targetStem.length >= 3 &&
                            issuer == targetStem && !multiTenant -> 90
                        else -> return@mapNotNull null
                    }
                    entry to score
                }
            }

            OriginTrust.NATIVE_APP -> {
                // 只认「issuer 就是当前包名」，绝不看 appLabel —— 恶意 App 可以把应用名
                // 改成「GitHub」，但那骗不过包名。
                val cleanPkg = appPackage?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                    ?: return emptyList()
                active
                    .filter { it.issuer.trim().lowercase() == cleanPkg }
                    .map { it to 100 }
            }

            OriginTrust.UNTRUSTED_PUBLIC_HTTP,
            OriginTrust.EMBEDDED_WEBVIEW_IN_APP,
            OriginTrust.BLOCKED -> return emptyList()
        }

        return scored.sortedWith(totpComparator()).map { it.first }
    }

    private fun totpWebScore(
        entry: TotpEntry,
        normDomain: String,
        targetBase: String?,
        targetStem: String?
    ): Int {
        val issuer = entry.issuer.trim().lowercase()
        if (issuer.isNotEmpty()) {
            // 90：issuer 就是品牌词 / 注册域 / 精确主机。
            if (targetStem != null && targetStem.length >= 3 && issuer == targetStem) return 90
            if (targetBase != null && issuer == targetBase) return 90
            if (issuer == normDomain) return 90
            // 65：issuer **向前**包含品牌词 / 注册域（「GitHub Work」）。
            // 刻意不做反向包含：`issuer="aws"` 曾被 `targetStem="claws"` 反向命中，
            // 导致访问 claws.com 时把 AWS 的 2FA 码暴露出去。
            if (targetBase != null && targetBase.length >= 4 && issuer.contains(targetBase)) return 65
            if (targetStem != null && targetStem.length >= 3 &&
                issuer.contains(targetStem)
            ) {
                return 65
            }
        }

        val notes = entry.notes?.lowercase()
        if (notes != null && notes.isNotEmpty()) {
            if (notes.contains(normDomain)) return 45
            if (targetBase != null && targetBase.length >= 4 && notes.contains(targetBase)) return 45
        }
        return 0
    }

    private fun totpNativeScore(
        entry: TotpEntry,
        cleanPkg: String?,
        tokens: List<String>,
        cleanLabel: String?
    ): Int {
        val issuer = entry.issuer.trim().lowercase()
        if (issuer.isNotEmpty()) {
            // 90：issuer 就是应用名 / 包名品牌词 / 完整包名。
            if (cleanLabel != null && issuer == cleanLabel) return 90
            if (tokens.any { it.length >= 3 && issuer == it }) return 90
            if (cleanPkg != null && issuer == cleanPkg) return 90
            // 65：issuer 与应用名 / 品牌词互相包含。
            if (cleanLabel != null &&
                (issuer.contains(cleanLabel) ||
                    (issuer.length >= 3 && cleanLabel.contains(issuer)))
            ) {
                return 65
            }
            val tokenHitsIssuer = tokens.any { token ->
                token.length >= 3 &&
                    (issuer.contains(token) || (issuer.length >= 3 && token.contains(issuer)))
            }
            if (tokenHitsIssuer) return 65
        }

        val notes = entry.notes?.lowercase()
        if (cleanPkg != null && notes != null && notes.contains(cleanPkg)) return 45
        return 0
    }

    /* ============================ 8. 新账号标题建议 ============================ */

    /**
     * 保存新账号时的标题建议。
     *
     * 优先级：网页注册域（`login.github.com` → `github.com`，IP / localhost 原样）→
     * 非浏览器 App 的应用名 → 包名品牌词 → `"新账号"`。
     *
     * 浏览器包名刻意跳过「应用名」：在 Chrome 里点「保存账号」时应用名恒为 Chrome /
     * Edge，拿它当标题只会得到一堆「Chrome」，毫无辨识度。
     */
    fun suggestTitle(
        webDomain: String?,
        appLabel: String?,
        appPackage: String?,
        extraBrowsers: Set<String> = emptySet()
    ): String {
        val baseDomain = extractHost(webDomain)?.let { extractBaseDomain(it) }
        if (!baseDomain.isNullOrBlank()) return baseDomain

        if (!isBrowserPackage(appPackage, extraBrowsers) && !appLabel.isNullOrBlank()) return appLabel.trim()

        return extractPackageTokens(appPackage).firstOrNull() ?: "新账号"
    }

    /* ==================== 8.1 显式关联绑定（官网 + App 双绑） ==================== */

    /**
     * 条目已显式绑定的原生 App 包名集合：主网址里的 `androidapp://<pkg>`
     * + 备注中出现过的所有 `androidapp://<pkg>`（小写）。
     *
     * 备注是纯文本，这里只提取「用户明确写下的 App 链接」，不做任何模糊推断。
     */
    fun extractLinkedAndroidPackages(entry: AccountEntry): Set<String> {
        val packages = LinkedHashSet<String>()
        extractAndroidAppPackage(entry.websiteUrl)?.let(packages::add)
        val notes = entry.notes
        if (!notes.isNullOrEmpty()) {
            ANDROID_APP_LINK_REGEX.findAll(notes).forEach { match ->
                val pkg = match.groupValues[1].trim().lowercase()
                if (pkg.isNotEmpty()) packages.add(pkg)
            }
        }
        return packages
    }

    /**
     * 条目备注里显式写下的「关联站点」主机集合。
     *
     * 只识别以 `关联站点:` / `关联站点：` / `site:`（忽略大小写）开头的行，
     * 提取冒号后的 URL 主机；普通备注（例如「github.com 镜像」）不参与，
     * 避免把任意备注文字升级成绑定，放宽防钓鱼边界。
     */
    fun extractLinkedWebHosts(entry: AccountEntry): Set<String> {
        val notes = entry.notes ?: return emptySet()
        if (notes.isBlank()) return emptySet()

        val hosts = LinkedHashSet<String>()
        notes.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val lower = trimmed.lowercase()
            val prefixLength = when {
                lower.startsWith("关联站点:") -> "关联站点:".length
                lower.startsWith("关联站点：") -> "关联站点：".length
                lower.startsWith("site:") -> "site:".length
                else -> -1
            }
            if (prefixLength < 0) return@forEach
            val target = trimmed.substring(prefixLength).trim()
            extractHost(target)?.let(hosts::add)
        }
        return hosts
    }

    /**
     * 把当前填充来源「顺便绑定」到条目上（下次即可 100 分精确直出）。
     *
     * - 可信浏览器（HTTPS / 本机内网 HTTP）：无网址 → 直写 `websiteUrl`；
     *   已有官网且不同 → 只在备注追加 `关联站点: <url>`，**绝不覆盖**原网址。
     * - 原生 App：无网址 → 直写 `androidapp://<pkg>`；已有官网 → 备注追加
     *   `androidapp://<pkg>`，保留官网（一账号双绑）。
     * - 公网 HTTP / 内嵌 WebView / 非法协议：**安全拒绝**，原样返回。
     *
     * 幂等：同一来源重复调用不会重复追加。
     */
    fun appendBinding(
        entry: AccountEntry,
        webDomain: String?,
        webScheme: String?,
        appPackage: String?,
        extraBrowsers: Set<String> = emptySet()
    ): AccountEntry {
        return when (assessOriginTrust(webDomain, webScheme, appPackage, extraBrowsers)) {
            OriginTrust.TRUSTED_BROWSER_HTTPS,
            OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP -> {
                val normHost = extractHost(webDomain) ?: return entry
                val scheme = if (webScheme?.trim()?.lowercase() == "http") "http" else "https"
                val targetUrl = "$scheme://$normHost"

                if (entry.websiteUrl.isNullOrBlank()) return entry.copy(websiteUrl = targetUrl)

                val sameHost =
                    extractHost(entry.websiteUrl)?.let { stripWww(it) == stripWww(normHost) } == true
                val alreadyBound = sameHost ||
                    extractLinkedWebHosts(entry).any { stripWww(it) == stripWww(normHost) }
                if (alreadyBound) return entry

                entry.copy(
                    notes = appendNoteLine(entry.notes, "$LINKED_SITE_PREFIX$targetUrl")
                )
            }

            OriginTrust.NATIVE_APP -> {
                val cleanPkg = appPackage?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                    ?: return entry
                if (cleanPkg in extractLinkedAndroidPackages(entry)) return entry
                if (entry.websiteUrl.isNullOrBlank()) {
                    return entry.copy(websiteUrl = "androidapp://$cleanPkg")
                }
                // 已有官网：绝不覆盖，改成备注里追加 App 链接。
                entry.copy(notes = appendNoteLine(entry.notes, "androidapp://$cleanPkg"))
            }

            OriginTrust.UNTRUSTED_PUBLIC_HTTP,
            OriginTrust.EMBEDDED_WEBVIEW_IN_APP,
            OriginTrust.BLOCKED -> entry
        }
    }

    /* ================================ 内部工具 ================================ */

    /** `www.` 前缀视为同一主机（用户手填时常见）。 */
    private fun stripWww(host: String): String =
        if (host.length > 4 && host.startsWith("www.")) host.substring(4) else host

    /** 在备注末尾另起一行追加；原备注空白时直接作为唯一一行。 */
    private fun appendNoteLine(notes: String?, line: String): String =
        if (notes.isNullOrBlank()) line else "$notes\n$line"

    /**
     * `xxx:yyy` 究竟是「协议」还是「主机:端口」？
     *
     * 冒号后是纯数字端口，且冒号前含 `.` 或就是 `localhost`，才当成主机。
     * 这样 `login.github.com:8443`、`localhost:8080` 不会被误判成未知协议，
     * 而 `javascript:alert(1)`、`mailto:a@b.com` 会被 [extractHost] 拒绝。
     */
    private fun isHostWithPort(prefix: String, rest: String): Boolean {
        val port = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (port.isEmpty() || !port.all { it.isDigit() }) return false
        return prefix.contains('.') || prefix.equals("localhost", ignoreCase = true)
    }
}
