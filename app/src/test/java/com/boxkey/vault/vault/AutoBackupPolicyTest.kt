package com.boxkey.vault.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 7 天自动备份周期的判定（ADR-008）。
 * 需求要求「按 7 天周期自动执行备份」——周期边界由本测试锁死，避免以后调参时改坏。
 */
class AutoBackupPolicyTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun `从未备份过就是到期`() {
        assertTrue(AutoBackupPolicy.isDue(null, now))
        assertTrue(AutoBackupPolicy.isDue(0L, now))
    }

    @Test
    fun `距上次成功刚好 7 天即到期`() {
        assertTrue(AutoBackupPolicy.isDue(now - 7 * day, now))
    }

    @Test
    fun `差 1 毫秒不到 7 天不到期`() {
        assertFalse(AutoBackupPolicy.isDue(now - 7 * day + 1, now))
    }

    @Test
    fun `6 天 23 小时不到期`() {
        assertFalse(AutoBackupPolicy.isDue(now - 6 * day - 23 * 60 * 60 * 1000L, now))
    }

    @Test
    fun `超过 7 天到期`() {
        assertTrue(AutoBackupPolicy.isDue(now - 8 * day, now))
    }

    @Test
    fun `时钟回拨时判为未到期而不是每轮都备份`() {
        assertFalse(AutoBackupPolicy.isDue(now + day, now))
    }

    @Test
    fun `下次到期时刻与剩余时间`() {
        val last = now - 2 * day
        assertEquals(last + 7 * day, AutoBackupPolicy.nextDueAt(last))
        assertEquals(5 * day, AutoBackupPolicy.remainingMs(last, now))
        assertNull(AutoBackupPolicy.nextDueAt(null))
        assertNull(AutoBackupPolicy.remainingMs(null, now))
    }

    @Test
    fun `状态文案`() {
        assertEquals("已到期", AutoBackupPolicy.describe(null, now))
        assertEquals("已到期", AutoBackupPolicy.describe(now - 7 * day, now))
        assertTrue(AutoBackupPolicy.describe(now - 2 * day, now).contains("5 天"))
        assertTrue(AutoBackupPolicy.describe(now - 6 * day - 22 * 60 * 60 * 1000L, now).contains("小时"))
    }

    @Test
    fun `周期常量就是 7 天`() {
        assertEquals(7, AutoBackupPolicy.PERIOD_DAYS)
        assertEquals(7 * day, AutoBackupPolicy.PERIOD_MS)
    }
}
