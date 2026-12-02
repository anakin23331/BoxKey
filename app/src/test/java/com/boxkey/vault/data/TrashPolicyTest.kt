package com.boxkey.vault.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回收站 30 天保留策略的边界判定（v9）。
 *
 * 「什么时候算过期」「还剩几天」直接决定自动彻底删除会不会误删刚删的东西，
 * 因此把时间边界全部锁死在这里，避免以后调参时改坏。
 */
class TrashPolicyTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000
    private val hour = 60L * 60 * 1000

    @Test
    fun `保留期常量就是 30 天`() {
        assertEquals(30, TrashPolicy.RETENTION_DAYS)
        assertEquals(day, TrashPolicy.DAY_MS)
        assertEquals(30 * day, TrashPolicy.RETENTION_MS)
    }

    @Test
    fun `刚删除的条目未过期且剩余 30 天`() {
        assertFalse(TrashPolicy.isExpired(now, now))
        assertEquals(30, TrashPolicy.remainingDays(now, now))
    }

    @Test
    fun `删除 1 秒后仍未过期且剩余 30 天`() {
        val deletedAt = now - 1_000L
        assertFalse(TrashPolicy.isExpired(deletedAt, now))
        assertEquals(30, TrashPolicy.remainingDays(deletedAt, now))
    }

    @Test
    fun `删除满 1 天剩余 29 天`() {
        val deletedAt = now - day
        assertFalse(TrashPolicy.isExpired(deletedAt, now))
        assertEquals(29, TrashPolicy.remainingDays(deletedAt, now))
    }

    @Test
    fun `删除 29 天零 1 小时剩余 1 天`() {
        val deletedAt = now - (29 * day + hour)
        assertFalse(TrashPolicy.isExpired(deletedAt, now))
        assertEquals(1, TrashPolicy.remainingDays(deletedAt, now))
    }

    @Test
    fun `差 1 毫秒满 30 天时仍未过期且剩余 1 天`() {
        val deletedAt = now - TrashPolicy.RETENTION_MS + 1L
        assertFalse(TrashPolicy.isExpired(deletedAt, now))
        assertEquals(1, TrashPolicy.remainingDays(deletedAt, now))
    }

    @Test
    fun `刚好满 30 天即过期且剩余 0 天`() {
        val deletedAt = now - TrashPolicy.RETENTION_MS
        assertTrue(TrashPolicy.isExpired(deletedAt, now))
        assertEquals(0, TrashPolicy.remainingDays(deletedAt, now))
    }

    @Test
    fun `超过 30 天的 31 天前也算过期`() {
        val deletedAt = now - 31 * day
        assertTrue(TrashPolicy.isExpired(deletedAt, now))
        assertEquals(0, TrashPolicy.remainingDays(deletedAt, now))
    }

    @Test
    fun `超过 30 天的 100 天前也算过期`() {
        val deletedAt = now - 100 * day
        assertTrue(TrashPolicy.isExpired(deletedAt, now))
        assertEquals(0, TrashPolicy.remainingDays(deletedAt, now))
    }

    @Test
    fun `时钟回拨时判为未过期且剩余天数夹到 30 天上限`() {
        val deletedAt = now + day // 删除时间在未来 = 系统时钟被回拨
        assertFalse(TrashPolicy.isExpired(deletedAt, now))
        assertEquals(30, TrashPolicy.remainingDays(deletedAt, now))
    }

    @Test
    fun `过期截止时间就是当前时间往前 30 天`() {
        assertEquals(now - 30 * day, TrashPolicy.expireCutoff(now))
        // 截止时刻本身已过期（<= 判定），再晚 1 毫秒还没过期
        assertTrue(TrashPolicy.isExpired(TrashPolicy.expireCutoff(now), now))
        assertFalse(TrashPolicy.isExpired(TrashPolicy.expireCutoff(now) + 1L, now))
    }
}
