package com.boxkey.vault.crypto

import com.boxkey.vault.data.db.AccountEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import kotlin.math.log2

/**
 * 本地离线密码体检的纯 JVM 测试（无 Robolectric、无设备）。
 *
 * 覆盖：空库满分、回收站过滤、空密码、短密码 / 低熵 / 序列 / 重复 / 字典弱口令、
 * 16 位四类强密码、复用分组与 SHA-256 指纹、混合场景健康分。
 */
class PasswordAuditTest {

    /** 16 位、四类字符齐全、16 个字符全不重复。 */
    private val strongPassword = "Aa1!Bb2@Cc3#Dd4$"

    // ------------------------------------------------------------ 1. 空库

    @Test
    fun `空库返回 100 分且健康`() {
        val report = PasswordAudit.analyze(emptyList())

        assertEquals(0, report.totalActive)
        assertTrue(report.emptyAccounts.isEmpty())
        assertTrue(report.weakAccounts.isEmpty())
        assertTrue(report.reusedGroups.isEmpty())
        assertEquals(0, report.reusedAccountCount)
        assertEquals(0, report.issueCount)
        assertEquals(100, report.healthScore)
        assertTrue(report.isHealthy)
    }

    // -------------------------------------------------------- 2. 回收站过滤

    @Test
    fun `回收站条目不参与体检`() {
        val report = PasswordAudit.analyze(
            listOf(
                entry("活跃账号", strongPassword),
                entry("回收站-空", "", deletedAt = 1L),
                entry("回收站-弱", "123456", deletedAt = 2L),
                entry("回收站-复用", strongPassword, deletedAt = 3L)
            )
        )

        assertEquals("只有活跃账号参与统计", 1, report.totalActive)
        assertTrue(report.emptyAccounts.isEmpty())
        assertTrue(report.weakAccounts.isEmpty())
        assertTrue(report.reusedGroups.isEmpty())
        assertEquals(100, report.healthScore)
        assertTrue(report.isHealthy)

        val onlyDeleted = PasswordAudit.analyze(listOf(entry("已删除", "123456", deletedAt = 9L)))
        assertEquals(0, onlyDeleted.totalActive)
        assertEquals(100, onlyDeleted.healthScore)
        assertTrue(onlyDeleted.isHealthy)
    }

    // ------------------------------------------------------------ 3. 空密码

    @Test
    fun `空密码与纯空白密码被检出并按标题升序`() {
        val report = PasswordAudit.analyze(
            listOf(
                entry("b-空", ""),
                entry("c-正常", strongPassword),
                entry("a-空白", "   ")
            )
        )

        assertEquals(3, report.totalActive)
        assertEquals(listOf("a-空白", "b-空"), report.emptyAccounts.map { it.title })
        assertTrue("空密码不应再被算作弱密码", report.weakAccounts.isEmpty())
        assertTrue("空密码不参与复用分组", report.reusedGroups.isEmpty())
        assertEquals(2, report.issueCount)
        // 2 条空密码各扣 1.0，共 2/3 = 0.6667 → 33.33 → 33。
        assertEquals(33, report.healthScore)
        assertFalse(report.isHealthy)
    }

    // -------------------------------------------------------------- 4. 熵值

    @Test
    fun `熵值按实际字符类池计算并对重复字符降权`() {
        assertEquals(0.0, PasswordAudit.estimateEntropyBits(""), 0.0)
        // 无任何有效字符类（控制字符不计入池子）。
        assertEquals(0.0, PasswordAudit.estimateEntropyBits("\t\n"), 0.0)

        // 仅小写：26。
        assertEquals(4 * log2(26.0), PasswordAudit.estimateEntropyBits("abcd"), 1e-9)
        // 大写 + 数字：26 + 10。
        assertEquals(4 * log2(36.0), PasswordAudit.estimateEntropyBits("A1B2"), 1e-9)
        // 四类齐全：26 + 26 + 10 + 32 = 94。
        assertEquals(5 * log2(94.0), PasswordAudit.estimateEntropyBits("Aa1!b"), 1e-9)
        // 非 ASCII 额外 +64：26 + 26 + 10 + 32 + 64 = 158。
        assertEquals(6 * log2(158.0), PasswordAudit.estimateEntropyBits("密码Ab1!"), 1e-9)

        // uniqueRatio 恰为 0.5 时不降权。
        assertEquals(4 * log2(26.0), PasswordAudit.estimateEntropyBits("aabb"), 1e-9)

        // 12 位全相同：uniqueRatio = 1/12，降到下限 0.25。
        val repeated = PasswordAudit.estimateEntropyBits("aaaaaaaaaaaa")
        assertEquals(12 * 0.25 * log2(26.0), repeated, 1e-9)
        assertTrue("重复字符必须把熵压到安全线以下", repeated < PasswordAudit.MIN_SAFE_ENTROPY_BITS)
    }

