package com.boxkey.vault.vault

import com.boxkey.vault.crypto.Kdf
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

/**
 * `.boxkey` 信封往返（ADR-003 / ADR-008）。
 *
 * 本测试存在的唯一理由：**证明新增的自动备份没有破坏既有产物与恢复流程**。
 * 特别是「自动备份用库内盐 + 解锁时的 KEK 加密」这份产物，必须能在另一台设备上
 * 只用「文件 + 主密码」解开 —— 拿不到这条结论，自动备份就是不可信的功能。
 */
class BackupEnvelopeTest {

    private val payload =
        """{"format":"boxkey-backup","schemaVersion":1,"accounts":[{"title":"测试账号","password":"p@ss w0rd"}],"prompts":[]}"""
            .toByteArray(Charsets.UTF_8)

    private val password = "correct horse battery staple".toCharArray()

    /** 模拟库内 KDF 参数（VaultMeta 里的盐）。 */
    private val vaultSalt = ByteArray(16) { (it + 1).toByte() }

    // ---------- 手动路径（原有行为，必须一字不变） ----------

    @Test
    fun `手动导出路径可以往返`() {
        val salt = ByteArray(16) { (it * 7).toByte() }
        val env = BackupEnvelope.sealWithPassword(payload, password, salt, ITERATIONS_FAST)
        assertArrayEquals(payload, BackupEnvelope.openWithPassword(env, password))
    }

    @Test
    fun `信封字段与 ADR-003 定义一致`() {
        val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
        assertEquals("boxkey-backup", env.getString("format"))
        assertEquals(1, env.getInt("version"))
        assertEquals("AES-256-GCM", env.getString("cipher"))
        // 注意：信封里存的是 JCE 算法名（PBKDF2WithHmacSHA256），而 ADR-003 正文写的是
        // 人类可读的 PBKDF2-HMAC-SHA256 —— 该字段是描述性的、导入时不参与运算，
        // 属于文档措辞与实现的差异，历史文件一直是这个值，故在此固定既有行为。
        assertEquals(Kdf.ALGO, env.getJSONObject("kdf").getString("algo"))
        assertEquals(ITERATIONS_FAST, env.getJSONObject("kdf").getInt("iterations"))
        // 盐 / nonce / 密文都必须是合法 base64
        Base64.getDecoder().decode(env.getJSONObject("kdf").getString("salt"))
        assertEquals(12, Base64.getDecoder().decode(env.getString("nonce")).size)
        assertTrue(Base64.getDecoder().decode(env.getString("ciphertext")).isNotEmpty())
    }

    // ---------- 自动路径（ADR-008 新增） ----------

    @Test
    fun `自动备份产物可以用主密码在别的设备上恢复`() {
        // 解锁时：主密码 + 库内盐 → KEK
        val kek = Kdf.deriveKek(password, vaultSalt, Kdf.ITERATIONS)
        // 自动备份：直接用 KEK 封装，盐复用库内参数
        val env = BackupEnvelope.seal(payload, kek, vaultSalt, Kdf.ITERATIONS)

        // 换一台设备：只有这个文件 + 主密码（没有 KEK、没有本机 Keystore）
        assertArrayEquals(payload, BackupEnvelope.openWithPassword(env, password))
    }

    @Test
    fun `自动备份产物带着库内 KDF 参数`() {
        val kek = Kdf.deriveKek(password, vaultSalt, ITERATIONS_FAST)
        val env = BackupEnvelope.seal(payload, kek, vaultSalt, ITERATIONS_FAST)
        val (salt, iterations) = BackupEnvelope.kdfOf(env)
        assertArrayEquals(vaultSalt, salt)
        assertEquals(ITERATIONS_FAST, iterations)
    }

    @Test
    fun `自动备份复用同一个盐时 nonce 仍每次不同`() {
        val kek = Kdf.deriveKek(password, vaultSalt, ITERATIONS_FAST)
        val a = JSONObject(BackupEnvelope.seal(payload, kek, vaultSalt, ITERATIONS_FAST)).getString("nonce")
        val b = JSONObject(BackupEnvelope.seal(payload, kek, vaultSalt, ITERATIONS_FAST)).getString("nonce")
        assertNotEquals("复用盐不代表可以复用 GCM nonce", a, b)
    }

    // ---------- 失败路径 ----------

