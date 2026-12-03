package com.boxkey.vault.lan

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * 局域网传输密码学内核的纯 JVM 单测。
 *
 * 覆盖三类「一旦漂移就会让浏览器与手机无法互通」的协议事实：
 * 1. RFC 8439 ChaCha20 官方向量（block 与 XOR 逐字节）；
 * 2. PBKDF2-HMAC-SHA256 标准向量与密钥派生稳定性；
 * 3. Encrypt-then-MAC 信封的往返、篡改（密文 / MAC / nonce / AAD）与恒定失败路径。
 */
class LanCryptoTest {

    private val keys: SessionKeys = LanCrypto.deriveSessionKeys(
        pin = "123456",
        salt = ByteArray(16) { (it + 1).toByte() },
        iterations = 1_000
    )

    /* ============ RFC 8439 ChaCha20 ============ */

    @Test
    fun `RFC 8439 2_3_2 block 官方向量逐字节匹配`() {
        val key = hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f")
        val nonce = hex("000000090000004a00000000")
        val expected = hex(
            "10f1e7e4d13b5915500fdd1fa32071c4" +
                "c7d1f4c733c068030422aa9ac3d46c4e" +
                "d2826446079faa0914c2d705d98b02a2" +
                "b5129cd1de164eb9cbd083e8a2503c4e"
        )
        assertArrayEquals(expected, LanCrypto.chacha20Block(key, 1, nonce))
    }

    @Test
    fun `RFC 8439 2_4_2 加密官方向量逐字节匹配`() {
        val key = hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f")
        val nonce = hex("000000000000004a00000000")
        val plaintext = ("Ladies and Gentlemen of the class of '99: If I could offer you only one tip " +
            "for the future, sunscreen would be it.").toByteArray(Charsets.UTF_8)
        val expected = hex(
            "6e2e359a2568f98041ba0728dd0d6981" +
                "e97e7aec1d4360c20a27afccfd9fae0b" +
                "f91b65c5524733ab8f593dabcd62b357" +
                "1639d624e65152ab8f530c359f0861d8" +
                "07ca0dbf500d6a6156a38e088a22b65e" +
                "52bc514d16ccf806818ce91ab7793736" +
                "5af90bbf74a35be6b40b8eedf2785e42" +
                "874d"
        )
        val ciphertext = LanCrypto.chacha20Xor(key, 1, nonce, plaintext)
        assertArrayEquals(expected, ciphertext)
        assertArrayEquals(plaintext, LanCrypto.chacha20Xor(key, 1, nonce, ciphertext))
    }

    @Test
    fun `空输入 XOR 返回空数组`() {
        val key = ByteArray(32) { it.toByte() }
        val nonce = ByteArray(12) { it.toByte() }
        assertArrayEquals(ByteArray(0), LanCrypto.chacha20Xor(key, 1, nonce, ByteArray(0)))
    }

    @Test
    fun `跨多个 64 字节块的 counter 递增可逆`() {
        val key = ByteArray(32) { (it * 3).toByte() }
        val nonce = ByteArray(12) { (it * 5).toByte() }
        val plaintext = ByteArray(257) { (it * 7).toByte() }
        val ciphertext = LanCrypto.chacha20Xor(key, 7, nonce, plaintext)
        assertEquals(plaintext.size, ciphertext.size)
        assertFalse(plaintext.contentEquals(ciphertext))
        assertArrayEquals(plaintext, LanCrypto.chacha20Xor(key, 7, nonce, ciphertext))
    }