    // ------------------------------------------------------ 5. 规律 / 弱口令

    @Test
    fun `规律密码与常见弱口令全部命中`() {
        val commonWeak = listOf(
            "password", "123456", "12345678", "123456789", "1234567890",
            "qwerty", "qwertyuiop", "admin", "admin123", "111111", "000000",
            "abc123", "iloveyou", "letmein", "welcome", "passw0rd", "password123"
        )
        for (pwd in commonWeak) {
            assertTrue("常见弱口令应命中: $pwd", PasswordAudit.isSimpleOrRepetitive(pwd))
        }

        assertTrue("去重字符 <= 2", PasswordAudit.isSimpleOrRepetitive("abababab"))
        assertTrue("去重字符 <= 2", PasswordAudit.isSimpleOrRepetitive("1111111111"))
        assertTrue("大小写归一化", PasswordAudit.isSimpleOrRepetitive("PASSWORD"))
        assertTrue("递增等差序列", PasswordAudit.isSimpleOrRepetitive("0123456789"))
        assertTrue("递增字母序列", PasswordAudit.isSimpleOrRepetitive("abcdefghij"))
        assertTrue("递减等差序列", PasswordAudit.isSimpleOrRepetitive("9876543210"))

        assertFalse(PasswordAudit.isSimpleOrRepetitive(""))
        assertFalse("四类强密码不应被误判", PasswordAudit.isSimpleOrRepetitive(strongPassword))
    }

    // -------------------------------------------------------- 6. 分类与排序

    @Test
    fun `弱密码按原因分类并按熵值升序排序`() {
        val report = PasswordAudit.analyze(
            listOf(
                entry("弱-序列", "abcdefghij"),
                entry("弱-重复", "aaaaaaaaaaaa"),
                entry("弱-短", "Ab1!x"),
                entry("弱-数字", "382915740261"),
                entry("弱-字典", "qwertyuiop")
            )
        )

        assertEquals(5, report.weakAccounts.size)
        val reasons = report.weakAccounts.associate { it.entry.title to it.reason }
        assertEquals(WeakReason.REPETITIVE_OR_SIMPLE, reasons["弱-序列"])
        assertEquals(WeakReason.REPETITIVE_OR_SIMPLE, reasons["弱-重复"])
        assertEquals(WeakReason.TOO_SHORT, reasons["弱-短"])
        assertEquals(WeakReason.LOW_ENTROPY, reasons["弱-数字"])
        assertEquals(WeakReason.REPETITIVE_OR_SIMPLE, reasons["弱-字典"])

        assertEquals("最弱（重复字符）应排最前", "弱-重复", report.weakAccounts.first().entry.title)
        for (i in 0 until report.weakAccounts.lastIndex) {
            assertTrue(
                "弱密码必须按熵值升序：${report.weakAccounts[i].entropyBits} > " +
                    "${report.weakAccounts[i + 1].entropyBits}",
                report.weakAccounts[i].entropyBits <= report.weakAccounts[i + 1].entropyBits
            )
        }
        assertEquals(5, report.issueCount)
        // 5 条全弱：5 * 0.7 / 5 = 0.7 → 30。
        assertEquals(30, report.healthScore)
    }

    // -------------------------------------------------------- 7. 强密码通过

    @Test
    fun `16 位四类强密码通过体检`() {
        assertEquals(16, strongPassword.length)
        assertTrue(
            "四类强密码熵值应高于安全线",
            PasswordAudit.estimateEntropyBits(strongPassword) >= PasswordAudit.MIN_SAFE_ENTROPY_BITS
        )
        assertFalse(PasswordAudit.isSimpleOrRepetitive(strongPassword))

        val report = PasswordAudit.analyze(listOf(entry("强密码", strongPassword)))

        assertEquals(1, report.totalActive)
        assertTrue(report.emptyAccounts.isEmpty())
        assertTrue(report.weakAccounts.isEmpty())
        assertTrue(report.reusedGroups.isEmpty())
        assertEquals(0, report.issueCount)
        assertEquals(100, report.healthScore)
        assertTrue(report.isHealthy)
    }

    // ------------------------------------------------------ 8. 复用与指纹

