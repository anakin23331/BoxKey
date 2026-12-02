package com.boxkey.vault.crypto

import com.boxkey.vault.data.db.AccountEntry
import java.security.MessageDigest
import kotlin.math.log2
import kotlin.math.roundToInt

/** 弱密码原因；[label] 直接用于 UI 文案。 */
enum class WeakReason(val label: String) {
    TOO_SHORT("长度不足 10 位"),
    REPETITIVE_OR_SIMPLE("规律过于简单"),
    LOW_ENTROPY("复杂度偏低")
}

/** 单条弱密码体检结果。 */
data class WeakAccountFinding(
    val entry: AccountEntry,
    val entropyBits: Double,
    val reason: WeakReason
)

/** 同一密码被多条账号复用；仅保留 SHA-256 指纹用于 UI 稳定 key，绝不暴露明文密码。 */
data class ReusedPasswordGroup(
    val fingerprint: String,
    val entries: List<AccountEntry>
)

/** 本地离线体检报告。 */
data class PasswordAuditReport(
    val totalActive: Int,
    val emptyAccounts: List<AccountEntry>,
    val weakAccounts: List<WeakAccountFinding>,
    val reusedGroups: List<ReusedPasswordGroup>,
    val healthScore: Int
) {
    val reusedAccountCount: Int get() = reusedGroups.sumOf { it.entries.size }
    val issueCount: Int get() = emptyAccounts.size + weakAccounts.size + reusedGroups.size
    val isHealthy: Boolean get() = issueCount == 0
}

/**
 * 纯 JDK、离线运行的密码安全体检引擎。
 *
 * 不做任何网络请求，也不依赖 Android：输入是已解密的 [AccountEntry] 列表，
 * 输出只含统计结果与密码指纹，可安全交给 UI 渲染。
 */
object PasswordAudit {

    const val MIN_SAFE_LENGTH = 10
    const val MIN_SAFE_ENTROPY_BITS = 55.0

    /** 常见极弱口令（小写归一化后比对）。 */
    private val COMMON_WEAK_PASSWORDS = setOf(
        "password",
        "123456",
        "12345678",
        "123456789",
        "1234567890",
        "qwerty",
        "qwertyuiop",
        "admin",
        "admin123",
        "111111",
        "000000",
        "abc123",
        "iloveyou",
        "letmein",
        "welcome",
        "passw0rd",
        "password123"
    )

    private const val HEX_DIGITS = "0123456789abcdef"

    /**
     * 估算密码熵值（bit）。
     *
     * 池大小沿用 [PasswordGenerator] 的字符类分桶思想：大写 26、小写 26、数字 10、
     * ASCII 可见符号 32、非 ASCII 64。重复字符过多时按唯一字符占比降权，
     * 避免 `"aaaaaaaaaaaa"` 这类密码获得虚高熵值。
     */
    fun estimateEntropyBits(password: String): Double {
        if (password.isEmpty()) return 0.0

        var hasUpper = false
        var hasLower = false
        var hasDigit = false
        var hasSymbol = false
        var hasNonAscii = false

        for (ch in password) {
            when {
                ch in 'A'..'Z' -> hasUpper = true
                ch in 'a'..'z' -> hasLower = true
                ch in '0'..'9' -> hasDigit = true
                ch.code > 127 -> hasNonAscii = true
                ch.code in 33..126 -> hasSymbol = true
            }
        }

        var pool = 0
        if (hasUpper) pool += 26
        if (hasLower) pool += 26
        if (hasDigit) pool += 10
        if (hasSymbol) pool += 32
        if (hasNonAscii) pool += 64
        if (pool <= 1) return 0.0

        val length = password.length
        val uniqueRatio = password.toSet().size.toDouble() / length
        val effectiveLength = if (uniqueRatio < 0.5) {
            length * (uniqueRatio * 2.0).coerceIn(0.25, 1.0)
        } else {
            length.toDouble()
        }
        return effectiveLength * log2(pool.toDouble())
    }

    /**
     * 是否为规律过于简单的密码：
     * 1. 长度 >= 4 且去重后字符数 <= 2（`"abababab"`、`"1111111111"`）；
     * 2. 命中常见极弱口令集合（忽略大小写）；
     * 3. 整串为步长恒为 +1 / -1 的等差字符序列（`"0123456789"`、`"9876543210"`）。
     */
    fun isSimpleOrRepetitive(password: String): Boolean {
        if (password.isEmpty()) return false
        if (password.lowercase() in COMMON_WEAK_PASSWORDS) return true
        if (password.length >= 4 && password.toSet().size <= 2) return true
        return isMonotonicStepRun(password)
    }

