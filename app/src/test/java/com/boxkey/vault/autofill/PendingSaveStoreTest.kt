package com.boxkey.vault.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 进程内待保存草稿容器的一次性语义与容量/TTL 行为。
 *
 * 这里每一条断言都对应一个安全属性：消费必须只成功一次（防重放）、过期必须失效
 * （防长时间滞留）、超容量必须淘汰最旧（防无限堆积），重锁必须清空（防锁屏后残留明文）。
 */
class PendingSaveStoreTest {

    /** 假时钟：所有用例显式推进，避免依赖真实墙上时钟导致偶发失败。 */
    private var now = 1_700_000_000_000L

    private fun draft(username: String = "alice", password: String = "S3cret!") = PendingSaveDraft(
        username = username,
        password = password,
        webDomain = "example.com",
        webScheme = "https",
        appPackage = null,
        appLabel = null
    )

    private fun store(
        ttlMs: Long = PendingSaveStore.DEFAULT_TTL_MS,
        maxEntries: Int = PendingSaveStore.DEFAULT_MAX_ENTRIES
    ) = PendingSaveStore(ttlMs = ttlMs, maxEntries = maxEntries, clockMs = { now })

    @Test
    fun `写入后能取回原始草稿`() {
        val store = store()
        val draft = draft()
        val token = store.put(draft)

        assertEquals(1, store.size())
        assertEquals(draft, store.consume(token))
        assertEquals(0, store.size())
    }

    @Test
    fun `同一 token 只能消费一次`() {
        val store = store()
        val token = store.put(draft())

        assertEquals("S3cret!", store.consume(token)?.password)
        assertNull("第二次 consume 必须拿不到", store.consume(token))
        assertNull("第三次同样拿不到", store.consume(token))
        assertEquals(0, store.size())
    }

    @Test
    fun `token 是 32 位小写十六进制`() {
        val store = store()
        val token = store.put(draft())

        assertEquals(32, token.length)
        assertTrue("非小写十六进制：$token", token.matches(Regex("[0-9a-f]{32}")))
    }

    @Test
    fun `不同 put 生成不同随机 token`() {
        val store = store(maxEntries = 32)
        val tokens = (0 until 20).map { store.put(draft(username = "user$it")) }

        assertEquals("token 出现重复", tokens.size, tokens.toSet().size)
        assertNotEquals(tokens[0], tokens[1])
    }

    @Test
    fun `恰好等于 TTL 时仍然有效`() {
        val store = store(ttlMs = 60_000L)
        val token = store.put(draft())

        now += 60_000L
        assertEquals("边界值 = TTL 时按未过期处理", "alice", store.consume(token)?.username)
    }

    @Test
    fun `超过 TTL 后消费返回 null`() {
        val store = store(ttlMs = 60_000L)
        val token = store.put(draft())

        now += 60_001L
        assertNull(store.consume(token))
        assertEquals(0, store.size())
    }

    @Test
    fun `put 时会顺手清掉过期条目`() {
        val store = store(ttlMs = 1_000L, maxEntries = 2)
        val first = store.put(draft(username = "old-1"))
        val second = store.put(draft(username = "old-2"))
        assertEquals(2, store.size())

        now += 1_001L
        val fresh = store.put(draft(username = "new"))

        assertEquals("过期条目应已清理，只剩新写入的一条", 1, store.size())
        assertNull(store.consume(first))
        assertNull(store.consume(second))
        assertEquals("new", store.consume(fresh)?.username)
    }

    @Test
    fun `超容量时淘汰最旧条目`() {
        val store = store(maxEntries = 3)
        val first = store.put(draft(username = "u1"))
        val second = store.put(draft(username = "u2"))
        val third = store.put(draft(username = "u3"))

        val fourth = store.put(draft(username = "u4"))

        assertEquals(3, store.size())
        assertNull("最旧的 u1 应被淘汰", store.consume(first))
        assertEquals("u2", store.consume(second)?.username)
        assertEquals("u3", store.consume(third)?.username)
        assertEquals("u4", store.consume(fourth)?.username)
    }

    @Test
    fun `连续写入不会超过容量上限`() {
        val store = store(maxEntries = 2)
        repeat(10) { store.put(draft(username = "u$it")) }
        assertEquals(2, store.size())
    }

    @Test
    fun `clearAll 清空全部条目`() {
        val store = store()
        val first = store.put(draft(username = "u1"))
        val second = store.put(draft(username = "u2"))
        assertEquals(2, store.size())

        store.clearAll()

        assertEquals(0, store.size())
        assertNull(store.consume(first))
        assertNull(store.consume(second))
        // 清空后仍可正常写入新一轮草稿。
        val third = store.put(draft(username = "u3"))
        assertEquals("u3", store.consume(third)?.username)
    }

    @Test
    fun `空 token 一律返回 null`() {
        val store = store()
        store.put(draft())

        assertNull(store.consume(null))
        assertNull(store.consume(""))
        assertNull(store.consume("   "))
        assertEquals("非法 token 不应误删已有条目", 1, store.size())
    }

    @Test
    fun `不存在的 token 返回 null 且不影响其他条目`() {
        val store = store()
        val token = store.put(draft())

        assertNull(store.consume("0123456789abcdef0123456789abcdef"))
        assertEquals(1, store.size())
        assertEquals("alice", store.consume(token)?.username)
    }

    @Test
    fun `默认参数与契约常量一致`() {
        assertEquals(60_000L, PendingSaveStore.DEFAULT_TTL_MS)
        assertEquals(8, PendingSaveStore.DEFAULT_MAX_ENTRIES)
    }
}
