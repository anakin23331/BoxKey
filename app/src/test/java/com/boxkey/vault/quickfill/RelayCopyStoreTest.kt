package com.boxkey.vault.quickfill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 接力复制会话容器的安全语义：随机 token、常量时间比对、单条覆盖、TTL 边界与定向清理。
 *
 * 每一条断言都对应一个「不该发生的泄露」：旧 token 不该还能取到明文、过期会话不该存活、
 * 传错 token 不该把用户正在用的会话清掉。
 */
class RelayCopyStoreTest {

    /** 假时钟：所有用例显式推进，避免依赖真实墙上时钟导致偶发失败。 */
    private var now = 1_700_000_000_000L

    private fun store(ttlMs: Long = RelayCopyStore.DEFAULT_TTL_MS): RelayCopyStore =
        RelayCopyStore(ttlMs = ttlMs, nowProvider = { now })

    private fun start(
        store: RelayCopyStore,
        accountId: Long = 42L,
        title: String = "GitHub",
        username: String = "alice",
        password: String = "S3cret!"
    ): RelaySession = store.start(
        accountId = accountId,
        title = title,
        username = username,
        password = password
    )

    @Test
    fun `start 生成 32 位小写十六进制 token`() {
        val token = start(store()).token

        assertEquals(32, token.length)
        assertTrue("非小写十六进制 token：$token", token.matches(Regex("[0-9a-f]{32}")))
    }

    @Test
    fun `连续 start 生成的 token 互不相同`() {
        val store = store()
        val tokens = (0 until 20).map { start(store, username = "user$it").token }

        assertEquals("token 出现重复", tokens.size, tokens.toSet().size)
        assertNotEquals(tokens[0], tokens[1])
    }

    @Test
    fun `start 返回的会话字段与入参一致`() {
        val session = store().start(
            accountId = 7L,
            title = "GitHub",
            username = "alice",
            password = "S3cret!",
            totpId = 99L,
            totpIssuer = "GitHub",
            totpSecret = "JBSWY3DPEHPK3PXP",
            totpAlgorithm = "SHA256",
            totpDigits = 8,
            totpPeriod = 60
        )

        assertEquals(7L, session.accountId)
        assertEquals("GitHub", session.title)
        assertEquals("alice", session.username)
        assertEquals("S3cret!", session.password)
        assertEquals(99L, session.totpId)
        assertEquals("GitHub", session.totpIssuer)
        assertEquals("JBSWY3DPEHPK3PXP", session.totpSecret)
        assertEquals("SHA256", session.totpAlgorithm)
        assertEquals(8, session.totpDigits)
        assertEquals(60, session.totpPeriod)
        assertEquals("createdAtMs 必须取自注入的时钟", now, session.createdAtMs)
    }

    @Test
    fun `TOTP 相关参数默认值与契约一致`() {
        val session = start(store())

        assertNull(session.totpId)
        assertNull(session.totpIssuer)
        assertNull(session.totpSecret)
        assertEquals("SHA1", session.totpAlgorithm)
        assertEquals(6, session.totpDigits)
        assertEquals(30, session.totpPeriod)
    }

    @Test
    fun `正确 token 可重复取回同一会话`() {
        val store = store()
        val session = start(store)

        assertEquals(session, store.get(session.token))
        assertEquals("通知上的多个按钮都要能重复读取，不能一次即焚", session, store.get(session.token))
        assertEquals(session, store.active())
    }

    @Test
    fun `错误 token 返回 null 且不影响当前会话`() {
        val store = store()
        val session = start(store)

        assertNull(store.get("0123456789abcdef0123456789abcdef"))
        assertNull("长度不同的 token 也必须被拒绝", store.get(session.token + "0"))
        assertEquals("错误的 token 不应误清会话", session, store.active())
    }