    /**
     * 体检入口：先排除回收站条目，再依次识别空密码、弱密码与密码复用。
     *
     * 健康分按账号扣分：空密码 1.0、弱密码 0.7、复用额外 0.6，单账号封顶 1.0；
     * 最终 `score = (1 - 总扣分 / 活跃账号数) * 100`，存在问题时不会显示满分 100。
     */
    fun analyze(entries: List<AccountEntry>): PasswordAuditReport {
        val active = entries.filter { it.deletedAt == null }
        val totalActive = active.size

        val emptyAccounts = ArrayList<AccountEntry>()
        val weakAccounts = ArrayList<WeakAccountFinding>()
        val emptyIndices = HashSet<Int>()
        val weakIndices = HashSet<Int>()

        active.forEachIndexed { index, entry ->
            val password = entry.password
            if (password.isBlank()) {
                emptyAccounts += entry
                emptyIndices += index
            } else {
                val entropy = estimateEntropyBits(password)
                val reason = when {
                    isSimpleOrRepetitive(password) -> WeakReason.REPETITIVE_OR_SIMPLE
                    password.length < MIN_SAFE_LENGTH -> WeakReason.TOO_SHORT
                    entropy < MIN_SAFE_ENTROPY_BITS -> WeakReason.LOW_ENTROPY
                    else -> null
                }
                if (reason != null) {
                    weakAccounts += WeakAccountFinding(entry, entropy, reason)
                    weakIndices += index
                }
            }
        }

        emptyAccounts.sortBy { it.title }
        weakAccounts.sortBy { it.entropyBits }

        // 按精确密码值分组；空/纯空白密码不参与复用统计，避免与「空密码」重复计数。
        val groupsByPassword = LinkedHashMap<String, MutableList<Int>>()
        active.forEachIndexed { index, entry ->
            if (entry.password.isNotBlank()) {
                groupsByPassword.getOrPut(entry.password) { mutableListOf() } += index
            }
        }

        val reusedIndices = HashSet<Int>()
        val reusedGroups = groupsByPassword.entries
            .filter { it.value.size >= 2 }
            .map { (password, indices) ->
                reusedIndices += indices
                ReusedPasswordGroup(
                    fingerprint = sha256Hex(password).take(16),
                    entries = indices.map { active[it] }.sortedBy { it.title }
                )
            }
            .sortedByDescending { it.entries.size }

        val penalty = DoubleArray(totalActive)
        for (index in emptyIndices) penalty[index] = 1.0
        for (index in weakIndices) penalty[index] += 0.7
        for (index in reusedIndices) penalty[index] += 0.6
        var totalPenalty = 0.0
        for (value in penalty) {
            totalPenalty += value.coerceAtMost(1.0)
        }

        val issueCount = emptyAccounts.size + weakAccounts.size + reusedGroups.size
        val rawScore = if (totalActive == 0) {
            100
        } else {
            val penaltyRatio = totalPenalty / totalActive
            ((1.0 - penaltyRatio) * 100.0).roundToInt().coerceIn(0, 100)
        }
        // 有任何问题就不该显示 100 分（小库单条问题四舍五入后可能回到 100）。
        val healthScore = if (issueCount > 0 && rawScore == 100) 99 else rawScore

        return PasswordAuditReport(
            totalActive = totalActive,
            emptyAccounts = emptyAccounts,
            weakAccounts = weakAccounts,
            reusedGroups = reusedGroups,
            healthScore = healthScore
        )
    }

    /** 整串是否为步长恒定的 ±1 等差序列；长度不足 3 时不做此判定。 */
    private fun isMonotonicStepRun(password: String): Boolean {
        if (password.length < 3) return false
        val firstStep = password[1].code - password[0].code
        if (firstStep != 1 && firstStep != -1) return false
        for (i in 2 until password.length) {
            if (password[i].code - password[i - 1].code != firstStep) return false
        }
        return true
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val v = byte.toInt() and 0xFF
            out.append(HEX_DIGITS[v ushr 4])
            out.append(HEX_DIGITS[v and 0x0F])
        }
        return out.toString()
    }
}
