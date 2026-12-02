package com.boxkey.vault.crypto

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * TOTP 算法族（RFC 6238）。[hmacName] 直接喂给 [Mac.getInstance]，[label] 用于 UI 展示。
 */
enum class TotpAlgorithm(val hmacName: String, val label: String) {
    SHA1("HmacSHA1", "SHA-1"),
    SHA256("HmacSHA256", "SHA-256"),
    SHA512("HmacSHA512", "SHA-512");

    companion object {
        /** 宽容解析：`SHA-256` / `sha256` / `HmacSHA256` 都归一到 [SHA256]，未知值回退 [SHA1]。 */
        fun from(raw: String?): TotpAlgorithm = when (raw?.trim()?.uppercase()?.replace("-", "")) {
            "SHA256", "HMACSHA256" -> SHA256
            "SHA512", "HMACSHA512" -> SHA512
            else -> SHA1
        }
    }
}

/** 一次 TOTP 计算结果：明文码 + 展示分组 + 倒计时（秒/进度）。 */
data class TotpCode(
    val code: String,          // 纯数字，如 "482915"
    val formatted: String,     // 分组显示，6 位为 "482 915"，8 位为 "4829 1503"
    val remainingSeconds: Int, // 当前周期剩余秒数（1..period）
    val progress: Float        // 剩余进度（0f..1f，精确到毫秒用于丝滑圆环动画）
)

/** `otpauth://totp/...` 解析结果。[secret] 已规范化为大写、无空白的 Base32。 */
data class ParsedOtpAuth(
    val issuer: String,
    val account: String,
    val secret: String,        // 规范化后的大写去空格 Base32
    val algorithm: TotpAlgorithm = TotpAlgorithm.SHA1,
    val digits: Int = 6,
    val period: Int = 30
)

/**
 * 纯 JDK 的 TOTP 引擎（RFC 4648 Base32 + RFC 6238 TOTP）。
 *
 * 刻意不依赖任何 `android.*`：整个 2FA 核心可以在 JVM 单测里被完整覆盖，
 * UI 层只负责展示 [TotpCode]。密钥只在内存里短暂存在，不做任何持久化。
 */
object TotpGenerator {

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** 去掉空白与分隔横杠并转大写（不做 Base32 合法性校验）。 */
    fun normalizeSecret(raw: String): String =
        raw.filterNot { it.isWhitespace() || it == '-' }.uppercase()

