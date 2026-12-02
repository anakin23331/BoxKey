package com.boxkey.vault.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import kotlin.math.log2

/**
 * 密码生成引擎的纯 JVM 测试（无 Robolectric、无设备）。
 *
 * 覆盖四个最关键的承诺：
 * 1. 每个被勾选的字符集至少出现一次，长度与配置严格一致；
 * 2. 未勾选的字符集绝不泄入结果；
 * 3. 排除易混淆字符后 0/O/1/l/I 永不出现，且熵值按真实池子缩水；
 * 4. Fisher-Yates 洗牌生效，必选字符不会固定在开头。
 */
class PasswordGeneratorTest {

    private val random = SecureRandom()

    // ------------------------------------------------ 1. 四类全开：保证与长度

    @Test
    fun `四类全开时每个字符集至少一次且长度精确`() {
        val base = PasswordOptions()
        for (length in listOf(8, 16, 32, 64)) {
            val options = base.copy(length = length)
            val sets = PasswordGenerator.activeCharsets(options)
            assertEquals("四类全开应有 4 个字符集", 4, sets.size)
            repeat(200) { round ->
                val pwd = PasswordGenerator.generate(options, random)
                val hint = "length=$length round=$round pwd=$pwd"
                assertEquals(hint, length, pwd.length)
                assertEachSetPresent(pwd, sets, hint)
                assertTrue("$hint 缺少大写", pwd.any { it in 'A'..'Z' })
                assertTrue("$hint 缺少小写", pwd.any { it in 'a'..'z' })
                assertTrue("$hint 缺少数字", pwd.any { it in '0'..'9' })
                assertTrue("$hint 缺少符号", pwd.any { it in PasswordGenerator.SYMBOL_CHARS })
            }
        }
    }

    // ------------------------------------------- 2. 任意子集：只出现激活字符

    @Test
    fun `任意子集只包含激活字符且每个激活集至少命中一次`() {
        val cases = listOf(
            "大写+数字" to PasswordOptions(lower = false, symbols = false),
            "仅小写" to PasswordOptions(upper = false, digits = false, symbols = false),
            "仅符号" to PasswordOptions(upper = false, lower = false, digits = false),
            "大写+小写+数字" to PasswordOptions(symbols = false)
        )
        for ((name, options) in cases) {
            val sets = PasswordGenerator.activeCharsets(options)
            val allowed = sets.joinToString(separator = "")
            val expectedCount = listOf(options.upper, options.lower, options.digits, options.symbols)
                .count { it }
            assertEquals("$name 字符集数量", expectedCount, sets.size)
            repeat(200) { round ->
                val pwd = PasswordGenerator.generate(options, random)
                val hint = "$name round=$round pwd=$pwd"
                assertEquals(hint, options.length, pwd.length)
                assertTrue("$hint 出现未激活字符", pwd.all { it in allowed })
                assertEachSetPresent(pwd, sets, hint)
            }
        }
    }

    // ------------------------------------------ 3. 排除易混淆字符：绝不出现

    @Test
    fun `排除易混淆字符后 500 次生成均不出现 0O1lI`() {
        val options = PasswordOptions(length = 64, excludeAmbiguous = true)
        val sets = PasswordGenerator.activeCharsets(options)
        assertEquals("排除后仍应有 4 个字符集", 4, sets.size)
        repeat(500) { round ->
            val pwd = PasswordGenerator.generate(options, random)
            val hint = "round=$round pwd=$pwd"
            assertEquals(hint, 64, pwd.length)
            for (ch in PasswordGenerator.AMBIGUOUS_CHARS) {
                assertFalse("$hint 不应出现易混淆字符 '$ch'", pwd.contains(ch))
            }
            assertEachSetPresent(pwd, sets, hint)
        }
    }

    // -------------------------------------------------- 4. 池大小与熵值精确

    @Test
    fun `poolSize 与 entropyBits 精确反映排除易混淆字符后的池子`() {
        val plain = PasswordOptions(length = 16)
        val excluded = plain.copy(excludeAmbiguous = true)

        // 基础池：26 + 26 + 10 + 27 = 89；排除后：24 + 25 + 8 + 27 = 84，正好少 5。
        assertEquals(27, PasswordGenerator.SYMBOL_CHARS.length)
        assertEquals(89, PasswordGenerator.poolSize(plain))
        assertEquals(84, PasswordGenerator.poolSize(excluded))
        assertEquals(5, PasswordGenerator.poolSize(plain) - PasswordGenerator.poolSize(excluded))

        // 各集合自身长度按需缩减
        val sets = PasswordGenerator.activeCharsets(excluded)
        assertEquals("大写排除 I/O 后应为 24", 24, sets[0].length)
        assertEquals("小写排除 l 后应为 25", 25, sets[1].length)
        assertEquals("数字排除 0/1 后应为 8", 8, sets[2].length)

        val plainEntropy = PasswordGenerator.entropyBits(plain)
        val excludedEntropy = PasswordGenerator.entropyBits(excluded)

        assertEquals(16 * log2(89.0), plainEntropy, 1e-9)
        assertEquals(16 * log2(84.0), excludedEntropy, 1e-9)
        assertTrue("排除后熵值必须下降", excludedEntropy < plainEntropy)
        assertEquals(16 * log2(89.0) - 16 * log2(84.0), plainEntropy - excludedEntropy, 1e-9)

        // 长度缩放与池子无关：32 位熵值恒为 16 位的两倍
        assertEquals(2 * excludedEntropy, PasswordGenerator.entropyBits(excluded.copy(length = 32)), 1e-9)
    }

    // ------------------------------------------------------- 5. 全部取消勾选

    @Test
    fun `全部取消勾选时返回空串且池与熵为零`() {
        val none = PasswordOptions(upper = false, lower = false, digits = false, symbols = false)
        assertEquals("", PasswordGenerator.generate(none, random))
        assertTrue(PasswordGenerator.activeCharsets(none).isEmpty())
        assertEquals(0, PasswordGenerator.poolSize(none))
        assertEquals(0.0, PasswordGenerator.entropyBits(none), 0.0)

        // 长度为 0 或负数时熵也必须是 0，生成仍不崩（至少 1 位）
        assertEquals(0.0, PasswordGenerator.entropyBits(PasswordOptions(length = 0)), 0.0)
        assertEquals(0.0, PasswordGenerator.entropyBits(PasswordOptions(length = -5)), 0.0)
        assertEquals(1, PasswordGenerator.generate(PasswordOptions(length = 0), random).length)
    }

    // ------------------------------------------- 6. Fisher-Yates：首字符不定

    @Test
    fun `洗牌后首字符不总是大写`() {
        val options = PasswordOptions(length = 32)
        val firstChars = buildString {
            repeat(100) { append(PasswordGenerator.generate(options, random).first()) }
        }
        assertFalse("100 次生成的首字符全是大写，说明必选字符被固定在位置 0", firstChars.all { it in 'A'..'Z' })
        // 首字符应能从多个字符类型中出现，进一步确认洗牌不是局部生效
        assertTrue("首字符应出现非大写类型", firstChars.any { it !in 'A'..'Z' })
    }

    // -------------------------------------------------------------- helpers

    /** 断言 [pwd] 对每个字符集至少命中 1 个字符。 */
    private fun assertEachSetPresent(pwd: String, sets: List<String>, hint: String) {
        for (set in sets) {
            assertTrue("$hint 缺少字符集 $set 中的字符", pwd.any { it in set })
        }
    }
}
