package com.boxkey.vault.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TOTP 引擎的纯 JVM 测试（无 Robolectric、无设备）。
 *
 * 重点是三件事：
 * 1. RFC 6238 官方向量逐位对齐 —— 证明 HMAC/截断/取模链路没写错；
 * 2. Base32 与 otpauth URI 的容错边界 —— 证明用户粘贴/扫码的各种脏输入不会炸；
 * 3. 倒计时的整数边界 —— 证明圆环与秒数在跨窗口瞬间不跳变。
 */
class TotpGeneratorTest {

    /** RFC 6238 附录 B 的 SHA-1 种子：ASCII "12345678901234567890"。 */
    private val seedSha1 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    /** RFC 6238 附录 B 的 SHA-256 种子：ASCII 32 字节。 */
    private val seedSha256 = base32("12345678901234567890123456789012".toByteArray(Charsets.US_ASCII))

    /** RFC 6238 附录 B 的 SHA-512 种子：ASCII 64 字节。 */
    private val seedSha512 = base32(
        "1234567890123456789012345678901234567890123456789012345678901234".toByteArray(Charsets.US_ASCII)
    )

    // ---------------------------------------------------------------- RFC 6238

    @Test
    fun `RFC 6238 官方 SHA1 向量全部对齐`() {
        // t(秒) to 期望的 8 位码
        val vectors = listOf(
            59L to "94287082",
            1_111_111_109L to "07081804",
            1_111_111_111L to "14050471",
            1_234_567_890L to "89005924",
            2_000_000_000L to "69279037",
            20_000_000_000L to "65353130"
        )
        for ((seconds, expected) in vectors) {
            val actual = TotpGenerator.generateCode(
                secret = seedSha1,
                nowMs = seconds * 1000L,
                period = 30,
                digits = 8,
                algorithm = TotpAlgorithm.SHA1
            )
            assertEquals("SHA1 t=$seconds", expected, actual.code)
        }
    }

    @Test
    fun `RFC 6238 官方 SHA256 向量对齐`() {
        val code = TotpGenerator.generateCode(
            secret = seedSha256,
            nowMs = 59_000L,
            period = 30,
            digits = 8,
            algorithm = TotpAlgorithm.SHA256
        )
        assertEquals("46119246", code.code)
    }

    @Test
    fun `RFC 6238 官方 SHA512 向量对齐`() {
        val code = TotpGenerator.generateCode(
            secret = seedSha512,
            nowMs = 59_000L,
            period = 30,
            digits = 8,
            algorithm = TotpAlgorithm.SHA512
        )
        assertEquals("90693936", code.code)
    }

    @Test
    fun `RFC 种子 Base32 解码为 ASCII 明文`() {
        assertArrayEquals(
            "12345678901234567890".toByteArray(Charsets.US_ASCII),
            TotpGenerator.decodeBase32(seedSha1)
        )
    }

    // ------------------------------------------------------ 算法区分与格式化

    @Test
    fun `同一密钥下三种算法结果互相区分`() {
        val sha1 = TotpGenerator.generateCode(seedSha1, 59_000L, 30, 8, TotpAlgorithm.SHA1).code
        val sha256 = TotpGenerator.generateCode(seedSha1, 59_000L, 30, 8, TotpAlgorithm.SHA256).code
        val sha512 = TotpGenerator.generateCode(seedSha1, 59_000L, 30, 8, TotpAlgorithm.SHA512).code

        assertEquals("94287082", sha1)
        assertNotEquals(sha1, sha256)
        assertNotEquals(sha1, sha512)
        assertNotEquals(sha256, sha512)
        // 8 位码必须是纯数字，且不因截断产生负号
        assertTrue(sha256.matches(Regex("\\d{8}")))
        assertTrue(sha512.matches(Regex("\\d{8}")))
    }

    @Test
    fun `六位码格式化为三段加三段`() {
        val code = TotpGenerator.generateCode(seedSha1, 59_000L, digits = 6)
        assertEquals(6, code.code.length)
        assertTrue("实际: ${code.formatted}", code.formatted.matches(Regex("\\d{3} \\d{3}")))
        assertEquals(code.code.substring(0, 3) + " " + code.code.substring(3), code.formatted)
    }

