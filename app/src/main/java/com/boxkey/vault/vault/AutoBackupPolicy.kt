package com.boxkey.vault.vault

/**
 * 自动备份的到期判定（ADR-008）。纯函数、零 Android/Room 依赖 —— 7 天周期这件事
 * 由 JVM 单测直接锁死（`AutoBackupPolicyTest`）。
 *
 * 周期固定 7 天（需求给定）。基准是**上一次本地备份成功的时间**：
 * - 从未成功过 → 到期（启用后下一次主密码解锁即执行）
 * - 距上次成功 ≥ 7 天 → 到期
 * - 时钟被回拨（now < lastSuccessAt）→ 判为未到期，避免时间异常导致每轮解锁都备份
 *
 * 这里只管「该不该做」，不管「现在能不能做」：真正的执行前提是本次会话刚用主密码解锁过
 * ——自动备份必须现场拿到 PBKDF2 派生的 KEK（理由见 ADR-008）。
 */
object AutoBackupPolicy {

    const val PERIOD_DAYS = 7
    const val PERIOD_MS: Long = PERIOD_DAYS * 24L * 60L * 60L * 1000L

    fun isDue(lastSuccessAt: Long?, now: Long): Boolean {
        if (lastSuccessAt == null || lastSuccessAt <= 0L) return true
        if (now < lastSuccessAt) return false
        return now - lastSuccessAt >= PERIOD_MS
    }

    /** 下次到期时刻；从未成功过返回 null（表示立即到期）。 */
    fun nextDueAt(lastSuccessAt: Long?): Long? =
        lastSuccessAt?.takeIf { it > 0L }?.let { it + PERIOD_MS }

    /** 距到期剩余毫秒（负数=已过期）；从未成功过返回 null。 */
    fun remainingMs(lastSuccessAt: Long?, now: Long): Long? =
        nextDueAt(lastSuccessAt)?.let { it - now }

    /** 设置页状态行文案。 */
    fun describe(lastSuccessAt: Long?, now: Long): String {
        if (isDue(lastSuccessAt, now)) return "已到期"
        val rem = remainingMs(lastSuccessAt, now) ?: return "已到期"
        val dayMs = 24L * 60 * 60 * 1000
        val days = rem / dayMs
        val hours = (rem % dayMs) / (60 * 60 * 1000)
        return if (days > 0) "约 ${days} 天 ${hours} 小时后到期" else "约 ${hours} 小时后到期"
    }
}
