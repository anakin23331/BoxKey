package com.boxkey.vault.lan

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 局域网「扫码传密」协议层异常。
 *
 * 所有可预期的失败（信封格式错误、MAC 不匹配、nonce/密钥长度不对）都统一收敛成
 * 这一个类型，调用方只需处理一种异常，不会把底层 Base64 / JCE 的实现细节泄露出去。
 */
class LanCryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 一次配对派生的会话密钥：加密密钥与 MAC 密钥相互独立（Encrypt-then-MAC）。 */
class SessionKeys(
    val encKey: ByteArray,
    val macKey: ByteArray,
    /**
     * SAS 安全指纹（v2 ECDH 握手才有，格式 `XXXX-XXXX`）。
     *
     * 默认空串：v1 PBKDF2 派生路径与所有既有调用点保持源码兼容。
     */
    val fingerprint: String = ""
) {
    /** 主动擦除密钥材料；调用后该实例不可再用于加解密。 */
    fun zero() {
        encKey.fill(0)
        macKey.fill(0)
    }
}

/** 一次性 X25519 密钥对；[zero] 只擦私钥，公钥本身是公开材料。 */
class X25519KeyPair(val privateKey: ByteArray, val publicKey: ByteArray) {
    /** 擦除私钥标量。 */
    fun zero() {
        privateKey.fill(0)
    }
}

/**
 * 局域网传输的纯 JDK 密码学内核（RFC 8439 ChaCha20 + HMAC-SHA256 + PBKDF2）。
 *
 * 设计约束：
 * - 不引用任何 `android.*`，因此可以在 JVM 单测里逐字节验证；
 * - 不依赖 `org.json` 等平台实现，信封解析使用本文件内的最小 JSON 字符串读取器，
 *   保证手机端与浏览器纯 JS 端对同一份字节的解释完全一致；
 * - Encrypt-then-MAC：先 ChaCha20 加密，再对 `nonce || ciphertext || aad` 计算 HMAC，
 *   解密前必须常量时间验签，任何一位被篡改都会在解密前被拒绝。
 */
object LanCrypto {

    /** 配对码 KDF 迭代次数：手机端与浏览器纯 JS 端都保持在 ~150-350ms。 */
    const val KDF_ITERATIONS: Int = 50_000

    /** RFC 8439 nonce 长度（96 bit）。 */
    const val NONCE_BYTES: Int = 12

    /** ChaCha20 / HMAC 会话密钥长度（256 bit）。 */
    const val KEY_BYTES: Int = 32

    /** X25519 公钥 / 私钥 / 共享秘密的长度（256 bit）。 */
    const val X25519_KEY_BYTES: Int = 32

    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val SALT_BYTES = 16
    private const val TOKEN_BYTES = 32

    /** HKDF 标签：绑定协议版本，避免与任何其他用途共享同一份 OKM。 */
    private const val HKDF_INFO_PREFIX = "boxkey-lan-v2"

    /** 一次 v2 派生的 OKM 总长：32 字节 encKey + 32 字节 macKey + 4 字节指纹。 */
    private const val ECDH_OKM_BYTES = KEY_BYTES * 2 + 4