    @Test
    fun `八位码格式化为四段加四段`() {
        val code = TotpGenerator.generateCode(seedSha1, 59_000L, digits = 8)
        assertEquals(8, code.code.length)
        assertTrue("实际: ${code.formatted}", code.formatted.matches(Regex("\\d{4} \\d{4}")))
        assertEquals("9428 7082", code.formatted)
    }

    @Test
    fun `非 6 或 8 的位数一律按 6 位处理`() {
        for (digits in listOf(0, 1, 5, 7, 9, 100)) {
            val code = TotpGenerator.generateCode(seedSha1, 59_000L, digits = digits)
            assertEquals("digits=$digits", 6, code.code.length)
            assertTrue(code.code.matches(Regex("\\d{6}")))
        }
    }

    @Test
    fun `超小周期被夹到 1 秒且不崩溃`() {
        for (period in listOf(-100, 0, 1)) {
            val code = TotpGenerator.generateCode(seedSha1, 59_500L, period = period)
            assertTrue(code.remainingSeconds in 1..maxOf(1, period))
            assertTrue(code.progress in 0f..1f)
        }
    }

    // ------------------------------------------------------------- Base32

    @Test
    fun `Base32 容忍小写空白横杠与填充`() {
        val expected = TotpGenerator.decodeBase32(seedSha1)
        val variants = listOf(
            seedSha1.lowercase(),
            "gezd gnbv gy3t qojq gezd gnbv gy3t qojq",
            "GEZD-GNBV-GY3T-QOJQ-GEZD-GNBV-GY3T-QOJQ",
            "  GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ  ",
            "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ====",
            "gezd-gnbv gy3t-qojq GEZDgnbvgy3tqojq===="
        )
        for (variant in variants) {
            assertArrayEquals("variant=$variant", expected, TotpGenerator.decodeBase32(variant))
            assertTrue("variant=$variant", TotpGenerator.isValidSecret(variant))
        }
        assertEquals(20, expected.size)
    }

    @Test
    fun `normalizeSecret 只去空白与横杠并转大写`() {
        assertEquals("JBSWY3DPEHPK3PXP", TotpGenerator.normalizeSecret(" jbsw y3dp-ehpk\t3pxp "))
        assertEquals("JBSWY3DPEHPK3PXP", TotpGenerator.normalizeSecret("jbsw-y3dp-ehpk-3pxp"))
        assertEquals("ABC234", TotpGenerator.normalizeSecret("abc 234"))
    }

    @Test
    fun `非法 Base32 字符既判无效也抛异常`() {
        val bad = listOf(
            "0", "1", "8", "9", "!", "GEZD0NBV", "GEZD1NBV", "GEZD8NBV",
            "GEZD9NBV", "GEZD!NBV", "JBSWY3DPEHPK3PXP+", "JBSWY3DP=EHPK3PXP"
        )
        for (raw in bad) {
            assertFalse("应判无效: $raw", TotpGenerator.isValidSecret(raw))
            assertThrows("应抛异常: $raw", IllegalArgumentException::class.java) {
                TotpGenerator.decodeBase32(raw)
            }
        }
    }

    @Test
    fun `空密钥判无效并抛异常`() {
        for (raw in listOf("", "   ", "---", "    -  - ", "====")) {
            assertFalse("应判无效: '$raw'", TotpGenerator.isValidSecret(raw))
            assertThrows("应抛异常: '$raw'", IllegalArgumentException::class.java) {
                TotpGenerator.decodeBase32(raw)
            }
        }
    }

    @Test
    fun `合法密钥被判定有效`() {
        assertTrue(TotpGenerator.isValidSecret(seedSha1))
        assertTrue(TotpGenerator.isValidSecret("jbswy3dpehpk3pxp"))
        assertTrue(TotpGenerator.isValidSecret("GEZD GNBV GY3T QOJQ"))
        assertFalse(TotpGenerator.isValidSecret("G")) // 5 bit 不足 1 字节
    }

