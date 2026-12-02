package com.boxkey.vault.di

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 后台超时重锁判定的边界（ADR-002）。
 *
 * 「该不该锁」这条布尔式决定了用户切后台回来后是否要重新认证，也决定了自动填充服务
 * 在无 UI 时能不能继续用已解锁会话。所有边界（恰好到点、差 1 毫秒、时钟回拨、
 * 豁免、超时设为 0）都必须在单测里钉死，否则线上只能靠人肉等 30 秒复现。
 */
class RelockPolicyTest {

    private val timeoutSec = 30
    private val timeoutMs = timeoutSec * 1000L
    private val backgroundSince = 1_000_000L

    private fun shouldLock(
        timeoutSec: Int = this.timeoutSec,
        backgroundSinceElapsedMs: Long = backgroundSince,
        nowElapsedMs: Long = backgroundSince + timeoutMs,
        exempt: Boolean = false
    ) = RelockPolicy.shouldLock(timeoutSec, backgroundSinceElapsedMs, nowElapsedMs, exempt)

    @Test
    fun `恰好到达超时即重锁`() {
        assertTrue(shouldLock(nowElapsedMs = backgroundSince + timeoutMs))
    }

    @Test
    fun `差 1 毫秒到超时不重锁`() {
        assertFalse(shouldLock(nowElapsedMs = backgroundSince + timeoutMs - 1L))
    }

    @Test
    fun `超过超时 1 毫秒一定重锁`() {
        assertTrue(shouldLock(nowElapsedMs = backgroundSince + timeoutMs + 1L))
    }

    @Test
    fun `刚进后台不重锁`() {
        assertFalse(shouldLock(nowElapsedMs = backgroundSince))
        assertFalse(shouldLock(nowElapsedMs = backgroundSince + 1L))
    }

    @Test
    fun `超时设为 0 表示永不自动重锁`() {
        assertFalse(shouldLock(timeoutSec = 0, nowElapsedMs = backgroundSince + 86_400_000L))
    }

    @Test
    fun `超时为负同样按永不重锁处理`() {
        assertFalse(shouldLock(timeoutSec = -1, nowElapsedMs = backgroundSince + 86_400_000L))
        assertFalse(shouldLock(timeoutSec = Int.MIN_VALUE, nowElapsedMs = backgroundSince + 86_400_000L))
    }

    @Test
    fun `后台起点为 0 表示不在后台计时`() {
        assertFalse(shouldLock(backgroundSinceElapsedMs = 0L, nowElapsedMs = 86_400_000L))
        assertFalse(shouldLock(backgroundSinceElapsedMs = -1L, nowElapsedMs = 86_400_000L))
    }

    @Test
    fun `豁免期间即使超时也不重锁`() {
        assertFalse(shouldLock(exempt = true, nowElapsedMs = backgroundSince + timeoutMs))
        assertFalse(shouldLock(exempt = true, nowElapsedMs = backgroundSince + 10 * timeoutMs))
    }

    @Test
    fun `时钟回拨时不重锁`() {
        // now 早于后台起点：elapsed 为负，绝不能因为「负数也满足 <=」之类的写法误锁。
        assertFalse(shouldLock(nowElapsedMs = backgroundSince - 1L))
        assertFalse(shouldLock(nowElapsedMs = 0L))
    }

    @Test
    fun `超时设为 1 秒时边界仍然精确到毫秒`() {
        val since = 500_000L
        assertFalse(RelockPolicy.shouldLock(1, since, since + 999L, false))
        assertTrue(RelockPolicy.shouldLock(1, since, since + 1_000L, false))
    }

    @Test
    fun `极大的超时值不会溢出成负数`() {
        // Int.MAX_VALUE 秒 ≈ 2.1e12 毫秒，仍在 Long 范围内，必须判为未到点。
        assertFalse(shouldLock(timeoutSec = Int.MAX_VALUE, nowElapsedMs = backgroundSince + timeoutMs))
    }