    @Test
    fun `null 与空白 token 一律拒绝`() {
        val store = store()
        val session = start(store)

        assertNull(store.get(null))
        assertNull(store.get(""))
        assertNull(store.get("   "))
        assertEquals("非法 token 不应误清会话", session, store.active())
    }

    @Test
    fun `未开启会话时 get 与 active 均为 null`() {
        val store = store()

        assertNull(store.active())
        assertNull(store.get("0123456789abcdef0123456789abcdef"))
    }

    @Test
    fun `新会话覆盖旧会话且旧 token 立即失效`() {
        val store = store()
        val first = start(store, username = "old")
        val second = start(store, username = "new")

        assertNotEquals(first.token, second.token)
        assertNull("旧 token 必须失效", store.get(first.token))
        assertEquals("new", store.get(second.token)?.username)
        assertEquals(second, store.active())
    }

    @Test
    fun `TTL 边界 差一毫秒仍然可读`() {
        val store = store(ttlMs = 180_000L)
        val session = start(store)

        now += 179_999L
        assertEquals(session, store.get(session.token))
    }

    @Test
    fun `达到 TTL 立即过期并清空活跃会话`() {
        val store = store(ttlMs = 180_000L)
        val session = start(store)

        now += 180_000L
        assertNull("now - createdAt == ttl 即过期", store.get(session.token))
        assertNull("过期读取必须顺手清空", store.active())
        assertNull("再读一次也不会复活", store.get(session.token))
    }

    @Test
    fun `active 发现过期后同样清空会话`() {
        val store = store(ttlMs = 1_000L)
        val session = start(store)

        now += 1_001L
        assertNull(store.active())
        // 会话已被清掉：即使时钟回拨到有效区间也拿不到旧会话（不存在「复活」路径）。
        now -= 1_001L
        assertNull(store.get(session.token))
        assertNull(store.active())
    }

    @Test
    fun `过期后可立即开启新会话`() {
        val store = store(ttlMs = 1_000L)
        start(store)
        now += 2_000L

        val fresh = start(store, username = "fresh")
        assertEquals("fresh", store.get(fresh.token)?.username)
    }

    @Test
    fun `clear 传入错误 token 不会误清`() {
        val store = store()
        val session = start(store)

        store.clear("0123456789abcdef0123456789abcdef")
        store.clear("")
        assertEquals("传错 token 必须保持会话原样", session, store.active())
    }

    @Test
    fun `clear 传入正确 token 清空会话`() {
        val store = store()
        val session = start(store)

        store.clear(session.token)
        assertNull(store.active())
        assertNull(store.get(session.token))
    }

    @Test
    fun `clear 无参调用无条件清空`() {
        val store = store()
        val session = start(store)

        store.clear()
        assertNull(store.active())
        assertNull(store.get(session.token))
        // 清空后仍可正常开启新一轮会话。
        val next = start(store, username = "next")
        assertEquals("next", store.get(next.token)?.username)
    }

    @Test
    fun `hasTotp 只认非空白密钥`() {
        val store = store()

        assertFalse(start(store).hasTotp)

        store.start(accountId = 1L, title = "t", username = "u", password = "p", totpSecret = "")
            .let { assertFalse("空串视为没有 2FA", it.hasTotp) }

        store.start(accountId = 1L, title = "t", username = "u", password = "p", totpSecret = "   ")
            .let { assertFalse("空白串视为没有 2FA", it.hasTotp) }

        store.start(
            accountId = 1L,
            title = "t",
            username = "u",
            password = "p",
            totpSecret = "JBSWY3DPEHPK3PXP"
        ).let { assertTrue(it.hasTotp) }
    }

    @Test
    fun `默认 TTL 为三分钟`() {
        assertEquals(180_000L, RelayCopyStore.DEFAULT_TTL_MS)
    }

    @Test
    fun `TTL 为零时立即失效`() {
        val store = store(ttlMs = 0L)
        val session = start(store)

        assertNull(store.get(session.token))
        assertNull(store.active())
    }
}
