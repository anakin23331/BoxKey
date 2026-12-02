package com.boxkey.vault.lan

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
class SessionKeys(val encKey: ByteArray, val macKey: ByteArray) {
    /** 主动擦除密钥材料；调用后该实例不可再用于加解密。 */
    fun zero() {
        encKey.fill(0)
        macKey.fill(0)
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
    const val KDF_ITERATIONS: Int = 20_000

    /** RFC 8439 nonce 长度（96 bit）。 */
    const val NONCE_BYTES: Int = 12

    /** ChaCha20 / HMAC 会话密钥长度（256 bit）。 */
    const val KEY_BYTES: Int = 32

    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val SALT_BYTES = 16
    private const val TOKEN_BYTES = 32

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