    @Test
    fun `相同时间窗口内不同毫秒得到同一码`() {
        val a = TotpGenerator.generateCode(seedSha1, 0L)
        val b = TotpGenerator.generateCode(seedSha1, 1_000L)
        val c = TotpGenerator.generateCode(seedSha1, 29_999L)
        assertEquals(a.code, b.code)
        assertEquals(a.code, c.code)
    }

    // ------------------------------------------------------------ 倒计时边界

    @Test
    fun `整周期边界为满 30 秒与满进度`() {
        for (cycle in 0..3) {
            val code = TotpGenerator.generateCode(seedSha1, cycle * 30_000L)
            assertEquals("cycle=$cycle", 30, code.remainingSeconds)
            assertEquals("cycle=$cycle", 1f, code.progress, 1e-6f)
        }
    }

    @Test
    fun `周期中点为 15 秒与一半进度`() {
        val code = TotpGenerator.generateCode(seedSha1, 15_000L)
        assertEquals(15, code.remainingSeconds)
        assertEquals(0.5f, code.progress, 1e-6f)
    }

    @Test
    fun `最后 1 秒的秒数与进度都落在合法区间`() {
        val code = TotpGenerator.generateCode(seedSha1, 29_500L)
        assertEquals(1, code.remainingSeconds)
        assertTrue(code.progress > 0f && code.progress < 0.02f)

        // 距离换码只剩 1ms：仍显示 1 秒，进度趋近于 0 但绝不越界
        val lastMs = TotpGenerator.generateCode(seedSha1, 29_999L)
        assertEquals(1, lastMs.remainingSeconds)
        assertTrue(lastMs.progress >= 0f && lastMs.progress < 0.001f)

        // 跨过边界立刻回到满值
        val next = TotpGenerator.generateCode(seedSha1, 30_000L)
        assertEquals(30, next.remainingSeconds)
        assertEquals(1f, next.progress, 1e-6f)
    }

    @Test
    fun `自定义周期下秒数与进度保持一致`() {
        val half = TotpGenerator.generateCode(seedSha1, 30_000L, period = 60)
        assertEquals(30, half.remainingSeconds)
        assertEquals(0.5f, half.progress, 1e-6f)

        val end = TotpGenerator.generateCode(seedSha1, 59_500L, period = 60)
        assertEquals(1, end.remainingSeconds)
        assertEquals(0.5f / 60f, end.progress, 1e-5f)
    }

    @Test
    fun `任意时刻的秒数与进度恒在合法区间`() {
        var t = 0L
        while (t < 180_000L) {
            val code = TotpGenerator.generateCode(seedSha1, t)
            assertTrue("t=$t remaining=${code.remainingSeconds}", code.remainingSeconds in 1..30)
            assertTrue("t=$t progress=${code.progress}", code.progress >= 0f && code.progress <= 1f)
            t += 137L
        }
    }

    @Test
    fun `负数时间戳不会抛异常且落在合法区间`() {
        val code = TotpGenerator.generateCode(seedSha1, -1L)
        assertTrue(code.remainingSeconds in 1..30)
        assertTrue(code.progress >= 0f && code.progress <= 1f)
        assertTrue(code.code.matches(Regex("\\d{6}")))
    }

    // -------------------------------------------------------- otpauth 解析

