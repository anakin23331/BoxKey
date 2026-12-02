package com.boxkey.vault.autofill

import java.security.SecureRandom
import java.util.LinkedHashMap

/**
 * [AutofillContract.MODE_SAVE] 捕获到的「本次输入、尚未入库」草稿。
 *
 * 仅在本进程内存中短暂停留（见 [PendingSaveStore]），绝不写入 `PendingIntent` extras、
 * 不落盘、不进日志。
 */
data class PendingSaveDraft(
    val username: String,
    val password: String,
    val webDomain: String?,
    val webScheme: String?,
    val appPackage: String?,
    val appLabel: String?
)

/**
 * 进程内「待保存草稿」的一次性容器（纯 JDK 实现，不依赖 `android.*`，因此可被 JVM 单测直接覆盖）。
 *
 * 背景：`MODE_SAVE` 需要把用户刚输入的明文密码从 `BoxKeyAutofillService` 转交给
 * `AutofillAuthActivity`。若仍走 `PendingIntent` extras，明文会先被 parcel 进
 * system_server（AMS）的内存，直到句柄被消费或回收 —— 这是不该存在的暴露面。
 * 因此改为：服务侧 `put(draft)` 拿到一次性随机 token，Intent 里只带 token；
 * 认证页 `consume(token)` 取回草稿，且**严格只成功一次**。
 *
 * 安全属性：
 * - 单次消费：`consume` 与取件是同一个原子 `remove`，重复调用必然拿到 `null`；
 * - TTL：超过 [ttlMs] 的条目在 `put` 与 `consume` 时都会失效（进程挂后台时不残留）；
 * - 容量上限：最多 [maxEntries] 条，超出时淘汰最旧的一条（[LinkedHashMap] 保插入序）；
 * - 重锁即清空：`AppContainer` 在 `onLocked` 时调用 [clearAll]，锁屏后不存在待保存明文。
 *
 * @param ttlMs 条目存活时长（毫秒），从 `put` 时刻起算。
 * @param maxEntries 条目上限，小于 1 时按 1 处理（至少能放一条，不至于永远存不进去）。
 * @param clockMs 时钟源，默认墙上时钟；单测可注入假时钟验证 TTL 边界。
 */
class PendingSaveStore(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        /** 默认存活时长：60 秒足够用户从表单跳到确认页，又短到不会在后台长期滞留。 */
        const val DEFAULT_TTL_MS: Long = 60_000L

        /** 默认条目上限：正常一次交互只有 1 条，留少量余量应对连续捕获。 */
        const val DEFAULT_MAX_ENTRIES: Int = 8

        /** token 的 16 字节十六进制字符表（小写，避免大小写不敏感场景下的重复比较）。 */
        private const val HEX_DIGITS = "0123456789abcdef"

        /** token 熵：16 字节 = 128 bit，远高于「猜中并劫持一次待保存草稿」的门槛。 */
        private const val TOKEN_BYTES = 16
    }

    /** 单条条目：草稿 + 写入时刻（用于 TTL 判定，避免拿去改就丢掉了写入时间）。 */
    private class Entry(val draft: PendingSaveDraft, val createdAtMs: Long)

    /** 保护 [entries] 与 [random] 的锁：服务回调线程与 UI 线程可能并发进出。 */
    private val lock = Any()

    /** 插入序即新旧序，`keys.first()` 就是最旧条目。 */
    private val entries = LinkedHashMap<String, Entry>()

    /** 一次性 token 生成器（不依赖 `android.util.Base64`，保持纯 JDK 可测）。 */
    private val random = SecureRandom()

    /**
     * 存入一份草稿并返回一次性 token。
     *
     * 写入前先清理过期条目；若清理后仍达到容量上限，则淘汰最旧的一条，确保
     * `entries.size` 在返回前始终小于 [maxEntries]。
     */
    fun put(draft: PendingSaveDraft): String = synchronized(lock) {
        val now = clockMs()
        purgeExpiredLocked(now)
        val capacity = maxEntries.coerceAtLeast(1)
        while (entries.size >= capacity) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
        val token = nextTokenLocked()
        entries[token] = Entry(draft, now)
        token
    }

    /**
     * 原子消费 [token] 对应的草稿（**严格单次**）。
     *
     * 无论是否超时，条目都会在本次调用中被移除：调用方拿不到，也不该再来第二次。
     *
     * @return token 为空/空白、不存在、或已超时均返回 `null`。
     */
    fun consume(token: String?): PendingSaveDraft? {
        val key = token?.takeIf { it.isNotBlank() } ?: return null
        return synchronized(lock) {
            val entry = entries.remove(key) ?: return@synchronized null
            val now = clockMs()
            if (now - entry.createdAtMs > ttlMs) null else entry.draft
        }
    }

    /** 清空全部条目（金库重锁时调用，确保不残存明文密码）。 */
    fun clearAll() {
        synchronized(lock) { entries.clear() }
    }

    /** 当前仍存活的条目数（含尚未被判定过期的条目），供监控与单测断言。 */
    fun size(): Int = synchronized(lock) { entries.size }

    /** 移除所有 `now - createdAt > ttlMs` 的条目（调用方必须已持有 [lock]）。 */
    private fun purgeExpiredLocked(now: Long) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            if (now - entry.createdAtMs > ttlMs) iterator.remove()
        }
    }

    /** 生成一个当前未被占用的 32 位小写十六进制 token（调用方必须已持有 [lock]）。 */
    private fun nextTokenLocked(): String {
        while (true) {
            val bytes = ByteArray(TOKEN_BYTES)
            random.nextBytes(bytes)
            val token = bytes.toHex()
            if (!entries.containsKey(token)) return token
        }
    }

    /** 字节数组 → 小写十六进制字符串（避免 `Byte.toString(16)` 的补零与符号坑）。 */
    private fun ByteArray.toHex(): String {
        val chars = CharArray(size * 2)
        for (i in indices) {
            val value = this[i].toInt() and 0xFF
            chars[i * 2] = HEX_DIGITS[value ushr 4]
            chars[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(chars)
    }
}
