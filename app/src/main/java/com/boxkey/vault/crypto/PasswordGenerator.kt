package com.boxkey.vault.crypto

import java.security.SecureRandom
import kotlin.math.log2

/**
 * 密码生成器偏好（PRD 3.5）。
 *
 * 纯数据类，不依赖 Android，方便设置页、生成器面板与 JVM 单测共享同一份契约。
 */
data class PasswordOptions(
    val length: Int = 16,
    val upper: Boolean = true,
    val lower: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    val excludeAmbiguous: Boolean = false
)

/**
 * 基于 [SecureRandom] 的密码生成引擎。
 *
 * 三条硬保证：
 * 1. 每个被勾选的字符集至少出现一次（长度不足时按打乱后的顺序取前 n 组）；
 * 2. 必选字符不会被固定在开头 —— 生成后整串做 Fisher-Yates 洗牌；
 * 3. 熵值按真实字符池计算，开启「排除易混淆字符」后同步下降。
 */
object PasswordGenerator {

    const val MIN_LENGTH = 8
    const val MAX_LENGTH = 64

    /** 易混淆字符：数字零、大写 O、数字一、小写 l、大写 I。 */
    const val AMBIGUOUS_CHARS = "0O1lI"

    const val UPPER_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    const val LOWER_CHARS = "abcdefghijklmnopqrstuvwxyz"
    const val DIGIT_CHARS = "0123456789"
    const val SYMBOL_CHARS = "!@#$%^&*()-_=+[]{};:,.<>?/~"

    /** 返回所有已勾选且过滤易混淆字符后仍非空的字符集。 */
    fun activeCharsets(options: PasswordOptions): List<String> {
        val sets = ArrayList<String>(4)
        if (options.upper) UPPER_CHARS.filtered(options.excludeAmbiguous).let { if (it.isNotEmpty()) sets += it }
        if (options.lower) LOWER_CHARS.filtered(options.excludeAmbiguous).let { if (it.isNotEmpty()) sets += it }
        if (options.digits) DIGIT_CHARS.filtered(options.excludeAmbiguous).let { if (it.isNotEmpty()) sets += it }
        if (options.symbols) SYMBOL_CHARS.filtered(options.excludeAmbiguous).let { if (it.isNotEmpty()) sets += it }
        return sets
    }

    /** 激活字符池大小（各字符集长度之和）。 */
    fun poolSize(options: PasswordOptions): Int = activeCharsets(options).sumOf { it.length }

    /**
     * 理论熵值（bit）：`length * log2(poolSize)`。
     *
     * 池子不足 2 个字符（或长度为 0）时无法提供有效强度，返回 0.0。
     */
    fun entropyBits(options: PasswordOptions): Double {
        if (options.length <= 0) return 0.0
        val pool = poolSize(options)
        if (pool <= 1) return 0.0
        return options.length * log2(pool.toDouble())
    }

    /**
     * 生成密码。
     *
     * 先为每个激活字符集各取 1 个字符做「必选位」，其余位置从合并字符池均匀抽取，
     * 最后对整串做 Fisher-Yates 洗牌，避免必选字符聚集在开头。
     */
    fun generate(options: PasswordOptions, random: SecureRandom = SecureRandom()): String {
        val sets = activeCharsets(options)
        if (sets.isEmpty()) return ""

        val n = options.length.coerceAtLeast(1)
        val pool = sets.joinToString(separator = "")
        val chars = CharArray(n)

        // 长度不足时为避免越界：打乱字符集顺序后只保留前 n 组，每组仍各出 1 个字符。
        val requiredSets = if (n >= sets.size) sets else sets.shuffledWith(random).take(n)
        for (i in requiredSets.indices) {
            val set = requiredSets[i]
            chars[i] = set[random.nextInt(set.length)]
        }
        for (i in requiredSets.size until n) {
            chars[i] = pool[random.nextInt(pool.length)]
        }

        // Fisher-Yates：必选字符随机散落到任意位置。
        for (i in chars.lastIndex downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return chars.concatToString()
    }

    private fun String.filtered(excludeAmbiguous: Boolean): String =
        if (excludeAmbiguous) filterNot { it in AMBIGUOUS_CHARS } else this

    /** 用传入的 [SecureRandom] 打乱字符集顺序，避免依赖默认随机源。 */
    private fun List<String>.shuffledWith(random: SecureRandom): List<String> {
        val list = toMutableList()
        for (i in list.lastIndex downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }
        return list
    }
}
