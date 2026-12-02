package com.boxkey.vault.vault

import com.boxkey.vault.crypto.Kdf
import com.boxkey.vault.crypto.Wrap
import org.json.JSONObject
import java.util.Base64

/**
 * `.boxkey` 备份信封的编解码（ADR-003 / ADR-008）。
 *
 * 信封格式（与 ADR-003 完全一致，未做任何改动，旧文件照旧可读）：
 * ```json
 * { "format":"boxkey-backup", "version":1,
 *   "kdf":{"algo":"PBKDF2-HMAC-SHA256","iterations":600000,"salt":"<b64>"},
 *   "cipher":"AES-256-GCM", "nonce":"<b64>", "ciphertext":"<b64>" }
 * ```
 *
 * 两条加密入口，产出的**产物格式完全相同、恢复流程完全相同**：
 * - [sealWithPassword]：手动导出走这条。每次生成**新鲜随机盐**，与历史行为逐字节一致。
 * - [seal]：自动备份走这条。盐与迭代次数复用**库内 KDF 参数**——自动备份发生在主密码刚解锁的
 *   时刻，手里只有 PBKDF2 派生的 KEK，拿不到主密码本身，无法为新盐重新派生。
 *   代价是「同一金库的多份自动备份共用一个盐」；GCM nonce 仍每次随机，加密安全边界不变
 *   （盐只影响预计算，600k 次 PBKDF2 + 16 字节随机盐下无实际收益）。取舍记于 ADR-008。
 *
 * 本文件**只用 JDK API（`java.util.Base64`）不碰 Android API**，因此可被 JVM 单测直接覆盖
 * ——「自动备份的产物仍能用主密码恢复」这句话唯一能被自动化证明的地方就在这里。
 *
 * 解析侧按「不可信输入」对待（S1A 加固）：算法走白名单，迭代次数 / 盐 / nonce / 密文长度走
 * 硬范围（[MIN_ITERATIONS]、[MAX_ITERATIONS]、[NONCE_BYTES]、[MIN_SALT_BYTES]、[MAX_SALT_BYTES]、
 * [MIN_CIPHERTEXT_BYTES]），全部在派生 KEK 与解密之前完成，畸形或被篡改的文件只会在毫秒级被拒绝。
 * 这些约束不影响任何历史合法文件：本实现产出的参数天然落在范围内。
 */
object BackupEnvelope {

    const val FORMAT = "boxkey-backup"
    const val VERSION = 1
    const val CIPHER = "AES-256-GCM"

    /**
     * KDF 迭代次数下界：兼容历史合法文件与单测的低迭代数（`ITERATIONS_FAST = 1_000`），
     * 同时把 `0` / 个位数这类明显异常的迭代次数挡在 PBKDF2 之前。
     */
    const val MIN_ITERATIONS = 1_000

    /**
     * KDF 迭代次数上界：恶意 `.boxkey` 只需把 iterations 写成 `Int.MAX_VALUE`，
     * 就能让导入方在 PBKDF2 里卡死（事实上的拒绝服务）。5M 足够覆盖任何合理参数，
     * 又能把这种文件立即判为坏格式。
     */
    const val MAX_ITERATIONS = 5_000_000

    /** AES-GCM nonce 长度：固定 12 字节（96 bit），不接受历史/异形长度。 */
    const val NONCE_BYTES = 12

    /** KDF 盐长度下界：低于 8 字节的盐不具备实际抗预计算能力。 */
    const val MIN_SALT_BYTES = 8

    /** KDF 盐长度上界：超过 64 字节的盐没有收益，且是畸形文件的特征。 */
    const val MAX_SALT_BYTES = 64

    /** 密文最短长度：AES-GCM 的 128-bit 认证标签，短于此说明密文缺 tag / 被截断。 */
    const val MIN_CIPHERTEXT_BYTES = 16

    /** ADR-003 正文里的人类可读 KDF 写法；历史文件可能存的是这个值，解析时需一并接受。 */
    private const val LEGACY_KDF_ALGO = "PBKDF2-HMAC-SHA256"

    class BadFormatException(msg: String) : Exception(msg)
    class WrongPasswordException : Exception("主密码错误")

    // ---------- 加密 ----------

    /** 用已派生的 KEK 封装载荷；盐与迭代次数由调用方给定（自动备份复用库内参数）。 */
    fun seal(payloadUtf8: ByteArray, kek: ByteArray, salt: ByteArray, iterations: Int): String {
        val blob = Wrap.encrypt(kek, payloadUtf8)
        val (nonce, ct) = Wrap.splitBlob(blob)
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put(
                "kdf",
                JSONObject()
                    .put("algo", Kdf.ALGO)
                    .put("iterations", iterations)
                    .put("salt", b64(salt))
            )
            .put("cipher", CIPHER)
            .put("nonce", b64(nonce))
            .put("ciphertext", b64(ct))
            .toString(2)
    }

