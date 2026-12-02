package com.boxkey.vault.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** PBKDF2-HMAC-SHA256（ADR-001）：主密码 → KEK。 */
object Kdf {
    const val ALGO = "PBKDF2WithHmacSHA256"
    const val ITERATIONS = 600_000
    const val KEY_BITS = 256

    fun deriveKek(password: CharArray, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        // PBEKeySpec 内部会保存密码副本；清理掉，减少敏感字符在内存里的停留时间
        return try {
            SecretKeyFactory.getInstance(ALGO).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

/** AES-256-GCM 包裹/解包裹。blob 布局：nonce(12B) || ciphertext(+tag)。 */
object Wrap {
    private const val NONCE_LEN = 12
    private const val GCM_TAG_BITS = 128

    fun encrypt(keyBytes: ByteArray, plain: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_LEN).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        return nonce + cipher.doFinal(plain)
    }

    fun decrypt(keyBytes: ByteArray, blob: ByteArray): ByteArray {
        require(blob.size > NONCE_LEN) { "wrapped blob too short" }
        val nonce = blob.copyOfRange(0, NONCE_LEN)
        val ct = blob.copyOfRange(NONCE_LEN, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        return cipher.doFinal(ct)
    }

    fun splitBlob(blob: ByteArray): Pair<ByteArray, ByteArray> =
        blob.copyOfRange(0, NONCE_LEN) to blob.copyOfRange(NONCE_LEN, blob.size)

    fun joinBlob(iv: ByteArray, ct: ByteArray): ByteArray = iv + ct
}

/**
 * Keystore 硬件密钥层（ADR-001）：
 * - AES-256-GCM，密钥不可导出；
 * - API 30+ 用 setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)，每次密码学操作都需生物识别
 *   授权（经 CryptoObject）；API 29 没有该方法（直接调用会 NoSuchMethodError），
 *   回退到 setUserAuthenticationValidityDurationSeconds(-1)，语义同样是「每次操作都要授权」；
 * - setInvalidatedByBiometricEnrollment(true)：生物识别录入变更即失效。
 */
class VaultCrypto(private val context: Context) {

    companion object {
        const val KEY_ALIAS = "boxkey_master_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }

    fun isBiometricStrongAvailable(): Boolean =
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    /** 创建或复用 Keystore 密钥。若密钥已失效会抛 KeyPermanentlyInvalidatedException 等异常。 */
    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        applyPerUseAuth(builder)
        generator.init(builder.build())
        return generator.generateKey()
    }

    /**
     * 要求每次密码学操作都经强生物识别授权。
     *
     * - API 30（R）起：setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)；
     * - API 29：该方法不存在，调用会抛 NoSuchMethodError，回退到
     *   setUserAuthenticationValidityDurationSeconds(-1)。
     *   -1 表示「不使用有效期缓存」，每次操作都必须重新通过 BiometricPrompt 的 CryptoObject 授权，
     *   与 API 30+ 的语义一致。
     */
    private fun applyPerUseAuth(builder: KeyGenParameterSpec.Builder) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            applyLegacyPerUseAuth(builder)
        }
    }

    /** API 29 分支：`-1` 秒有效期等于「每次操作都必须重新授权」。 */
    @Suppress("DEPRECATION")
    private fun applyLegacyPerUseAuth(builder: KeyGenParameterSpec.Builder) {
        builder.setUserAuthenticationValidityDurationSeconds(-1)
    }

    /**
     * 仅读取已存在的 Keystore 密钥，不自动新建。
     * 用于「探测密钥是否仍然有效」这类只读场景：密钥被删除/失效时必须返回 null 或抛异常，
     * 绝不能顺手新建一把与已存密文不匹配的密钥。
     */
    fun getExistingKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(KEY_ALIAS, null) as? SecretKey
    }

    fun deleteKeystoreKey() {
        try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
        }
    }

    /**
     * 准备「加密 DEK」的 Cipher（用于建库时首次包裹 / 重建 Keystore 层）。
     * 失效时抛异常；调用方须将其装入 BiometricPrompt.CryptoObject。
     */
    fun keystoreEncryptCipher(): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return cipher
    }

    /**
     * 准备「解密 DEK」的 Cipher，IV 取自存储的包裹 blob。失效时抛异常。
     *
     * 注意：这里**只读**已有密钥（[getExistingKey]），绝不 getOrCreateKey()。
     * 否则密钥被删除/失效后，探测 decrypt cipher 时会新建一把与旧 blob 不匹配的密钥，
     * GCM init 看起来"成功"，但真正 doFinal 必然失败——形成指纹验证后必败的死循环。
     */
    fun keystoreDecryptCipher(blob: ByteArray): Cipher {
        val key = getExistingKey() ?: throw IllegalStateException("Keystore key missing")
        val (iv, _) = Wrap.splitBlob(blob)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher
    }

    fun isInvalidation(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is KeyPermanentlyInvalidatedException) return true
            cur = cur.cause
        }
        return false
    }
}
