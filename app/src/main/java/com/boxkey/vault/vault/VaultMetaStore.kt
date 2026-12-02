package com.boxkey.vault.vault

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64

/**
 * 金库元数据（ADR-001）。注意：存放在**明文** SharedPreferences 中——
 * 其中只有「被包裹的 DEK」和 KDF 盐，没有任何明文机密；DEK 在被解开之前不可用。
 * 不放进加密数据库是因为解锁前数据库本身打不开（鸡生蛋问题）。
 */
data class VaultMeta(
    val schemaVersion: Int,
    val kdfIterations: Int,
    val salt: ByteArray,
    val pwWrappedDek: ByteArray,
    val ksWrappedDek: ByteArray?
)

class VaultMetaStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("boxkey_vault_meta", Context.MODE_PRIVATE)

    fun load(): VaultMeta? {
        if (!prefs.contains("salt")) return null
        return VaultMeta(
            schemaVersion = prefs.getInt("schema_version", 1),
            kdfIterations = prefs.getInt("kdf_iterations", KDF_ITERATIONS_DEFAULT),
            salt = b64(prefs.getString("salt", null)!!),
            pwWrappedDek = b64(prefs.getString("pw_wrapped", null)!!),
            ksWrappedDek = prefs.getString("ks_wrapped", null)?.let(::b64)
        )
    }

    /**
     * 建库落盘：属于关键密钥元数据，必须同步写入。
     * 这里刻意用 `commit()` 而不是 `apply()`——apply 只是扔给后台线程，
     * 进程在真正落盘前被杀就会留下「没有盐 / 没有包裹 DEK」的半成品元数据。
     * commit 的 Boolean 返回值忽略：写失败时上层会观察到 load() 不完整，不做额外分支。
     */
    fun save(meta: VaultMeta) {
        prefs.edit()
            .putInt("schema_version", meta.schemaVersion)
            .putInt("kdf_iterations", meta.kdfIterations)
            .putString("salt", b64(meta.salt))
            .putString("pw_wrapped", b64(meta.pwWrappedDek))
            .putString("ks_wrapped", meta.ksWrappedDek?.let(::b64))
            .putBoolean("exists", true)
            .commit()
    }

    /** 生物识别包裹密文变更：同样同步落盘，避免与 Keystore 真实状态撕裂。 */
    fun updateKsWrapped(blob: ByteArray?) {
        prefs.edit().putString("ks_wrapped", blob?.let(::b64)).commit()
    }

    /** 改主密码：盐 / 迭代次数 / 新包裹 DEK 必须一次性同步落盘，杜绝新旧状态撕裂。 */
    fun updatePasswordWrap(iterations: Int, salt: ByteArray, blob: ByteArray) {
        prefs.edit()
            .putInt("kdf_iterations", iterations)
            .putString("salt", b64(salt))
            .putString("pw_wrapped", b64(blob))
            .commit()
    }

    fun exists(): Boolean = prefs.getBoolean("exists", false)

    private fun b64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun b64(s: String): ByteArray =
        Base64.decode(s, Base64.NO_WRAP)

    companion object {
        const val KDF_ITERATIONS_DEFAULT = 600_000
        const val SCHEMA_VERSION = 1
    }
}
