package com.boxkey.vault.util

import java.net.URI

/**
 * 网址规范化与安全协议白名单。
 *
 * 刻意只依赖 JDK（不出现任何 `android.*`），因此可在纯 JVM 单测里直接覆盖：
 * 详情页「打开网址」这类会把手输内容交给系统浏览器的动作，必须先在这里被收敛成
 * 只可能是 `http` / `https` 的地址，避免 `javascript:`、`file:`、`intent:` 之类
 * 协议被 `ACTION_VIEW` 误拉起。
 */
object UrlUtils {

    /** `scheme://...` 形式（scheme 已带 authority 起始符）。 */
    private val SCHEME_WITH_AUTHORITY = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*)://")

    /** `xxx:` 形式，可能真是 scheme，也可能只是 `host:port`。 */
    private val SCHEME_LIKE = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*):")

    private val ALLOWED_SCHEMES = setOf("http", "https")

    /** 普通主机名允许的字符（IDN 交给 URI 自行判定，非法则整体返回 null）。 */
    private val PLAIN_HOST = Regex("^[A-Za-z0-9.\\-_~%]+$")

    /** IPv6 字面量（`getHost()` 返回时可能带方括号，不同 JDK 行为略有差异）。 */
    private val IPV6_BRACKETED = Regex("^\\[[0-9A-Fa-f:.]+]$")
    private val IPV6_BARE = Regex("^[0-9A-Fa-f:.]+$")

    /**
     * 将用户填写的网站字段规范化为可安全拉起浏览器的 http/https URL。
     *
     * 规则：
     * - 去除首尾空白；空串或内部含空白/控制字符返回 null。
     * - 仅放行 `http://` 与 `https://`（大小写不敏感，并规范化 scheme 为小写）。
     * - 显式拦截危险或非网页协议（如 `javascript:`、`file:`、`content:`、`intent:`、
     *   `data:`、`tel:`、`mailto:`、`ftp://` 等），返回 null。
     * - 无协议头时自动补全 `https://`；`localhost:8080`、`192.168.1.1:8080/login`
     *   这类 `host:port` 不会被误判成协议。
     * - 通过 [java.net.URI] 校验最终必须存在合法非空 host。
     */
    fun normalizeLaunchUrl(raw: String?): String? {
        if (raw == null) return null

        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // 内部空白 / 控制字符一律拒绝（同时挡掉 "java\nscript:" 这类绕过写法）。
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null

        val candidate = when {
            SCHEME_WITH_AUTHORITY.containsMatchIn(trimmed) -> {
                val match = SCHEME_WITH_AUTHORITY.find(trimmed) ?: return null
                val scheme = match.groupValues[1].lowercase()
                if (scheme !in ALLOWED_SCHEMES) return null
                // 只小写化 scheme，路径 / 查询 / 片段的大小写原样保留。
                scheme + "://" + trimmed.substring(match.range.last + 1)
            }

            SCHEME_LIKE.containsMatchIn(trimmed) -> {
                val match = SCHEME_LIKE.find(trimmed) ?: return null
                val afterColon = trimmed.substring(match.range.last + 1)
                // "localhost:8080" / "example.com:443/x" 是 host:port，而非协议。
                if (looksLikePort(afterColon)) "https://$trimmed" else return null
            }

            else -> "https://$trimmed"
        }

        // authority 段必须是实心的：挡掉 "https://"、"https://#x"、"https://://foo" 这类残形，
        // 不把判定完全押在 JDK URI 对畸形 authority 的宽松度上。
        val authorityStart = candidate.indexOf("://") + 3
        val rest = candidate.substring(authorityStart)
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authority = if (authorityEnd < 0) rest else rest.substring(0, authorityEnd)
        if (authority.isEmpty() || authority.startsWith(":") || authority.startsWith("/")) return null

        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        if (!isLegalHost(host)) return null

        return candidate
    }

    /** 冒号之后是否紧跟「纯数字端口，直到结尾或 `/` `?` `#`」。 */
    private fun looksLikePort(afterColon: String): Boolean {
        if (afterColon.isEmpty()) return false
        val end = afterColon.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val port = if (end < 0) afterColon else afterColon.substring(0, end)
        return port.isNotEmpty() && port.all { it.isDigit() }
    }

    private fun isLegalHost(host: String): Boolean {
        if (host.isEmpty()) return false
        if (host.startsWith("[")) return IPV6_BRACKETED.matches(host)
        if (host.contains(':')) return IPV6_BARE.matches(host)
        if (!PLAIN_HOST.matches(host)) return false
        // 至少含一个字母或数字，排除 "."、"-" 之类的空壳 host。
        return host.any { it.isLetterOrDigit() }
    }
}