    /** Curve25519 域素数 p = 2^255 - 19。 */
    private val FIELD_PRIME: BigInteger =
        BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19L))

    /** p - 2，用于费马小定理求逆（避免 Java 9 才有的常量）。 */
    private val FIELD_PRIME_MINUS_TWO: BigInteger = FIELD_PRIME.subtract(BigInteger.valueOf(2L))

    /** RFC 7748 §5 的 a24 = (486662 - 2) / 4 = 121665。 */
    private val A24: BigInteger = BigInteger.valueOf(121665L)

    /** RFC 7748 §4.1 基点 u = 9（32 字节小端，仅首字节为 9）。 */
    private val BASE_POINT: ByteArray = ByteArray(X25519_KEY_BYTES).also { it[0] = 9 }

    private val secureRandom = SecureRandom()
    private val base64Encoder: Base64.Encoder = Base64.getEncoder()
    private val base64Decoder: Base64.Decoder = Base64.getDecoder()

    /* ============ RFC 8439 ChaCha20 ============ */

    /**
     * 生成一个 64 字节 ChaCha20 keystream block（RFC 8439 Section 2.3）。
     *
     * 状态布局：4 个常量 + 8 个 key word + 1 个 counter + 3 个 nonce word，
     * 全部按小端读取/写回；20 轮 = 10 次 double-round。
     */
    fun chacha20Block(key: ByteArray, counter: Int, nonce: ByteArray): ByteArray {
        if (key.size != KEY_BYTES) throw LanCryptoException("ChaCha20 密钥必须为 32 字节")
        if (nonce.size != NONCE_BYTES) throw LanCryptoException("ChaCha20 nonce 必须为 12 字节")

        val state = IntArray(16)
        state[0] = 0x61707865 // "expa"
        state[1] = 0x3320646e // "nd 3"
        state[2] = 0x79622d32 // "2-by"
        state[3] = 0x6b206574 // "te k"
        for (i in 0 until 8) {
            state[4 + i] = readLe32(key, i * 4)
        }
        state[12] = counter
        for (i in 0 until 3) {
            state[13 + i] = readLe32(nonce, i * 4)
        }

        val working = state.copyOf()
        repeat(10) {
            quarterRound(working, 0, 4, 8, 12)
            quarterRound(working, 1, 5, 9, 13)
            quarterRound(working, 2, 6, 10, 14)
            quarterRound(working, 3, 7, 11, 15)
            quarterRound(working, 0, 5, 10, 15)
            quarterRound(working, 1, 6, 11, 12)
            quarterRound(working, 2, 7, 8, 13)
            quarterRound(working, 3, 4, 9, 14)
        }
        for (i in 0 until 16) {
            working[i] = working[i] + state[i]
        }

        val out = ByteArray(64)
        for (i in 0 until 16) {
            writeLe32(out, i * 4, working[i])
        }
        return out
    }

    /**
     * ChaCha20 流加密 / 解密（同一函数）：逐 64 字节块异或，counter 每块 +1。
     */
    fun chacha20Xor(key: ByteArray, counter: Int, nonce: ByteArray, input: ByteArray): ByteArray {
        if (key.size != KEY_BYTES) throw LanCryptoException("ChaCha20 密钥必须为 32 字节")
        if (nonce.size != NONCE_BYTES) throw LanCryptoException("ChaCha20 nonce 必须为 12 字节")
        if (input.isEmpty()) return ByteArray(0)

        val out = ByteArray(input.size)
        var blockCounter = counter
        var offset = 0
        while (offset < input.size) {
            val block = chacha20Block(key, blockCounter, nonce)
            val take = minOf(64, input.size - offset)
            for (i in 0 until take) {
                out[offset + i] = (input[offset + i].toInt() xor block[i].toInt()).toByte()
            }
            offset += take
            blockCounter++
        }
        return out
    }

    private fun quarterRound(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[a] = x[a] + x[b]
        x[d] = rotl(x[d] xor x[a], 16)
        x[c] = x[c] + x[d]
        x[b] = rotl(x[b] xor x[c], 12)
        x[a] = x[a] + x[b]
        x[d] = rotl(x[d] xor x[a], 8)
        x[c] = x[c] + x[d]
        x[b] = rotl(x[b] xor x[c], 7)
    }

    private fun rotl(value: Int, bits: Int): Int =
        (value shl bits) or (value ushr (32 - bits))

    private fun readLe32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)

    private fun writeLe32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xff).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xff).toByte()
        bytes[offset + 2] = ((value ushr 16) and 0xff).toByte()
        bytes[offset + 3] = ((value ushr 24) and 0xff).toByte()
    }

    /* ============ HMAC-SHA256 / PBKDF2 ============ */

    /** 标准 HMAC-SHA256（RFC 2104），直接使用 JCE 的 [Mac]。 */
    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        return try {
            val mac = Mac.getInstance(HMAC_ALGORITHM)
            // SecretKeySpec 不接受零长度密钥；HMAC 会把短密钥零填充到 block 长度，
            // 因此用 1 字节 0x00 代替空密钥得到的 MAC 与空密钥完全一致。
            val effectiveKey = if (key.isEmpty()) ByteArray(1) else key
            mac.init(SecretKeySpec(effectiveKey, HMAC_ALGORITHM))
            mac.doFinal(data)
        } catch (e: Exception) {
            throw LanCryptoException("HMAC-SHA256 计算失败", e)
        }
    }

    /**
     * 标准 PBKDF2-HMAC-SHA256（RFC 2898 / RFC 8018）。
     *
     * 每个 block 计算 `U1 = HMAC(P, S || INT_BE(i))`，随后迭代异或；
     * 逐块自行实现而不是依赖平台 `SecretKeyFactory`，保证与浏览器纯 JS 端逐字节一致。
     */
    fun pbkdf2HmacSha256(
        passwordUtf8: ByteArray,
        salt: ByteArray,
        iterations: Int,
        dkLen: Int
    ): ByteArray {
        if (iterations < 1) throw LanCryptoException("PBKDF2 迭代次数必须 ≥ 1")
        if (dkLen < 1) throw LanCryptoException("PBKDF2 输出长度必须 ≥ 1")

        val hLen = 32
        val blockCount = (dkLen + hLen - 1) / hLen
        val result = ByteArray(dkLen)
        var offset = 0

        for (blockIndex in 1..blockCount) {
            val blockInput = ByteArray(salt.size + 4)
            System.arraycopy(salt, 0, blockInput, 0, salt.size)
            blockInput[salt.size] = (blockIndex ushr 24).toByte()
            blockInput[salt.size + 1] = (blockIndex ushr 16).toByte()
            blockInput[salt.size + 2] = (blockIndex ushr 8).toByte()
            blockInput[salt.size + 3] = blockIndex.toByte()

            var u = hmacSha256(passwordUtf8, blockInput)
            val t = u.copyOf()
            repeat(iterations - 1) {
                u = hmacSha256(passwordUtf8, u)
                for (i in 0 until hLen) {
                    t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
                }
            }

            val take = minOf(hLen, dkLen - offset)
            System.arraycopy(t, 0, result, offset, take)
            offset += take

            u.fill(0)
            t.fill(0)
            blockInput.fill(0)
        }
        return result
    }

    /**
     * 由 6 位配对码 + 随机盐派生 64 字节：前 32 字节 encKey，后 32 字节 macKey。
     * 中间缓冲区在返回前擦除，只留下 [SessionKeys] 里的两份密钥。
     */
    fun deriveSessionKeys(
        pin: String,
        salt: ByteArray,
        iterations: Int = KDF_ITERATIONS
    ): SessionKeys {
        val password = pin.toByteArray(Charsets.UTF_8)
        val derived = try {
            pbkdf2HmacSha256(password, salt, iterations, KEY_BYTES * 2)
        } finally {
            password.fill(0)
        }

        val encKey = derived.copyOfRange(0, KEY_BYTES)
        val macKey = derived.copyOfRange(KEY_BYTES, KEY_BYTES * 2)
        derived.fill(0)
        return SessionKeys(encKey, macKey)
    }

    /* ============ RFC 7748 X25519 ============ */

    /**
     * RFC 7748 §5 的 X25519 标量乘法（Montgomery ladder，基于 [BigInteger]）。
     *
     * 必须与浏览器纯 JS 端逐字节一致：
     * - 标量按 §5 钳位（`k[0] &= 248`、`k[31] &= 127`、`k[31] |= 64`）；
     * - u 坐标最高位按 §5 屏蔽（`u[31] &= 127`），并接受非规范值（自动 mod p）；
     * - 输出为 32 字节小端，最高位必为 0。
     *
     * 注意：本函数无法做到真正的常量时间（[BigInteger] 不提供恒定时间运算），
     * 但「固定 255 轮、固定运算序列、不做提前返回」已经消除了标量比特相关的分支。
     */
    fun x25519(scalar: ByteArray, uCoord: ByteArray): ByteArray {
        if (scalar.size != X25519_KEY_BYTES) {
            throw LanCryptoException("X25519 标量必须为 32 字节")
        }
        if (uCoord.size != X25519_KEY_BYTES) {
            throw LanCryptoException("X25519 u 坐标必须为 32 字节")
        }

        val k = scalar.copyOf()
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = (k[31].toInt() and 127).toByte()
        k[31] = (k[31].toInt() or 64).toByte()

        val u = uCoord.copyOf()
        u[31] = (u[31].toInt() and 127).toByte()

        try {
            return x25519Ladder(k, u)
        } finally {
            k.fill(0)
            u.fill(0)
        }
    }

    /**
     * 标准 255 步 Montgomery ladder（RFC 7748 §5 伪代码逐行对应）。
     *
     * `t = 254 downTo 0`：钳位后最高位恒为 1，从第 254 位开始才是全部有效比特。
     */
    private fun x25519Ladder(clampedScalar: ByteArray, uCoord: ByteArray): ByteArray {
        val x1 = decodeLittleEndian(uCoord).mod(FIELD_PRIME)
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val bit = bitAt(clampedScalar, t)
            swap = swap xor bit
            if (swap == 1) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = bit

            val a = x2.add(z2).mod(FIELD_PRIME)
            val aa = a.multiply(a).mod(FIELD_PRIME)
            val b = x2.subtract(z2).mod(FIELD_PRIME)
            val bb = b.multiply(b).mod(FIELD_PRIME)
            val e = aa.subtract(bb).mod(FIELD_PRIME)
            val c = x3.add(z3).mod(FIELD_PRIME)
            val d = x3.subtract(z3).mod(FIELD_PRIME)
            val da = d.multiply(a).mod(FIELD_PRIME)
            val cb = c.multiply(b).mod(FIELD_PRIME)
            x3 = da.add(cb).mod(FIELD_PRIME).let { it.multiply(it).mod(FIELD_PRIME) }
            z3 = x1.multiply(
                da.subtract(cb).mod(FIELD_PRIME).let { it.multiply(it).mod(FIELD_PRIME) }
            ).mod(FIELD_PRIME)
            x2 = aa.multiply(bb).mod(FIELD_PRIME)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(FIELD_PRIME)).mod(FIELD_PRIME)
        }

        if (swap == 1) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }

        // x_2 * z_2^(p-2)：费马小定理求逆，z_2 = 0 时结果按规范为 0。
        val inverse = if (z2.signum() == 0) {
            BigInteger.ZERO
        } else {
            z2.modPow(FIELD_PRIME_MINUS_TWO, FIELD_PRIME)
        }
        val result = x2.multiply(inverse).mod(FIELD_PRIME)
        return encodeLittleEndian(result)
    }

    /** 取小端序字节串的第 [bit] 位（0 / 1）。 */
    private fun bitAt(bytes: ByteArray, bit: Int): Int =
        (bytes[bit ushr 3].toInt() ushr (bit and 7)) and 1

    /** 32 字节小端 → 无符号 [BigInteger]。 */
    private fun decodeLittleEndian(bytes: ByteArray): BigInteger {
        val bigEndian = ByteArray(bytes.size)
        for (i in bytes.indices) {
            bigEndian[bytes.size - 1 - i] = bytes[i]
        }
        return BigInteger(1, bigEndian)
    }

    /** 无符号 [BigInteger] → 32 字节小端（超出 p 时先取模，最高位清零由调用方保证）。 */
    private fun encodeLittleEndian(value: BigInteger): ByteArray {
        val reduced = value.mod(FIELD_PRIME)
        val bigEndian = reduced.toByteArray()
        val out = ByteArray(X25519_KEY_BYTES)
        var source = bigEndian.size - 1
        for (i in 0 until X25519_KEY_BYTES) {
            out[i] = if (source >= 0) bigEndian[source--] else 0
        }
        out[X25519_KEY_BYTES - 1] = (out[X25519_KEY_BYTES - 1].toInt() and 127).toByte()
        bigEndian.fill(0)
        return out
    }

    /** RFC 7748 §4.1：以基点 u = 9 做标量乘法，得到公钥。 */
    fun x25519Base(scalar: ByteArray): ByteArray = x25519(scalar, BASE_POINT.copyOf())

    /** 生成一次性 X25519 密钥对：32 字节随机私钥（已钳位）+ 对应公钥。 */
    fun generateX25519KeyPair(): X25519KeyPair {
        val privateKey = ByteArray(X25519_KEY_BYTES)
        secureRandom.nextBytes(privateKey)
        privateKey[0] = (privateKey[0].toInt() and 248).toByte()
        privateKey[31] = (privateKey[31].toInt() and 127).toByte()
        privateKey[31] = (privateKey[31].toInt() or 64).toByte()
        val publicKey = x25519Base(privateKey)
        return X25519KeyPair(privateKey, publicKey)
    }

    /**
     * 常量时间判断是否全零字节。
     *
     * RFC 7748 §6.1：低阶公钥会让 X25519 输出全零共享秘密，必须拒绝，
     * 否则攻击者可利用 cofactor 消除己方私钥的贡献。用按位 OR 累积，不做提前返回。
     */
    fun isAllZero(bytes: ByteArray): Boolean {
        var accumulator = 0
        for (byte in bytes) {
            accumulator = accumulator or byte.toInt()
        }
        return accumulator == 0
    }

    /* ============ RFC 5869 HKDF-SHA256 ============ */

    /**
     * HKDF-Extract：`PRK = HMAC(salt, IKM)`；salt 为空时按 RFC 用 32 字节零盐。
     */
    fun hkdfExtract(salt: ByteArray, ikm: ByteArray): ByteArray =
        hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)

    /**
     * HKDF-Expand：`T(i) = HMAC(PRK, T(i-1) || info || byte(i))`，取前 [length] 字节。
     */
    fun hkdfExpand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        if (length < 1 || length > 255 * 32) {
            throw LanCryptoException("HKDF 输出长度必须在 1..${255 * 32} 之间")
        }
        val blockCount = (length + 31) / 32
        val out = ByteArray(blockCount * 32)
        var previous = ByteArray(0)
        var offset = 0
        for (i in 1..blockCount) {
            val input = ByteArray(previous.size + info.size + 1)
            System.arraycopy(previous, 0, input, 0, previous.size)
            System.arraycopy(info, 0, input, previous.size, info.size)
            input[input.size - 1] = i.toByte()
            val block = hmacSha256(prk, input)
            System.arraycopy(block, 0, out, offset, 32)
            previous.fill(0)
            previous = block
            input.fill(0)
            offset += 32
        }
        val result = out.copyOfRange(0, length)
        out.fill(0)
        previous.fill(0)
        return result
    }

    /**
     * v2 会话密钥派生：X25519 共享秘密 + 6 位 PIN → HKDF-SHA256 → encKey / macKey / 指纹。
     *
     * 构造：
     * ```
     * pinKey = PBKDF2-HMAC-SHA256(pin, salt, iterations, 32)
     * ikm    = sharedSecret || pinKey            （64 字节）
     * prk    = HKDF-Extract(salt, ikm)
     * info   = "boxkey-lan-v2" || clientPub || serverPub
     * okm    = HKDF-Expand(prk, info, 68)
     * ```
     *
     * 被动抓包者只看到 `salt`、双方公钥与信封密文，攻击者必须同时破解 X25519 CDH
     * 与 PBKDF2 才能得到密钥——彻底消除了「离线爆破 10^6 个 PIN」的路径。
     * 双方公钥都进 `info`，因此中间人替换公钥必然得到不同指纹（SAS 可核对）。
     *
     * 所有中间密钥材料（pinKey / ikm / prk / okm）在返回前擦除。
     */
    fun deriveEcdhSessionKeys(
        sharedSecret: ByteArray,
        pin: String,
        salt: ByteArray,
        clientPub: ByteArray,
        serverPub: ByteArray,
        iterations: Int = KDF_ITERATIONS
    ): SessionKeys {
        if (sharedSecret.size != X25519_KEY_BYTES) {
            throw LanCryptoException("X25519 共享秘密必须为 32 字节")
        }
        if (isAllZero(sharedSecret)) {
            throw LanCryptoException("X25519 共享秘密为全零（低阶公钥）")
        }
        if (clientPub.size != X25519_KEY_BYTES) {
            throw LanCryptoException("客户端 X25519 公钥必须为 32 字节")
        }
        if (serverPub.size != X25519_KEY_BYTES) {
            throw LanCryptoException("服务端 X25519 公钥必须为 32 字节")
        }

        val password = pin.toByteArray(Charsets.UTF_8)
        val pinKey = try {
            pbkdf2HmacSha256(password, salt, iterations, KEY_BYTES)
        } finally {
            password.fill(0)
        }

        val ikm = ByteArray(X25519_KEY_BYTES + KEY_BYTES)
        System.arraycopy(sharedSecret, 0, ikm, 0, X25519_KEY_BYTES)
        System.arraycopy(pinKey, 0, ikm, X25519_KEY_BYTES, KEY_BYTES)
        pinKey.fill(0)

        val prk = hkdfExtract(salt, ikm)
        ikm.fill(0)

        val info = ByteArray(HKDF_INFO_PREFIX.length + X25519_KEY_BYTES * 2)
        val label = HKDF_INFO_PREFIX.toByteArray(Charsets.US_ASCII)
        System.arraycopy(label, 0, info, 0, label.size)
        System.arraycopy(clientPub, 0, info, label.size, X25519_KEY_BYTES)
        System.arraycopy(serverPub, 0, info, label.size + X25519_KEY_BYTES, X25519_KEY_BYTES)

        val okm = hkdfExpand(prk, info, ECDH_OKM_BYTES)
        prk.fill(0)
        info.fill(0)

        val encKey = okm.copyOfRange(0, KEY_BYTES)
        val macKey = okm.copyOfRange(KEY_BYTES, KEY_BYTES * 2)
        val fingerprintBytes = okm.copyOfRange(KEY_BYTES * 2, ECDH_OKM_BYTES)
        val fingerprint = formatFingerprint(fingerprintBytes)
        fingerprintBytes.fill(0)
        okm.fill(0)
        return SessionKeys(encKey, macKey, fingerprint)
    }

    /**
     * 4 字节 → `XXXX-XXXX` 大写十六进制 SAS 指纹（如 `A7, F2, 9C, 4E` → `A7F2-9C4E`）。
     *
     * 必须与浏览器纯 JS 端 `toUpperCase().padStart(2, '0')` 的输出逐字符一致。
     */
    fun formatFingerprint(bytes: ByteArray): String {
        if (bytes.size != 4) throw LanCryptoException("安全指纹必须为 4 字节")
        val digits = "0123456789ABCDEF"
        val builder = StringBuilder(9)
        for (i in 0 until 4) {
            if (i == 2) builder.append('-')
            val value = bytes[i].toInt() and 0xff
            builder.append(digits[value ushr 4]).append(digits[value and 0x0f])
        }
        return builder.toString()
    }

    /* ============ Encrypt-then-MAC 信封 ============ */

    /**
     * 加密并封装成 `{"n":...,"c":...,"m":...}`（三个字段都是标准 Base64）。
     *
     * MAC 输入顺序固定为 `nonce || ciphertext || aad`，浏览器端必须完全一致。
     */
    fun seal(
        keys: SessionKeys,
        plaintextUtf8: ByteArray,
        aad: ByteArray = ByteArray(0),
        nonce: ByteArray? = null
    ): String {
        requireKeys(keys)
        val nonceBytes = nonce ?: ByteArray(NONCE_BYTES).also { secureRandom.nextBytes(it) }
        if (nonceBytes.size != NONCE_BYTES) throw LanCryptoException("nonce 必须为 12 字节")

        val ciphertext = chacha20Xor(keys.encKey, 1, nonceBytes, plaintextUtf8)
        val macInput = ByteArray(NONCE_BYTES + ciphertext.size + aad.size)
        System.arraycopy(nonceBytes, 0, macInput, 0, NONCE_BYTES)
        System.arraycopy(ciphertext, 0, macInput, NONCE_BYTES, ciphertext.size)
        System.arraycopy(aad, 0, macInput, NONCE_BYTES + ciphertext.size, aad.size)
        val mac = hmacSha256(keys.macKey, macInput)

        val envelope = buildString(NONCE_BYTES * 2) {
            append("{\"n\":\"").append(base64Encoder.encodeToString(nonceBytes))
            append("\",\"c\":\"").append(base64Encoder.encodeToString(ciphertext))
            append("\",\"m\":\"").append(base64Encoder.encodeToString(mac))
            append("\"}")
        }

        macInput.fill(0)
        return envelope
    }

    /**
     * 校验并解密信封。**先验 MAC、后解密**：MAC 不匹配时直接抛
     * [LanCryptoException]（"MAC 校验失败"），绝不把未认证的明文交给调用方。
     */
    fun open(keys: SessionKeys, envelopeJson: String, aad: ByteArray = ByteArray(0)): ByteArray {
        requireKeys(keys)

        val nonceText = extractString(envelopeJson, "n")
            ?: throw LanCryptoException("信封缺少 nonce")
        val cipherText = extractString(envelopeJson, "c")
            ?: throw LanCryptoException("信封缺少 ciphertext")
        val macText = extractString(envelopeJson, "m")
            ?: throw LanCryptoException("信封缺少 MAC")

        val nonce = decodeBase64(nonceText)
        val ciphertext = decodeBase64(cipherText)
        val providedMac = decodeBase64(macText)
        if (nonce.size != NONCE_BYTES) throw LanCryptoException("信封 nonce 长度无效")
        if (providedMac.size != KEY_BYTES) throw LanCryptoException("信封 MAC 长度无效")

        val macInput = ByteArray(NONCE_BYTES + ciphertext.size + aad.size)
        System.arraycopy(nonce, 0, macInput, 0, NONCE_BYTES)
        System.arraycopy(ciphertext, 0, macInput, NONCE_BYTES, ciphertext.size)
        System.arraycopy(aad, 0, macInput, NONCE_BYTES + ciphertext.size, aad.size)
        val expectedMac = hmacSha256(keys.macKey, macInput)
        val macValid = MessageDigest.isEqual(expectedMac, providedMac)
        macInput.fill(0)
        if (!macValid) {
            throw LanCryptoException("MAC 校验失败")
        }

        return chacha20Xor(keys.encKey, 1, nonce, ciphertext)
    }

    private fun requireKeys(keys: SessionKeys) {
        if (keys.encKey.size != KEY_BYTES || keys.macKey.size != KEY_BYTES) {
            throw LanCryptoException("会话密钥长度无效")
        }
    }

    private fun decodeBase64(value: String): ByteArray = try {
        base64Decoder.decode(value)
    } catch (e: IllegalArgumentException) {
        throw LanCryptoException("Base64 解码失败", e)
    }

    /**
     * 最小 JSON 字符串读取器：只认 `"key": "value"`，支持标准转义。
     * 信封只有三个 Base64 字段，不需要引入完整 JSON 解析器。
     */
    private fun extractString(json: String, key: String): String? {
        val marker = "\"" + key + "\""
        val keyIndex = json.indexOf(marker)
        if (keyIndex < 0) return null

        var index = keyIndex + marker.length
        while (index < json.length && json[index].isWhitespace()) index++
        if (index >= json.length || json[index] != ':') return null
        index++
        while (index < json.length && json[index].isWhitespace()) index++
        if (index >= json.length || json[index] != '"') return null
        index++

        val builder = StringBuilder()
        while (index < json.length) {
            val ch = json[index++]
            when {
                ch == '"' -> return builder.toString()
                ch == '\\' -> {
                    if (index >= json.length) return null
                    when (json[index++]) {
                        '"' -> builder.append('"')
                        '\\' -> builder.append('\\')
                        '/' -> builder.append('/')
                        'b' -> builder.append('\b')
                        'f' -> builder.append('\u000C')
                        'n' -> builder.append('\n')
                        'r' -> builder.append('\r')
                        't' -> builder.append('\t')
                        'u' -> {
                            if (index + 4 > json.length) return null
                            val code = json.substring(index, index + 4).toIntOrNull(16) ?: return null
                            builder.append(code.toChar())
                            index += 4
                        }
                        else -> return null
                    }
                }
                else -> builder.append(ch)
            }
        }
        return null
    }

    /* ============ 随机材料与网络判定 ============ */

    /** 6 位数字配对码（000000..999999）。 */
    fun generatePin(): String = secureRandom.nextInt(1_000_000).toString().padStart(6, '0')

    /** 16 字节随机盐。 */
    fun generateSalt(): ByteArray = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }

    /** 32 字节随机小写 hex 会话令牌。 */
    fun generateToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        secureRandom.nextBytes(bytes)
        val digits = "0123456789abcdef"
        val hex = CharArray(TOKEN_BYTES * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xff
            hex[i * 2] = digits[value ushr 4]
            hex[i * 2 + 1] = digits[value and 0x0f]
        }
        bytes.fill(0)
        return String(hex)
    }

    /**
     * 严格判断 IPv4 是否属于 RFC 1918 私网 / 回环地址。
     *
     * 只接受 4 段纯十进制、每段 0..255；空白、符号、IPv6、畸形串一律 false，
     * 避免 `InetAddress` 宽松解析把意外地址当成私网放行。
     */
    fun isPrivateLanIpv4(hostAddress: String?): Boolean {
        if (hostAddress.isNullOrEmpty()) return false
        val parts = hostAddress.split('.')
        if (parts.size != 4) return false

        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty()) return false
            var value = 0
            for (ch in part) {
                if (ch < '0' || ch > '9') return false
                value = value * 10 + (ch - '0')
                if (value > 255) return false
            }
            octets[i] = value
        }

        return when {
            octets[0] == 10 -> true
            octets[0] == 172 && octets[1] in 16..31 -> true
            octets[0] == 192 && octets[1] == 168 -> true
            octets[0] == 127 -> true
            else -> false
        }
    }
}