    /** 手动导出路径：自取新鲜盐，从主密码派生 KEK 后封装（ADR-003 原行为）。 */
    fun sealWithPassword(
        payloadUtf8: ByteArray,
        password: CharArray,
        salt: ByteArray,
        iterations: Int = Kdf.ITERATIONS
    ): String {
        val kek = Kdf.deriveKek(password, salt, iterations)
        return try {
            seal(payloadUtf8, kek, salt, iterations)
        } finally {
            // KEK 只在本函数内可用，返回前清零，缩短密钥在堆上的停留时间
            kek.fill(0)
        }
    }

    // ---------- 解密 ----------

    /** 读出信封内的 KDF 参数（盐, 迭代次数）。 */
    fun kdfOf(envelopeJson: String): Pair<ByteArray, Int> {
        val h = parseHeader(envelopeJson)
        return h.salt to h.iterations
    }

    /** 用已派生的 KEK 打开信封。 */
    fun open(envelopeJson: String, kek: ByteArray): ByteArray = openParsed(parseHeader(envelopeJson), kek)

    /** 用主密码打开信封（导入 / 恢复流程，ADR-003）。 */
    fun openWithPassword(envelopeJson: String, password: CharArray): ByteArray {
        val h = parseHeader(envelopeJson)
        val kek = Kdf.deriveKek(password, h.salt, h.iterations)
        return try {
            openParsed(h, kek)
        } finally {
            kek.fill(0)
        }
    }

    private fun openParsed(h: Header, kek: ByteArray): ByteArray = try {
        Wrap.decrypt(kek, Wrap.joinBlob(h.nonce, h.ciphertext))
    } catch (e: Exception) {
        throw WrongPasswordException()
    }

    // ---------- 内部 ----------

    private class Header(
        val salt: ByteArray,
        val iterations: Int,
        val nonce: ByteArray,
        val ciphertext: ByteArray
    )

    /**
     * 校验 format/version/算法/参数范围并取出各部分；不合法一律抛 [BadFormatException]。
     *
     * 所有长度与范围校验都必须在**派生 KEK / 解密之前**完成：这样一份被篡改的（或恶意的）
     * `.boxkey` 只会在毫秒级被拒绝，既不会白烧 PBKDF2 的 CPU，也不会把畸形数据喂给 JCE。
     */
    private fun parseHeader(envelopeJson: String): Header {
        val envelope = try {
            JSONObject(envelopeJson)
        } catch (e: Exception) {
            throw BadFormatException("不是有效的密盒备份文件")
        }
        if (envelope.optString("format") != FORMAT) {
            throw BadFormatException("不是有效的密盒备份文件")
        }
        val version = envelope.optInt("version", -1)
        if (version > VERSION) {
            throw BadFormatException("备份文件版本过新（v$version），请升级 App")
        }
        if (version != VERSION) {
            throw BadFormatException("备份文件版本无法识别（v$version）")
        }
        // 算法白名单：缺失（历史文件/描述性字段）放行，存在则必须是本实现支持的算法
        val cipher = envelope.optString("cipher")
        if (cipher.isNotEmpty() && cipher != CIPHER) {
            throw BadFormatException("不支持的备份加密算法")
        }
        val kdf = try {
            envelope.getJSONObject("kdf")
        } catch (e: Exception) {
            throw BadFormatException("备份文件缺少 KDF 参数")
        }
        // 兼容 ADR-003 文档里的可读写法与 JCE 算法名两种历史取值
        val kdfAlgo = kdf.optString("algo")
        if (kdfAlgo.isNotEmpty() && kdfAlgo != Kdf.ALGO && kdfAlgo != LEGACY_KDF_ALGO) {
            throw BadFormatException("不支持的 KDF 算法")
        }
        // 用 Long 读，避免超大数值被 intValue() 截断后"恰好"落回合法区间
        val iterationsRaw = kdf.opt("iterations")
        val iterationsLong = (iterationsRaw as? Number)?.toLong() ?: Kdf.ITERATIONS.toLong()
        if (iterationsLong < MIN_ITERATIONS || iterationsLong > MAX_ITERATIONS) {
            throw BadFormatException("备份文件 KDF 迭代次数异常")
        }
        val iterations = iterationsLong.toInt()
        val salt = try {
            unb64(kdf.getString("salt"))
        } catch (e: Exception) {
            throw BadFormatException("备份文件 KDF 盐缺失或编码错误")
        }
        if (salt.size < MIN_SALT_BYTES || salt.size > MAX_SALT_BYTES) {
            throw BadFormatException("备份文件盐长度异常")
        }
        val nonce = try {
            unb64(envelope.getString("nonce"))
        } catch (e: Exception) {
            throw BadFormatException("备份文件缺少 nonce")
        }
        if (nonce.size != NONCE_BYTES) {
            throw BadFormatException("备份文件 nonce 长度异常")
        }
        val ct = try {
            unb64(envelope.getString("ciphertext"))
        } catch (e: Exception) {
            throw BadFormatException("备份文件缺少密文")
        }
        if (ct.size < MIN_CIPHERTEXT_BYTES) {
            throw BadFormatException("备份文件密文格式异常")
        }
        return Header(
            salt = salt,
            iterations = iterations,
            nonce = nonce,
            ciphertext = ct
        )
    }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)
}