    @Test
    fun `密码错误抛 WrongPasswordException`() {
        val env = BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST)
        try {
            BackupEnvelope.openWithPassword(env, "wrong password".toCharArray())
            fail("错误密码必须抛异常")
        } catch (e: BackupEnvelope.WrongPasswordException) {
            // 期望
        }
    }

    @Test
    fun `密文被篡改必须抛异常_GCM 完整性`() {
        val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
        val ct = Base64.getDecoder().decode(env.getString("ciphertext"))
        ct[0] = (ct[0].toInt() xor 0x01).toByte()
        env.put("ciphertext", Base64.getEncoder().encodeToString(ct))
        try {
            BackupEnvelope.openWithPassword(env.toString(), password)
            fail("密文被篡改必须抛异常")
        } catch (e: BackupEnvelope.WrongPasswordException) {
            // 期望
        }
    }

    @Test
    fun `非备份文件抛 BadFormatException`() {
        for (bad in listOf("{}", "not json at all", """{"format":"something-else","version":1}""")) {
            try {
                BackupEnvelope.openWithPassword(bad, password)
                fail("应拒绝：$bad")
            } catch (e: BackupEnvelope.BadFormatException) {
                // 期望
            }
        }
    }

    @Test
    fun `版本过新给出明确提示`() {
        val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
        env.put("version", 2)
        try {
            BackupEnvelope.openWithPassword(env.toString(), password)
            fail("版本过新必须拒绝")
        } catch (e: BackupEnvelope.BadFormatException) {
            assertTrue("提示里应带版本号", e.message!!.contains("v2"))
        }
    }

    @Test
    fun `缺字段的信封被拒绝而不是崩溃`() {
        val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
        env.remove("nonce")
        try {
            BackupEnvelope.openWithPassword(env.toString(), password)
            fail("缺 nonce 必须拒绝")
        } catch (e: BackupEnvelope.BadFormatException) {
            assertTrue(e.message!!.contains("nonce"))
        }
    }

    // ---------- 安全边界（S1A：不可信信封必须被快速拒绝） ----------

    @Test
    fun `迭代次数超上限立即拒绝而不是卡死 CPU`() {
        for (bad in listOf(Int.MAX_VALUE, 10_000_000, BackupEnvelope.MAX_ITERATIONS + 1)) {
            val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
            env.getJSONObject("kdf").put("iterations", bad)
            val startedAt = System.nanoTime()
            assertBadFormat(env, "迭代次数")
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            // 若校验发生在 PBKDF2 之后，Int.MAX_VALUE 这档会让测试直接挂死；1 秒只是宽松底线
            assertTrue("iterations=$bad 必须在校验阶段被拒绝，实际耗时 ${elapsedMs}ms", elapsedMs < 2_000)
        }
    }

    @Test
    fun `迭代次数过低被拒绝`() {
        for (bad in listOf(0, 100, BackupEnvelope.MIN_ITERATIONS - 1)) {
            val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
            env.getJSONObject("kdf").put("iterations", bad)
            assertBadFormat(env, "迭代次数")
        }
    }

    @Test
    fun `nonce 长度非 12 字节被拒绝`() {
        for (size in listOf(4, 16)) {
            val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
            env.put("nonce", b64(ByteArray(size) { it.toByte() }))
            assertBadFormat(env, "nonce")
        }
    }

    @Test
    fun `盐长度超出 8 到 64 字节被拒绝`() {
        for (size in listOf(4, 128)) {
            val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
            env.getJSONObject("kdf").put("salt", b64(ByteArray(size) { (it + 1).toByte() }))
            assertBadFormat(env, "盐")
        }
    }

    @Test
    fun `未知加密算法或未知 KDF 算法被拒绝`() {
        val badCipher = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
        badCipher.put("cipher", "AES-128-CBC")
        assertBadFormat(badCipher, "加密算法")

        for (algo in listOf("PBKDF2WithHmacSHA1", "scrypt", "argon2id")) {
            val badKdf = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
            badKdf.getJSONObject("kdf").put("algo", algo)
            assertBadFormat(badKdf, "KDF")
        }
    }

    @Test
    fun `密文短于 16 字节缺 GCM tag 被拒绝`() {
        for (size in listOf(0, 4, 15)) {
            val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
            env.put("ciphertext", b64(ByteArray(size) { (it + 1).toByte() }))
            assertBadFormat(env, "密文")
        }
    }

    @Test
    fun `缺省算法字段的历史合法信封仍可打开`() {
        // 加固只拒绝「存在且未知」的算法；历史文件可能根本没写 cipher / kdf.algo，
        // 也可能写 ADR-003 正文里的人类可读 KDF 名，这些都必须保持可读。
        val env = JSONObject(BackupEnvelope.sealWithPassword(payload, password, vaultSalt, ITERATIONS_FAST))
        env.remove("cipher")
        env.getJSONObject("kdf").put("algo", "PBKDF2-HMAC-SHA256")
        assertArrayEquals(payload, BackupEnvelope.openWithPassword(env.toString(), password))
    }

    /** 断言信封在解析阶段就被判为坏格式（不能落到解密、更不能抛 WrongPasswordException）。 */
    private fun assertBadFormat(env: JSONObject, expectedKeyword: String) {
        try {
            BackupEnvelope.openWithPassword(env.toString(), password)
            fail("应拒绝该信封：$env")
        } catch (e: BackupEnvelope.BadFormatException) {
            assertTrue(
                "提示应包含「$expectedKeyword」，实际：${e.message}",
                e.message!!.contains(expectedKeyword)
            )
        }
    }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private companion object {
        /** 只验证算法正确性时用低迭代数，避免单测被 600k 次 PBKDF2 拖慢。 */
        const val ITERATIONS_FAST = 1_000
    }
}