    /**
     * 标准 RFC 4648 Base32 解码。
     *
     * 忽略空白、`-`、大小写与末尾 `=` 填充；若去噪后为空或含有 `A-Z` / `2-7` 以外的字符，
     * 抛 [IllegalArgumentException]。
     */
    fun decodeBase32(raw: String): ByteArray {
        val cleaned = normalizeSecret(raw).trimEnd('=')
        require(cleaned.isNotEmpty()) { "empty Base32 secret" }
        for (c in cleaned) {
            require(c in 'A'..'Z' || c in '2'..'7') { "invalid Base32 character: $c" }
        }

        val out = ByteArray(cleaned.length * 5 / 8)
        var buffer = 0
        var bits = 0
        var index = 0
        for (c in cleaned) {
            val value = BASE32_ALPHABET.indexOf(c)
            buffer = (buffer shl 5) or value
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out[index++] = ((buffer shr bits) and 0xff).toByte()
            }
        }
        return out
    }

    /** 密钥是否可用：非空且能成功解码出至少 1 字节。 */
    fun isValidSecret(raw: String): Boolean =
        runCatching { decodeBase32(raw).isNotEmpty() }.getOrDefault(false)

    /**
     * 生成当前时间窗口的 TOTP。
     *
     * 时间与 window 均以毫秒/秒的整数运算推导，避免浮点误差导致跨窗口瞬间的抖动；
     * [progress] 精确到毫秒，供圆环动画平滑收尾。
     */
    fun generateCode(
        secret: String,
        nowMs: Long = System.currentTimeMillis(),
        period: Int = 30,
        digits: Int = 6,
        algorithm: TotpAlgorithm = TotpAlgorithm.SHA1
    ): TotpCode {
        val safePeriod = period.coerceAtLeast(1)
        val safeDigits = if (digits == 8) 8 else 6
        val key = decodeBase32(secret)
        require(key.isNotEmpty()) { "empty TOTP secret" }

        val counter = Math.floorDiv(nowMs / 1000L, safePeriod.toLong())
        val message = ByteArray(8) { i -> (counter ushr (56 - 8 * i)).toByte() }

        val mac = Mac.getInstance(algorithm.hmacName)
        mac.init(SecretKeySpec(key, algorithm.hmacName))
        val hash = mac.doFinal(message)

        val offset = hash.last().toInt() and 0x0f
        val truncated = ((hash[offset].toInt() and 0x7f) shl 24) or
            ((hash[offset + 1].toInt() and 0xff) shl 16) or
            ((hash[offset + 2].toInt() and 0xff) shl 8) or
            (hash[offset + 3].toInt() and 0xff)

        val modulus = if (safeDigits == 8) 100_000_000L else 1_000_000L
        val code = (truncated.toLong() % modulus).toString().padStart(safeDigits, '0')

        val periodMs = safePeriod * 1000L
        val elapsedMs = Math.floorMod(nowMs, periodMs)
        val remainingMs = periodMs - elapsedMs
        val remainingSeconds = ((remainingMs + 999L) / 1000L).toInt().coerceIn(1, safePeriod)
        val progress = (remainingMs.toFloat() / periodMs.toFloat()).coerceIn(0f, 1f)

        val half = safeDigits / 2
        val formatted = code.substring(0, half) + " " + code.substring(half)

        return TotpCode(
            code = code,
            formatted = formatted,
            remainingSeconds = remainingSeconds,
            progress = progress
        )
    }

    /**
     * 构造标准 Key URI（`otpauth://totp/...`），供二维码导出与迁移使用。
     *
     * 编码规则与 Google Authenticator / 1Password / Aegis / iOS 密码兼容：
     * - label 与 query 都走 RFC 3986 百分号编码，空格编码为 `%20` 而非表单语义的 `+`；
     * - 有 issuer 且有 account 时 label 为 `issuer:account`，只有一方时只写该方，都为空时回退 `2FA`；
     * - [secret] 先规范化（去空白/横杠、转大写）再去掉 Base32 填充，非法密钥直接抛异常；
     * - 位数只接受 6 / 8，其余一律按 6 位；周期至少 1 秒。
     */
    fun buildOtpAuthUri(
        issuer: String,
        account: String = "",
        secret: String,
        algorithm: TotpAlgorithm = TotpAlgorithm.SHA1,
        digits: Int = 6,
        period: Int = 30
    ): String {
        val cleanSecret = normalizeSecret(secret).trimEnd('=')
        require(isValidSecret(cleanSecret)) { "invalid Base32 secret" }

        val cleanIssuer = issuer.trim()
        val cleanAccount = account.trim()
        val safeDigits = if (digits == 8) 8 else 6
        val safePeriod = period.coerceAtLeast(1)

        val label = when {
            cleanIssuer.isNotEmpty() && cleanAccount.isNotEmpty() ->
                encodeComponent(cleanIssuer) + ":" + encodeComponent(cleanAccount)
            cleanIssuer.isNotEmpty() -> encodeComponent(cleanIssuer)
            cleanAccount.isNotEmpty() -> encodeComponent(cleanAccount)
            else -> "2FA"
        }

        val query = buildString {
            append("secret=").append(cleanSecret)
            if (cleanIssuer.isNotEmpty()) {
                append("&issuer=").append(encodeComponent(cleanIssuer))
            }
            append("&algorithm=").append(algorithm.name)
            append("&digits=").append(safeDigits)
            append("&period=").append(safePeriod)
        }

        return "otpauth://totp/$label?$query"
    }

    /**
     * 解析 `otpauth://totp/<label>?secret=...&issuer=...&algorithm=...&digits=...&period=...`。
     *
     * 任何无法使用的输入（非 totp、缺 secret、secret 非法、URI 语法错误）都返回 `null`，
     * 让调用方走「扫码失败」分支而不是崩溃。
     */
    fun parseOtpAuthUri(uri: String): ParsedOtpAuth? = runCatching {
        val parsed = URI(uri.trim())
        val scheme = parsed.scheme
        val host = parsed.host
        if (scheme == null || !scheme.equals("otpauth", ignoreCase = true)) return@runCatching null
        if (host == null || !host.equals("totp", ignoreCase = true)) return@runCatching null

        val params = parseQuery(parsed.rawQuery)

        val rawLabel = (parsed.rawPath ?: "").trimStart('/')
        val label = decodeComponent(rawLabel)

        val labelIssuer: String
        val account: String
        val colon = label.indexOf(':')
        if (colon >= 0) {
            labelIssuer = label.substring(0, colon).trim()
            account = label.substring(colon + 1).trim()
        } else {
            labelIssuer = ""
            account = label.trim()
        }

        val rawSecret = params["secret"] ?: return@runCatching null
        // 存进 ParsedOtpAuth 的 secret 去掉无意义的 `=` 填充，方便展示与再次生成
        val secret = normalizeSecret(rawSecret).trimEnd('=')
        if (!isValidSecret(secret)) return@runCatching null

        val queryIssuer = params["issuer"]?.trim().orEmpty()
        val issuer = when {
            queryIssuer.isNotEmpty() -> queryIssuer
            labelIssuer.isNotEmpty() -> labelIssuer
            account.isNotEmpty() -> account
            else -> "2FA"
        }

        val digits = params["digits"]?.trim()?.toIntOrNull()
            ?.takeIf { it == 6 || it == 8 } ?: 6
        val period = params["period"]?.trim()?.toIntOrNull()
            ?.takeIf { it > 0 } ?: 30

        ParsedOtpAuth(
            issuer = issuer,
            account = account,
            secret = secret,
            algorithm = TotpAlgorithm.from(params["algorithm"]),
            digits = digits,
            period = period
        )
    }.getOrNull()

    /** 逐段解析 query；`+` 按表单语义当作空格（[URLDecoder] 的默认行为）。 */
    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
            val rawValue = if (eq >= 0) pair.substring(eq + 1) else ""
            // 重复参数保留第一个，与常见认证器实现一致
            result.putIfAbsent(decodeComponent(rawKey), decodeComponent(rawValue))
        }
        return result
    }

    private fun decodeComponent(raw: String): String =
        URLDecoder.decode(raw, "UTF-8")

    /**
     * RFC 3986 百分号编码：[URLEncoder] 的 `+` 是 HTML 表单语义，
     * 认证器解析 label / query 时普遍按字面量处理，因此必须替换成 `%20`。
     */
    private fun encodeComponent(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
}
