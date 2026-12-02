package com.boxkey.vault.quickfill

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 一次「通知栏接力复制」会话的完整凭据快照。
 *
 * **只在进程内存里存活**：明文密码与 2FA 密钥绝不进入 `PendingIntent` extras、通知文案、
 * `Bundle` 或任何落盘介质。通知栏按钮与 `PendingIntent` 里只带一次性随机 [token]，
 * 真正取值一律回到 [RelayCopyStore] 查询。
 */
data class RelaySession(
    val token: String,
    val accountId: Long,
    val title: String,
    val username: String,
    val password: String,
    val totpId: Long? = null,
    val totpIssuer: String? = null,
    val totpSecret: String? = null,
    val totpAlgorithm: String = "SHA1",
    val totpDigits: Int = 6,
    val totpPeriod: Int = 30,
    val createdAtMs: Long
) {
    /** 是否带可用的 2FA 密钥（空白串视为没有，避免通知上出现点不动的按钮）。 */
    val hasTotp: Boolean get() = !totpSecret.isNullOrBlank()
}

/**
 * 通知栏接力复制的**进程内一次性会话容器**（纯 JDK，不依赖 `android.*`，可被 JVM 单测直接覆盖）。
 *
 * 使用方式（`QuickFillActivity` → 通知 → `RelayCopyReceiver`）：
 * 1. 用户选好条目后 `start(...)` 拿到 [RelaySession]，把 `session.token` 交给通知；
 * 2. 通知上的每个动作只携带 token，接收器用 [get] 换回明文再写剪贴板；
 * 3. 用户点「结束」/ 通知被划掉 → [clear]；金库重锁 → 无条件 [clear]（无参重载）。
 *
 * 安全属性：
 * - **只留一条**：新会话直接覆盖旧会话，旧 token 立刻失效（不会出现两份可用明文）；
 * - **TTL**：默认 3 分钟，读取时判定，`now - createdAt >= ttl` 即作废并清空；
 * - **常量时间比对**：[MessageDigest.isEqual] 比较 token，避免逐字节提前返回的时序差异；
 * - **不误清**：[clear] 传错 token 时保持会话原样，杜绝「点错一下密码就没了」。
 *
 * @param ttlMs 会话存活时长（毫秒），从 [start] 时刻起算，`<= 0` 时按「立即过期」处理。
 * @param nowProvider 时钟源，默认墙上时钟；单测注入假时钟以覆盖 TTL 边界。
 */
class RelayCopyStore(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        /** 默认存活时长：3 分钟足够完成「复制密码 → 粘贴 → 复制动态码」，又不至于长期滞留。 */
        const val DEFAULT_TTL_MS: Long = 3L * 60L * 1000L

        /** token 熵：16 字节 = 128 bit，远高于「猜中并劫持一次接力会话」的门槛。 */
        private const val TOKEN_BYTES = 16

        /** token 的小写十六进制字符表。 */
        private const val HEX_DIGITS = "0123456789abcdef"
    }

    /** 保护 [current] 与 [random] 的锁：UI 线程、广播接收器与通知动作可能并发进出。 */
    private val lock = Any()

    /** 一次性 token 生成器（不依赖 `android.util.Base64`，保持纯 JDK 可测）。 */
    private val random = SecureRandom()

    /** 当前唯一活跃的会话；null 表示没有可复制的凭据。 */
    private var current: RelaySession? = null

    /**
     * 开启一次接力会话：生成新的随机 token，并**覆盖**上一条会话。
     *
     * @return 新会话（含 token），调用方把它交给通知；明文只随返回值短暂出现在调用栈上。
     */
    fun start(
        accountId: Long,
        title: String,
        username: String,
        password: String,
        totpId: Long? = null,
        totpIssuer: String? = null,
        totpSecret: String? = null,
        totpAlgorithm: String = "SHA1",
        totpDigits: Int = 6,
        totpPeriod: Int = 30
    ): RelaySession = synchronized(lock) {
        val session = RelaySession(
            token = nextTokenLocked(),
            accountId = accountId,
            title = title,
            username = username,
            password = password,
            totpId = totpId,
            totpIssuer = totpIssuer,
            totpSecret = totpSecret,
            totpAlgorithm = totpAlgorithm,
            totpDigits = totpDigits,
            totpPeriod = totpPeriod,
            createdAtMs = nowProvider()
        )
        current = session
        session
    }

    /**
     * 按 token 取回会话。
     *
     * @return token 为空/空白、与当前会话不匹配、会话已过期或本来就没有会话时返回 `null`；
     *         过期会话会在此一并清空。同一 token 可重复读取（通知上的多个按钮都要用）。
     */
    fun get(token: String?): RelaySession? {
        val key = token?.takeIf { it.isNotBlank() } ?: return null
        return synchronized(lock) {
            val session = activeLocked() ?: return@synchronized null
            if (!constantTimeEquals(session.token, key)) return@synchronized null
            session
        }
    }

    /**
     * 当前活跃会话（不校验 token，供通知重建等内部流程使用）。
     *
     * @return 无会话或已过期（过期即清空）时返回 `null`。
     */
    fun active(): RelaySession? = synchronized(lock) { activeLocked() }

    /**
     * 清理会话。
     *
     * @param token `null` 表示无条件清空（金库重锁、用户结束接力）；
     *              非 `null` 时只有与当前 token 常量时间匹配才清空，传错不会误清。
     */
    fun clear(token: String? = null) {
        synchronized(lock) {
            if (token == null) {
                current = null
                return@synchronized
            }
            val session = current ?: return@synchronized
            if (constantTimeEquals(session.token, token)) current = null
        }
    }

    /** 取出未过期的当前会话；过期则顺手清空（调用方必须已持有 [lock]）。 */
    private fun activeLocked(): RelaySession? {
        val session = current ?: return null
        if (nowProvider() - session.createdAtMs >= ttlMs) {
            current = null
            return null
        }
        return session
    }

    /** 生成一个新的 32 位小写十六进制 token（调用方必须已持有 [lock]）。 */
    private fun nextTokenLocked(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_DIGITS[value ushr 4]
            chars[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(chars)
    }

    /** 常量时间字符串比对：走 [MessageDigest.isEqual]，不按字节提前返回。 */
    private fun constantTimeEquals(expected: String, actual: String): Boolean =
        MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8)
        )
}