    @Test
    fun `标准 otpauth URI 完整解析`() {
        val parsed = parseOrFail(
            "otpauth://totp/GitHub:alice%40example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub&algorithm=SHA256&digits=8&period=60"
        )
        assertEquals("GitHub", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
        assertEquals("JBSWY3DPEHPK3PXP", parsed.secret)
        assertEquals(TotpAlgorithm.SHA256, parsed.algorithm)
        assertEquals(8, parsed.digits)
        assertEquals(60, parsed.period)
    }

    @Test
    fun `未编码的冒号与 at 号同样能拆出 issuer`() {
        val parsed = parseOrFail(
            "otpauth://totp/Example:alice@example.com?secret=GEZDGNBVGY3TQOJQ&issuer=Example"
        )
        assertEquals("Example", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
    }

    @Test
    fun `URL 编码的空格与冒号被正确解码`() {
        val parsed = parseOrFail(
            "otpauth://totp/My%20Service%3Aalice%40example.com?secret=JBSWY3DPEHPK3PXP&issuer=My%20Service"
        )
        assertEquals("My Service", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
    }

    @Test
    fun `查询参数里的 issuer 优先于 label`() {
        val parsed = parseOrFail(
            "otpauth://totp/OldName:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=NewName"
        )
        assertEquals("NewName", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
    }

    @Test
    fun `无 issuer 参数时回退 label 的 issuer`() {
        val parsed = parseOrFail(
            "otpauth://totp/GitHub:alice@example.com?secret=JBSWY3DPEHPK3PXP"
        )
        assertEquals("GitHub", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
    }

    @Test
    fun `无 issuer 且 label 不含冒号时回退账号`() {
        val parsed = parseOrFail(
            "otpauth://totp/alice%40example.com?secret=JBSWY3DPEHPK3PXP"
        )
        assertEquals("alice@example.com", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
    }

    @Test
    fun `label 与 issuer 都为空时回退 2FA`() {
        val parsed = parseOrFail("otpauth://totp/?secret=JBSWY3DPEHPK3PXP")
        assertEquals("2FA", parsed.issuer)
        assertEquals("", parsed.account)
    }

    @Test
    fun `scheme 与 host 大小写不敏感`() {
        val parsed = parseOrFail(
            "OTPAUTH://TOTP/GitHub:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub"
        )
        assertEquals("GitHub", parsed.issuer)
    }

    @Test
    fun `算法名宽容解析`() {
        val cases = mapOf(
            "sha1" to TotpAlgorithm.SHA1,
            "SHA-1" to TotpAlgorithm.SHA1,
            "sha256" to TotpAlgorithm.SHA256,
            "SHA-256" to TotpAlgorithm.SHA256,
            "HmacSHA256" to TotpAlgorithm.SHA256,
            "sha512" to TotpAlgorithm.SHA512,
            "SHA-512" to TotpAlgorithm.SHA512,
            "md5" to TotpAlgorithm.SHA1,
            "" to TotpAlgorithm.SHA1
        )
        for ((raw, expected) in cases) {
            assertEquals("raw=$raw", expected, TotpAlgorithm.from(raw))
        }
    }

    @Test
    fun `digit 与 period 的非法值回退默认`() {
        val wrongDigits = parseOrFail("otpauth://totp/a?secret=JBSWY3DPEHPK3PXP&digits=7")
        assertEquals(6, wrongDigits.digits)

        val badDigits = parseOrFail("otpauth://totp/a?secret=JBSWY3DPEHPK3PXP&digits=abc")
        assertEquals(6, badDigits.digits)

        val badPeriod = parseOrFail("otpauth://totp/a?secret=JBSWY3DPEHPK3PXP&period=0")
        assertEquals(30, badPeriod.period)

        val negativePeriod = parseOrFail("otpauth://totp/a?secret=JBSWY3DPEHPK3PXP&period=-30")
        assertEquals(30, negativePeriod.period)

        val defaults = parseOrFail("otpauth://totp/a?secret=JBSWY3DPEHPK3PXP")
        assertEquals(6, defaults.digits)
        assertEquals(30, defaults.period)
        assertEquals(TotpAlgorithm.SHA1, defaults.algorithm)
    }

    @Test
    fun `secret 里的空格横杠与填充被规范化`() {
        val parsed = parseOrFail("otpauth://totp/a?secret=JBSW%20Y3DP-EHPK%203PXP====")
        assertEquals("JBSWY3DPEHPK3PXP", parsed.secret)
    }

    @Test
    fun `非 totp 的 URI 返回 null`() {
        assertNull(
            TotpGenerator.parseOtpAuthUri(
                "otpauth://hotp/GitHub:alice@example.com?secret=JBSWY3DPEHPK3PXP&counter=1"
            )
        )
        assertNull(TotpGenerator.parseOtpAuthUri("https://example.com/?secret=JBSWY3DPEHPK3PXP"))
        assertNull(TotpGenerator.parseOtpAuthUri("otpauth://"))
    }

    @Test
    fun `非法或缺失 secret 的 URI 返回 null`() {
        assertNull(TotpGenerator.parseOtpAuthUri("otpauth://totp/a?issuer=X"))
        assertNull(TotpGenerator.parseOtpAuthUri("otpauth://totp/a?secret="))
        assertNull(TotpGenerator.parseOtpAuthUri("otpauth://totp/a?secret=ABC0189"))
        assertNull(TotpGenerator.parseOtpAuthUri("otpauth://totp/a?secret=!!!!"))
    }

    @Test
    fun `语法错误的 URI 返回 null 而不是抛异常`() {
        assertNull(TotpGenerator.parseOtpAuthUri("not a uri %%%"))
        assertNull(TotpGenerator.parseOtpAuthUri("otpauth://totp/%E0%A4%A?secret=JBSWY3DPEHPK3PXP"))
        assertNull(TotpGenerator.parseOtpAuthUri(""))
    }

    // -------------------------------------------------------- otpauth 构造

    @Test
    fun `标准 ASCII 参数构造出 Key URI 并可无损往返`() {
        val uri = TotpGenerator.buildOtpAuthUri(
            issuer = "GitHub",
            account = "alice@example.com",
            secret = "JBSWY3DPEHPK3PXP"
        )
        assertEquals(
            "otpauth://totp/GitHub:alice%40example.com" +
                "?secret=JBSWY3DPEHPK3PXP&issuer=GitHub&algorithm=SHA1&digits=6&period=30",
            uri
        )

        val parsed = parseOrFail(uri)
        assertEquals("GitHub", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
        assertEquals("JBSWY3DPEHPK3PXP", parsed.secret)
        assertEquals(TotpAlgorithm.SHA1, parsed.algorithm)
        assertEquals(6L, parsed.digits.toLong())
        assertEquals(30L, parsed.period.toLong())
    }

    @Test
    fun `带空格的 issuer 编码为百分号 20 且 SHA256 八位六十秒无损往返`() {
        val uri = TotpGenerator.buildOtpAuthUri(
            issuer = " My Service ",
            account = "alice@example.com",
            secret = "JBSWY3DPEHPK3PXP",
            algorithm = TotpAlgorithm.SHA256,
            digits = 8,
            period = 60
        )

        assertTrue("空格必须编码为 %20：$uri", uri.contains("issuer=My%20Service"))
        assertFalse("RFC 3986 不允许表单语义的 +：$uri", uri.contains("My+Service"))
        assertTrue(
            "label 里的 issuer 也必须用 %20：$uri",
            uri.startsWith("otpauth://totp/My%20Service:alice%40example.com?")
        )

        val parsed = parseOrFail(uri)
        assertEquals("两侧空格必须被 trim", "My Service", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
        assertEquals(TotpAlgorithm.SHA256, parsed.algorithm)
        assertEquals(8L, parsed.digits.toLong())
        assertEquals(60L, parsed.period.toLong())
    }

    @Test
    fun `中文 issuer 与账号可无损往返`() {
        val issuer = "密盒测试"
        val account = "张三@例子.中国"
        val uri = TotpGenerator.buildOtpAuthUri(
            issuer = issuer,
            account = account,
            secret = "JBSWY3DPEHPK3PXP",
            algorithm = TotpAlgorithm.SHA512,
            digits = 8,
            period = 45
        )

        assertTrue("中文必须按 UTF-8 百分号编码：$uri", uri.contains("%E5%AF%86%E7%9B%92"))
        val parsed = parseOrFail(uri)
        assertEquals(issuer, parsed.issuer)
        assertEquals(account, parsed.account)
        assertEquals("JBSWY3DPEHPK3PXP", parsed.secret)
        assertEquals(TotpAlgorithm.SHA512, parsed.algorithm)
        assertEquals(8L, parsed.digits.toLong())
        assertEquals(45L, parsed.period.toLong())
    }

    @Test
    fun `空账号空 issuer 与两者皆空均可正常构造与解析`() {
        // 只有 issuer：label 只写 issuer，query 再带一次 issuer
        val issuerOnly = TotpGenerator.buildOtpAuthUri(
            issuer = "GitHub",
            account = "",
            secret = "JBSWY3DPEHPK3PXP"
        )
        assertTrue(issuerOnly.startsWith("otpauth://totp/GitHub?"))
        val parsedIssuerOnly = parseOrFail(issuerOnly)
        assertEquals("GitHub", parsedIssuerOnly.issuer)
        assertEquals("JBSWY3DPEHPK3PXP", parsedIssuerOnly.secret)

        // 只有账号：label 只写账号，query 不出现 issuer
        val accountOnly = TotpGenerator.buildOtpAuthUri(
            issuer = "",
            account = "alice@example.com",
            secret = "JBSWY3DPEHPK3PXP"
        )
        assertTrue(accountOnly.startsWith("otpauth://totp/alice%40example.com?"))
        assertFalse("issuer 为空时不应写入 query：$accountOnly", accountOnly.contains("issuer="))
        val parsedAccountOnly = parseOrFail(accountOnly)
        assertEquals("alice@example.com", parsedAccountOnly.account)
        assertEquals("alice@example.com", parsedAccountOnly.issuer)
        assertEquals("JBSWY3DPEHPK3PXP", parsedAccountOnly.secret)

        // 两者皆空：label 回退 2FA
        val fallback = TotpGenerator.buildOtpAuthUri(
            issuer = "",
            account = "",
            secret = "JBSWY3DPEHPK3PXP"
        )
        assertTrue(fallback.startsWith("otpauth://totp/2FA?"))
        assertEquals("2FA", parseOrFail(fallback).issuer)
    }

    @Test
    fun `构造时密钥被规范化且非法密钥抛异常`() {
        val uri = TotpGenerator.buildOtpAuthUri(
            issuer = "X",
            account = "a",
            secret = " jbsw-y3dp ehpk3pxp===="
        )
        assertTrue("小写/空白/横杠/填充必须被规范化：$uri", uri.contains("secret=JBSWY3DPEHPK3PXP&"))

        val badSecrets = listOf("", "   ", "---", "ABC0189", "!!!!", "G")
        for (bad in badSecrets) {
            assertThrows("非法 secret 应抛异常：'$bad'", IllegalArgumentException::class.java) {
                TotpGenerator.buildOtpAuthUri(issuer = "X", account = "a", secret = bad)
            }
        }
    }

    @Test
    fun `构造时位数与周期被夹到合法值`() {
        val uri = TotpGenerator.buildOtpAuthUri(
            issuer = "X",
            account = "a",
            secret = "JBSWY3DPEHPK3PXP",
            digits = 7,
            period = 0
        )
        assertTrue("非 8 的位数按 6 位、周期至少 1 秒：$uri", uri.endsWith("&digits=6&period=1"))

        val parsed = parseOrFail(uri)
        assertEquals(6L, parsed.digits.toLong())
        assertEquals(1L, parsed.period.toLong())
    }

    // -------------------------------------------------------------- helpers

    /** 解析并断言非空；失败时给出原始 URI，避免只看到一句 NPE。 */
    private fun parseOrFail(uri: String): ParsedOtpAuth =
        requireNotNull(TotpGenerator.parseOtpAuthUri(uri)) { "无法解析 otpauth URI: $uri" }

    /** 测试侧独立实现的 RFC 4648 Base32 编码，避免用被测解码器构造输入。 */
    private fun base32(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val out = StringBuilder()
        var buffer = 0
        var bits = 0
        for (byte in bytes) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                out.append(alphabet[(buffer shr bits) and 0x1f])
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        if (bits > 0) {
            out.append(alphabet[(buffer shl (5 - bits)) and 0x1f])
        }
        return out.toString()
    }
}