    @Test
    fun `ChaCha20 拒绝错误长度的密钥与 nonce`() {
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.chacha20Block(ByteArray(31), 1, ByteArray(12))
        }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.chacha20Block(ByteArray(32), 1, ByteArray(8))
        }
    }

    /* ============ HMAC / PBKDF2 ============ */

    @Test
    fun `HMAC-SHA256 RFC 4231 向量匹配`() {
        val expected = hex("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843")
        assertArrayEquals(
            expected,
            LanCrypto.hmacSha256(
                "Jefe".toByteArray(Charsets.UTF_8),
                "what do ya want for nothing?".toByteArray(Charsets.UTF_8)
            )
        )
    }

    @Test
    fun `PBKDF2-HMAC-SHA256 一轮迭代标准向量`() {
        val expected = hex("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b")
        assertArrayEquals(
            expected,
            LanCrypto.pbkdf2HmacSha256(
                "password".toByteArray(Charsets.UTF_8),
                "salt".toByteArray(Charsets.UTF_8),
                1,
                32
            )
        )
    }

    @Test
    fun `PBKDF2-HMAC-SHA256 两轮迭代标准向量`() {
        val expected = hex("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43")
        assertArrayEquals(
            expected,
            LanCrypto.pbkdf2HmacSha256(
                "password".toByteArray(Charsets.UTF_8),
                "salt".toByteArray(Charsets.UTF_8),
                2,
                32
            )
        )
    }

    @Test
    fun `PBKDF2-HMAC-SHA256 4096 轮迭代标准向量`() {
        val expected = hex("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a")
        assertArrayEquals(
            expected,
            LanCrypto.pbkdf2HmacSha256(
                "password".toByteArray(Charsets.UTF_8),
                "salt".toByteArray(Charsets.UTF_8),
                4096,
                32
            )
        )
    }

    @Test
    fun `PBKDF2-HMAC-SHA256 双 block 64 字节向量`() {
        val expected = hex(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc" +
                "49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783"
        )
        assertArrayEquals(
            expected,
            LanCrypto.pbkdf2HmacSha256(
                "passwd".toByteArray(Charsets.UTF_8),
                "salt".toByteArray(Charsets.UTF_8),
                1,
                64
            )
        )
    }

    @Test
    fun `PBKDF2 拒绝非法参数`() {
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.pbkdf2HmacSha256(byteArrayOf(1), byteArrayOf(2), 0, 32)
        }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.pbkdf2HmacSha256(byteArrayOf(1), byteArrayOf(2), 1, 0)
        }
    }

    /* ============ 会话密钥 ============ */

    @Test
    fun `同一 PIN 与盐派生稳定可复现`() {
        val salt = ByteArray(16) { (it * 11).toByte() }
        val first = LanCrypto.deriveSessionKeys("246810", salt, 500)
        val second = LanCrypto.deriveSessionKeys("246810", salt, 500)
        try {
            assertArrayEquals(first.encKey, second.encKey)
            assertArrayEquals(first.macKey, second.macKey)
            assertEquals(32, first.encKey.size)
            assertEquals(32, first.macKey.size)
        } finally {
            first.zero()
            second.zero()
        }
    }

    @Test
    fun `不同 PIN 派生不同密钥`() {
        val salt = ByteArray(16) { (it * 13).toByte() }
        val first = LanCrypto.deriveSessionKeys("111111", salt, 500)
        val second = LanCrypto.deriveSessionKeys("222222", salt, 500)
        try {
            assertFalse(first.encKey.contentEquals(second.encKey))
            assertFalse(first.macKey.contentEquals(second.macKey))
        } finally {
            first.zero()
            second.zero()
        }
    }

    @Test
    fun `zero 彻底清零两份密钥`() {
        val salt = ByteArray(16) { (it * 17).toByte() }
        val target = LanCrypto.deriveSessionKeys("135790", salt, 500)
        assertTrue(target.encKey.any { it != 0.toByte() })
        target.zero()
        assertArrayEquals(ByteArray(32), target.encKey)
        assertArrayEquals(ByteArray(32), target.macKey)
    }

    @Test
    fun `KDF 迭代次数固定为五万`() {
        assertEquals(50_000, LanCrypto.KDF_ITERATIONS)
        assertEquals(12, LanCrypto.NONCE_BYTES)
        assertEquals(32, LanCrypto.KEY_BYTES)
        assertEquals(32, LanCrypto.X25519_KEY_BYTES)
    }

    /* ============ Encrypt-then-MAC 信封 ============ */

    @Test
    fun `中文与表情符完整往返`() {
        val plaintext = "绝密口令：Tr0ub4dor&3 🔐 中文密文往返，一个字节都不能少。"
        val aad = "vault:token".toByteArray(Charsets.UTF_8)
        val envelope = LanCrypto.seal(keys, plaintext.toByteArray(Charsets.UTF_8), aad)
        assertArrayEquals(plaintext.toByteArray(Charsets.UTF_8), LanCrypto.open(keys, envelope, aad))
    }

    @Test
    fun `大 JSON 载荷完整往返`() {
        val builder = StringBuilder("{\"账号\":[")
        for (i in 0 until 2_000) {
            if (i > 0) builder.append(',')
            builder.append("{\"标题\":\"条目").append(i)
                .append("\",\"密码\":\"p@ss-").append(i).append("-机密🔑\"}")
        }
        builder.append("]}")
        val plaintext = builder.toString().toByteArray(Charsets.UTF_8)
        assertTrue(plaintext.size > 60_000)
        val envelope = LanCrypto.seal(keys, plaintext)
        assertArrayEquals(plaintext, LanCrypto.open(keys, envelope))
    }

    @Test
    fun `指定 nonce 时信封逐字节确定且字段结构正确`() {
        val nonce = ByteArray(12) { (it * 9 + 3).toByte() }
        val aad = "pair".toByteArray(Charsets.UTF_8)
        val plaintext = "{\"hello\":\"boxkey\"}".toByteArray(Charsets.UTF_8)
        val first = LanCrypto.seal(keys, plaintext, aad, nonce)
        val second = LanCrypto.seal(keys, plaintext, aad, nonce)
        assertEquals(first, second)

        val json = JSONObject(first)
        assertEquals(12, Base64.getDecoder().decode(json.getString("n")).size)
        assertEquals(32, Base64.getDecoder().decode(json.getString("m")).size)
        assertTrue(Base64.getDecoder().decode(json.getString("c")).isNotEmpty())
    }

    @Test
    fun `随机 nonce 让同一明文每次信封不同`() {
        val plaintext = "same-plaintext".toByteArray(Charsets.UTF_8)
        val first = JSONObject(LanCrypto.seal(keys, plaintext))
        val second = JSONObject(LanCrypto.seal(keys, plaintext))
        assertNotEquals(first.getString("n"), second.getString("n"))
        assertNotEquals(first.getString("c"), second.getString("c"))
        assertNotEquals(first.getString("m"), second.getString("m"))
    }

    @Test
    fun `密文翻转一位触发 MAC 校验失败`() {
        val aad = "aad".toByteArray(Charsets.UTF_8)
        val envelope = LanCrypto.seal(keys, "tamper-me".toByteArray(Charsets.UTF_8), aad)
        assertMacFailure {
            LanCrypto.open(keys, mutateField(envelope, "c") { it[2] = flipBit(it[2]) }, aad)
        }
    }

    @Test
    fun `MAC 翻转一位触发校验失败`() {
        val aad = "aad".toByteArray(Charsets.UTF_8)
        val envelope = LanCrypto.seal(keys, "tamper-me".toByteArray(Charsets.UTF_8), aad)
        assertMacFailure {
            LanCrypto.open(keys, mutateField(envelope, "m") { it[5] = flipBit(it[5]) }, aad)
        }
    }

    @Test
    fun `nonce 翻转一位触发校验失败`() {
        val aad = "aad".toByteArray(Charsets.UTF_8)
        val envelope = LanCrypto.seal(keys, "tamper-me".toByteArray(Charsets.UTF_8), aad)
        assertMacFailure {
            LanCrypto.open(keys, mutateField(envelope, "n") { it[0] = flipBit(it[0]) }, aad)
        }
    }

    @Test
    fun `AAD 不一致触发校验失败`() {
        val envelope = LanCrypto.seal(
            keys,
            "bound".toByteArray(Charsets.UTF_8),
            "/api/vault:token-a".toByteArray(Charsets.UTF_8)
        )
        assertMacFailure {
            LanCrypto.open(
                keys,
                envelope,
                "/api/vault:token-b".toByteArray(Charsets.UTF_8)
            )
        }
    }

    @Test
    fun `错误 PIN 派生出的密钥无法解密`() {
        val salt = ByteArray(16) { (it + 1).toByte() }
        val wrongKeys = LanCrypto.deriveSessionKeys("654321", salt, 1_000)
        val envelope = LanCrypto.seal(keys, "secret".toByteArray(Charsets.UTF_8), "aad".toByteArray())
        try {
            assertMacFailure { LanCrypto.open(wrongKeys, envelope, "aad".toByteArray()) }
        } finally {
            wrongKeys.zero()
        }
    }

    @Test
    fun `缺失字段与非法 Base64 都抛出协议异常`() {
        val missing = assertThrows(LanCryptoException::class.java) {
            LanCrypto.open(keys, "{}")
        }
        assertTrue(missing.message.orEmpty().contains("缺少"))

        val badBase64 = assertThrows(LanCryptoException::class.java) {
            LanCrypto.open(keys, """{"n":"!!!","c":"","m":""}""")
        }
        assertTrue(badBase64.message.orEmpty().contains("Base64"))

        val badNonceLength = assertThrows(LanCryptoException::class.java) {
            LanCrypto.open(
                keys,
                """{"n":"${Base64.getEncoder().encodeToString(ByteArray(11))}","c":"","m":""}"""
            )
        }
        assertTrue(badNonceLength.message.orEmpty().contains("nonce"))

        val badMacLength = assertThrows(LanCryptoException::class.java) {
            LanCrypto.open(
                keys,
                """{"n":"${Base64.getEncoder().encodeToString(ByteArray(12))}","c":"","m":"${Base64.getEncoder().encodeToString(ByteArray(31))}"}"""
            )
        }
        assertTrue(badMacLength.message.orEmpty().contains("MAC"))
    }

    /* ============ RFC 7748 X25519 ============ */

    @Test
    fun `RFC 7748 5_2 X25519 标量乘法官方向量一逐字节匹配`() {
        val scalar = hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4")
        val uCoord = hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
        val expected = hex("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552")
        assertArrayEquals(expected, LanCrypto.x25519(scalar, uCoord))
    }

    @Test
    fun `RFC 7748 5_2 X25519 标量乘法官方向量二逐字节匹配`() {
        val scalar = hex("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d")
        val uCoord = hex("e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493")
        val expected = hex("95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957")
        assertArrayEquals(expected, LanCrypto.x25519(scalar, uCoord))
    }

    @Test
    fun `RFC 7748 6_1 Alice 与 Bob 的 DH 共享秘密一致`() {
        val alicePrivate = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val alicePublic = hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
        val bobPrivate = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val bobPublic = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
        val shared = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")

        assertArrayEquals(alicePublic, LanCrypto.x25519Base(alicePrivate))
        assertArrayEquals(bobPublic, LanCrypto.x25519Base(bobPrivate))
        assertArrayEquals(shared, LanCrypto.x25519(alicePrivate, bobPublic))
        assertArrayEquals(shared, LanCrypto.x25519(bobPrivate, alicePublic))
    }

    @Test
    fun `X25519 低阶公钥全部产出全零共享秘密并可被拒绝`() {
        // RFC 7748 §6.1：低阶点会让任意标量的标量乘法塌缩到无穷远点，输出全零。
        // u = 0 / u = 1 是 order 1 与 order 2；后两个是 curve25519 order 8 与 order 4 代表。
        val lowOrderPoints = listOf(
            hex("0000000000000000000000000000000000000000000000000000000000000000"),
            hex("0100000000000000000000000000000000000000000000000000000000000000"),
            hex("e0eb7a7c3b41b8ae1656e3faf19fc46ada098deb9c32b1fd866205165f49b800"),
            hex("5f9c95bca3508c24b1d0b1559c83ef5b04445cc4581c8e86d8224eddd09f1157"),
            // 非规范编码 p-1 / p / p+1：RFC 要求先掩最高位再按 mod p 处理，
            // 三者分别等价于 order 4 点、0、1，共享秘密同样为全零。
            hex("ecffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f"),
            hex("edffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f"),
            hex("eeffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f")
        )
        for (point in lowOrderPoints) {
            assertEquals(32, point.size)
            val shared = LanCrypto.x25519(
                hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"),
                point
            )
            assertTrue("低阶点必须产出全零共享秘密", LanCrypto.isAllZero(shared))
        }
    }

    @Test
    fun `isAllZero 与随机公钥判定正确`() {
        assertTrue(LanCrypto.isAllZero(ByteArray(32)))
        assertTrue(LanCrypto.isAllZero(ByteArray(0)))
        assertFalse(LanCrypto.isAllZero(ByteArray(32) { 1 }))
        val lastOnly = ByteArray(32).also { it[31] = 1 }
        assertFalse(LanCrypto.isAllZero(lastOnly))
    }

    @Test
    fun `X25519 拒绝错误长度的标量与 u 坐标`() {
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.x25519(ByteArray(31), ByteArray(32))
        }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.x25519(ByteArray(32), ByteArray(33))
        }
    }

    @Test
    fun `generateX25519KeyPair 生成合法密钥对且每次不同`() {
        val first = LanCrypto.generateX25519KeyPair()
        val second = LanCrypto.generateX25519KeyPair()
        assertEquals(32, first.privateKey.size)
        assertEquals(32, first.publicKey.size)
        assertArrayEquals(LanCrypto.x25519Base(first.privateKey), first.publicKey)
        assertFalse(first.publicKey.contentEquals(second.publicKey))
        // RFC 7748 §5 钳位后首位低 3 位必为 0、末字节最高位必为 0 且次高位必为 1
        assertEquals(0, first.privateKey[0].toInt() and 7)
        assertEquals(0, first.privateKey[31].toInt() and 128)
        assertEquals(64, first.privateKey[31].toInt() and 64)
        first.zero()
        second.zero()
        assertArrayEquals(ByteArray(32), first.privateKey)
    }

    /* ============ RFC 5869 HKDF-SHA256 ============ */

    @Test
    fun `RFC 5869 A_1 HKDF-SHA256 官方测试向量`() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = hex("000102030405060708090a0b0c")
        val info = hex("f0f1f2f3f4f5f6f7f8f9")
        val expectedPrk = hex("077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5")
        val expectedOkm = hex(
            "3cb25f25faacd57a90434f64d0362f2a" +
                "2d2d0a90cf1a5a4c5db02d56ecc4c5bf" +
                "34007208d5b887185865"
        )

        val prk = LanCrypto.hkdfExtract(salt, ikm)
        assertArrayEquals(expectedPrk, prk)
        assertArrayEquals(expectedOkm, LanCrypto.hkdfExpand(prk, info, 42))
    }

    @Test
    fun `RFC 5869 A_3 HKDF-SHA256 空盐与空 info 向量`() {
        val ikm = ByteArray(22) { 0x0b }
        val expectedPrk = hex("19ef24a32c717b167f33a91d6f648bdf96596776afdb6377ac434c1c293ccb04")
        val expectedOkm = hex(
            "8da4e775a563c18f715f802a063c5a31" +
                "b8a11f5c5ee1879ec3454e5f3c738d2d" +
                "9d201395faa4b61a96c8"
        )
        val prk = LanCrypto.hkdfExtract(ByteArray(0), ikm)
        assertArrayEquals(expectedPrk, prk)
        assertArrayEquals(expectedOkm, LanCrypto.hkdfExpand(prk, ByteArray(0), 42))
    }

    @Test
    fun `HKDF-Expand 拒绝非法输出长度`() {
        val prk = ByteArray(32) { 7 }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.hkdfExpand(prk, ByteArray(0), 0)
        }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.hkdfExpand(prk, ByteArray(0), 255 * 32 + 1)
        }
        // 边界值必须可用
        assertEquals(255 * 32, LanCrypto.hkdfExpand(prk, ByteArray(0), 255 * 32).size)
        assertEquals(1, LanCrypto.hkdfExpand(prk, ByteArray(0), 1).size)
    }

    /* ============ v2 ECDH + PIN 会话密钥 ============ */

    @Test
    fun `deriveEcdhSessionKeys 双方派生逐字节一致`() {
        val alice = LanCrypto.generateX25519KeyPair()
        val bob = LanCrypto.generateX25519KeyPair()
        val salt = ByteArray(16) { (it * 7 + 1).toByte() }
        val pin = "482913"
        try {
            val aliceShared = LanCrypto.x25519(alice.privateKey, bob.publicKey)
            val bobShared = LanCrypto.x25519(bob.privateKey, alice.publicKey)

            val aliceKeys = LanCrypto.deriveEcdhSessionKeys(
                sharedSecret = aliceShared,
                pin = pin,
                salt = salt,
                clientPub = alice.publicKey,
                serverPub = bob.publicKey,
                iterations = 500
            )
            val bobKeys = LanCrypto.deriveEcdhSessionKeys(
                sharedSecret = bobShared,
                pin = pin,
                salt = salt,
                clientPub = alice.publicKey,
                serverPub = bob.publicKey,
                iterations = 500
            )
            aliceShared.fill(0)
            bobShared.fill(0)
            try {
                assertArrayEquals(aliceKeys.encKey, bobKeys.encKey)
                assertArrayEquals(aliceKeys.macKey, bobKeys.macKey)
                assertEquals(aliceKeys.fingerprint, bobKeys.fingerprint)
                assertEquals(32, aliceKeys.encKey.size)
                assertEquals(32, aliceKeys.macKey.size)
                // 形如 A7F2-9C4E：9 字符、大写十六进制 + 中间连字符
                assertEquals(9, aliceKeys.fingerprint.length)
                assertEquals('-', aliceKeys.fingerprint[4])
                assertTrue(
                    aliceKeys.fingerprint,
                    aliceKeys.fingerprint
                        .filterIndexed { index, _ -> index != 4 }
                        .all { it in '0'..'9' || it in 'A'..'F' }
                )
            } finally {
                aliceKeys.zero()
                bobKeys.zero()
            }
        } finally {
            alice.zero()
            bob.zero()
        }
    }

    @Test
    fun `deriveEcdhSessionKeys 错误 PIN 派生不同密钥与不同指纹`() {
        val alice = LanCrypto.generateX25519KeyPair()
        val bob = LanCrypto.generateX25519KeyPair()
        val salt = ByteArray(16) { (it * 5 + 3).toByte() }
        try {
            val shared = LanCrypto.x25519(alice.privateKey, bob.publicKey)
            val correct = LanCrypto.deriveEcdhSessionKeys(
                shared, "111111", salt, alice.publicKey, bob.publicKey, 500
            )
            val wrong = LanCrypto.deriveEcdhSessionKeys(
                shared, "222222", salt, alice.publicKey, bob.publicKey, 500
            )
            shared.fill(0)
            try {
                assertFalse(correct.encKey.contentEquals(wrong.encKey))
                assertFalse(correct.macKey.contentEquals(wrong.macKey))
                assertNotEquals(correct.fingerprint, wrong.fingerprint)
            } finally {
                correct.zero()
                wrong.zero()
            }
        } finally {
            alice.zero()
            bob.zero()
        }
    }

    @Test
    fun `deriveEcdhSessionKeys 错误公钥派生不同密钥与不同指纹`() {
        val alice = LanCrypto.generateX25519KeyPair()
        val bob = LanCrypto.generateX25519KeyPair()
        val impostor = LanCrypto.generateX25519KeyPair()
        val salt = ByteArray(16) { (it * 3 + 2).toByte() }
        try {
            // 同一份共享秘密，但 info 中的公钥绑定不同 → 必然不同
            val shared = LanCrypto.x25519(alice.privateKey, bob.publicKey)
            val genuine = LanCrypto.deriveEcdhSessionKeys(
                shared, "482913", salt, alice.publicKey, bob.publicKey, 500
            )
            val tampered = LanCrypto.deriveEcdhSessionKeys(
                shared, "482913", salt, impostor.publicKey, bob.publicKey, 500
            )
            shared.fill(0)
            try {
                assertFalse(genuine.encKey.contentEquals(tampered.encKey))
                assertFalse(genuine.macKey.contentEquals(tampered.macKey))
                assertNotEquals(genuine.fingerprint, tampered.fingerprint)
            } finally {
                genuine.zero()
                tampered.zero()
            }
        } finally {
            alice.zero()
            bob.zero()
            impostor.zero()
        }
    }

    @Test
    fun `deriveEcdhSessionKeys 拒绝全零共享秘密与非法长度`() {
        val pub = ByteArray(32) { 9 }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.deriveEcdhSessionKeys(
                ByteArray(32), "123456", ByteArray(16), pub, pub, 1
            )
        }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.deriveEcdhSessionKeys(
                ByteArray(31) { 1 }, "123456", ByteArray(16), pub, pub, 1
            )
        }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.deriveEcdhSessionKeys(
                ByteArray(32) { 1 }, "123456", ByteArray(16), ByteArray(31), pub, 1
            )
        }
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.deriveEcdhSessionKeys(
                ByteArray(32) { 1 }, "123456", ByteArray(16), pub, ByteArray(33), 1
            )
        }
    }

    @Test
    fun `formatFingerprint 输出大写 XXXX-XXXX`() {
        val bytes = byteArrayOf(0xA7.toByte(), 0xF2.toByte(), 0x9C.toByte(), 0x4E.toByte())
        assertEquals("A7F2-9C4E", LanCrypto.formatFingerprint(bytes))
        assertEquals("0000-0000", LanCrypto.formatFingerprint(ByteArray(4)))
        assertEquals("000F-00A0", LanCrypto.formatFingerprint(byteArrayOf(0, 0x0F, 0, 0xA0.toByte())))
        assertThrows(LanCryptoException::class.java) {
            LanCrypto.formatFingerprint(ByteArray(3))
        }
    }

    @Test
    fun `v1 SessionKeys 默认指纹为空串以保持源码兼容`() {
        val legacy = LanCrypto.deriveSessionKeys("123456", ByteArray(16), 1)
        try {
            assertEquals("", legacy.fingerprint)
        } finally {
            legacy.zero()
        }
    }

    /* ============ 私网地址判定 ============ */

    @Test
    fun `私网与回环 IPv4 全部放行`() {
        val allowed = listOf(
            "10.0.0.1",
            "10.255.255.255",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.2",
            "127.0.0.1"
        )
        for (address in allowed) {
            assertTrue(address, LanCrypto.isPrivateLanIpv4(address))
        }
    }

    @Test
    fun `公网 链路本地 畸形串与 IPv6 全部拒绝`() {
        val denied = listOf(
            "172.15.0.1",
            "172.32.0.1",
            "8.8.8.8",
            "169.254.1.1",
            "0.0.0.0",
            "::1",
            "",
            "999.1.1.1",
            "192.168.1",
            "192.168.1.1.1",
            " 192.168.1.1",
            "192.168.1.1 ",
            "192.168.1.a",
            "192.168.1.-1"
        )
        for (address in denied) {
            assertFalse(address, LanCrypto.isPrivateLanIpv4(address))
        }
        assertFalse(LanCrypto.isPrivateLanIpv4(null))
    }

    /* ============ 随机材料 ============ */

    @Test
    fun `配对码恒为六位数字`() {
        repeat(200) {
            val pin = LanCrypto.generatePin()
            assertEquals(6, pin.length)
            assertTrue(pin, pin.all { it in '0'..'9' })
        }
    }

    @Test
    fun `盐为十六字节且每次不同`() {
        val first = LanCrypto.generateSalt()
        val second = LanCrypto.generateSalt()
        assertEquals(16, first.size)
        assertEquals(16, second.size)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun `令牌为六十四位小写十六进制`() {
        val first = LanCrypto.generateToken()
        val second = LanCrypto.generateToken()
        assertEquals(64, first.length)
        assertTrue(first.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(first, second)
    }

    /* ============ 辅助 ============ */

    private fun assertMacFailure(block: () -> Unit) {
        val error = assertThrows(LanCryptoException::class.java) { block() }
        assertEquals("MAC 校验失败", error.message)
    }

    private fun mutateField(
        envelope: String,
        field: String,
        mutate: (ByteArray) -> Unit
    ): String {
        val json = JSONObject(envelope)
        val raw = Base64.getDecoder().decode(json.getString(field))
        mutate(raw)
        json.put(field, Base64.getEncoder().encodeToString(raw))
        return json.toString()
    }

    private fun flipBit(value: Byte): Byte =
        (value.toInt() xor 0x01).toByte()

    private fun hex(text: String): ByteArray {
        val clean = text.replace(" ", "").replace("\n", "").trim()
        require(clean.length % 2 == 0) { "hex length must be even" }
        return ByteArray(clean.length / 2) { index ->
            clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