    // ---- 豁免硬上限（S1D）：豁免最多续命 MAX_EXEMPTION_MS，超过必落锁 ----

    @Test
    fun `豁免在 10 分钟硬上限内继续生效`() {
        val exemptionStart = backgroundSince + 1_000L
        // 上限前 1 毫秒：豁免仍然有效，即使后台时长早已超过用户设置的 30 秒
        assertFalse(
            RelockPolicy.shouldLock(
                timeoutSec = timeoutSec,
                backgroundSinceElapsedMs = backgroundSince,
                nowElapsedMs = exemptionStart + RelockPolicy.MAX_EXEMPTION_MS - 1L,
                exempt = true,
                exemptionStartedElapsedMs = exemptionStart
            )
        )
        assertTrue(
            RelockPolicy.isExemptionEffective(
                exempt = true,
                exemptionStartedElapsedMs = exemptionStart,
                nowElapsedMs = exemptionStart + RelockPolicy.MAX_EXEMPTION_MS - 1L
            )
        )
    }

    @Test
    fun `豁免达到或超过 10 分钟硬上限后强制失效并重锁`() {
        val exemptionStart = backgroundSince
        // 恰好到达硬上限：边界取 `<`，因此 10 分钟整已失效
        assertTrue(
            RelockPolicy.shouldLock(
                timeoutSec = timeoutSec,
                backgroundSinceElapsedMs = backgroundSince,
                nowElapsedMs = exemptionStart + RelockPolicy.MAX_EXEMPTION_MS,
                exempt = true,
                exemptionStartedElapsedMs = exemptionStart
            )
        )
        // 更久（如 backupOperationActive 泄漏）：必须落锁，绝不能永久免锁
        assertTrue(
            RelockPolicy.shouldLock(
                timeoutSec = timeoutSec,
                backgroundSinceElapsedMs = backgroundSince,
                nowElapsedMs = exemptionStart + RelockPolicy.MAX_EXEMPTION_MS + 3_600_000L,
                exempt = true,
                exemptionStartedElapsedMs = exemptionStart
            )
        )
        // 自定义上限同样生效（单测可把上限缩小到 1 秒）
        assertFalse(
            RelockPolicy.isExemptionEffective(true, 10_000L, 11_000L, maxExemptionMs = 1_000L)
        )
        assertTrue(
            RelockPolicy.isExemptionEffective(true, 10_000L, 10_999L, maxExemptionMs = 1_000L)
        )
    }

    @Test
    fun `豁免起点为 0 时保持向后兼容仍然豁免`() {
        // 老调用方不传起点（默认 0）：按「刚开始豁免」处理，行为与旧版完全一致
        assertFalse(shouldLock(exempt = true, nowElapsedMs = backgroundSince + 10 * timeoutMs))
        assertTrue(RelockPolicy.isExemptionEffective(true, 0L, 86_400_000L))
        // 非豁免来源永远无效
        assertFalse(RelockPolicy.isExemptionEffective(false, 1_000L, 1_001L))
        assertFalse(RelockPolicy.isExemptionEffective(false, 0L, 0L))
    }

    @Test
    fun `超时设为 0 时豁免超时也不会重锁`() {
        val exemptionStart = backgroundSince
        assertFalse(
            RelockPolicy.shouldLock(
                timeoutSec = 0,
                backgroundSinceElapsedMs = backgroundSince,
                nowElapsedMs = exemptionStart + RelockPolicy.MAX_EXEMPTION_MS + 86_400_000L,
                exempt = true,
                exemptionStartedElapsedMs = exemptionStart
            )
        )
        // 即使豁已失效（exempt = false），「永不重锁」依然优先
        assertFalse(
            RelockPolicy.shouldLock(
                timeoutSec = 0,
                backgroundSinceElapsedMs = backgroundSince,
                nowElapsedMs = exemptionStart + RelockPolicy.MAX_EXEMPTION_MS + 86_400_000L,
                exempt = false,
                exemptionStartedElapsedMs = exemptionStart
            )
        )
    }
}