    @Test
    fun `重复密码分组与 SHA-256 指纹不泄露明文`() {
        val otherReused = "Zz9!Yy8@Xx7#"
        val entries = listOf(
            entry("Charlie", strongPassword),
            entry("Alpha", strongPassword),
            entry("Bravo", strongPassword),
            entry("Delta", otherReused),
            entry("Echo", otherReused),
            entry("Foxtrot", "Qq1!Ww2@Ee3#")
        )

        val report = PasswordAudit.analyze(entries)

        assertEquals(2, report.reusedGroups.size)
        assertEquals(5, report.reusedAccountCount)
        assertEquals("重复组按组计数，不按账号计数", 2, report.issueCount)
        assertTrue("复用密码本身很强，不应进弱密码列表", report.weakAccounts.isEmpty())

        val big = report.reusedGroups[0]
        assertEquals(3, big.entries.size)
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), big.entries.map { it.title })
        assertEquals(2, report.reusedGroups[1].entries.size)
        assertEquals(listOf("Delta", "Echo"), report.reusedGroups[1].entries.map { it.title })

        val expectedFingerprint = sha256Hex(strongPassword).take(16)
        assertEquals(expectedFingerprint, big.fingerprint)
        assertEquals("指纹固定 16 位十六进制", 16, big.fingerprint.length)
        assertTrue(big.fingerprint.matches(Regex("[0-9a-f]{16}")))
        assertNotEquals("不同密码指纹必须不同", big.fingerprint, report.reusedGroups[1].fingerprint)
        assertFalse("指纹不能包含明文", big.fingerprint.contains(strongPassword))
        assertFalse("指纹不能包含明文片段", big.fingerprint.contains("Aa1!"))
        assertEquals(
            "指纹应稳定可复现",
            big.fingerprint,
            PasswordAudit.analyze(entries).reusedGroups[0].fingerprint
        )

        // 5 条复用账号各 0.6，共 3.0 / 6 = 0.5 → 50。
        assertEquals(50, report.healthScore)
    }

    // ------------------------------------------------------ 9. 混合场景

    @Test
    fun `混合场景健康分处于合理区间且符合扣分公式`() {
        val entries = listOf(
            entry("空账号", ""),
            entry("短-1", "Ab1!x"),
            entry("短-2", "Cd2@y"),
            entry("复用-1", strongPassword),
            entry("复用-2", strongPassword),
            entry("强-1", "Zz9!Yy8@Xx7#"),
            entry("强-2", "Qq1!Ww2@Ee3#"),
            entry("强-3", "Rr4\$Tt5%Uu6^"),
            entry("强-4", "Vv7&Ww8*Xx9("),
            entry("强-5", "Yy0)Zz1-Gg2_")
        )

        val report = PasswordAudit.analyze(entries)

        assertEquals(10, report.totalActive)
        assertEquals(1, report.emptyAccounts.size)
        assertEquals(2, report.weakAccounts.size)
        assertEquals(1, report.reusedGroups.size)
        assertEquals(2, report.reusedAccountCount)
        assertEquals(4, report.issueCount)
        assertFalse(report.isHealthy)

        // 扣分：空 1.0 + 弱 2*0.7 + 复用 2*0.6 = 3.6 / 10 → 64。
        assertTrue(
            "混合场景健康分应在合理区间，实际 ${report.healthScore}",
            report.healthScore in 50..80
        )
        assertEquals(64, report.healthScore)
    }

    // -------------------------------------------- 10. 有问题的库不显示满分

    @Test
    fun `存在问题时四舍五入的满分被压到 99`() {
        val entries = ArrayList<AccountEntry>(1000)
        entries += entry("唯一空账号", "")
        repeat(999) { index ->
            val suffix = index.toString().padStart(2, '0')
            entries += entry("强-$index", "Aa1!Bb2@Cc3#Dd$suffix")
        }

        val report = PasswordAudit.analyze(entries)

        assertEquals(1000, report.totalActive)
        assertEquals(1, report.issueCount)
        assertEquals("即使 99.9 四舍五入到 100，有问题也只能是 99", 99, report.healthScore)
    }

    // -------------------------------------------------------------- helpers

    private fun entry(title: String, password: String, deletedAt: Long? = null): AccountEntry =
        AccountEntry(
            title = title,
            username = "user-$title",
            password = password,
            deletedAt = deletedAt
        )

    private fun sha256Hex(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        return buildString(bytes.size * 2) {
            for (byte in bytes) {
                val v = byte.toInt() and 0xFF
                append(hex[v ushr 4])
                append(hex[v and 0x0F])
            }
        }
    }
}
