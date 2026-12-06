package com.boxkey.vault.vault

import android.content.Context
import androidx.room.Room
import com.boxkey.vault.data.AccountRepository
import com.boxkey.vault.data.BackupConfigRepository
import com.boxkey.vault.data.PromptRepository
import com.boxkey.vault.data.AiConfigRepository
import com.boxkey.vault.data.GroupRepository
import com.boxkey.vault.data.TagRepository
import com.boxkey.vault.data.TotpRepository
import com.boxkey.vault.data.TrashRepository
import com.boxkey.vault.crypto.Kdf
import com.boxkey.vault.crypto.VaultCrypto
import com.boxkey.vault.crypto.Wrap
import com.boxkey.vault.data.db.BoxKeyDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import javax.crypto.Cipher
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** 金库状态机：Loading → NeedsSetup / Locked → Unlocked →（超时/手动）→ Locked。 */
sealed interface VaultState {
    data object Loading : VaultState
    data object NeedsSetup : VaultState

    data class Locked(
        val biometricUsable: Boolean,
        val keystoreInvalidated: Boolean
    ) : VaultState

    data class Unlocked(val vault: VaultSession) : VaultState
}

/** 解锁后的会话：持有已打开的加密数据库与各仓库。 */
class VaultSession internal constructor(
    val db: BoxKeyDatabase,
    val accounts: AccountRepository,
    val aiConfigs: AiConfigRepository,
    val prompts: PromptRepository,
    val tags: TagRepository,
    /** 分组（v6）。 */
    val groups: GroupRepository,
    /** 2FA / TOTP（v6）。 */
    val totps: TotpRepository,
    /** 自动备份与服务器上传配置（ADR-008）。 */
    val backupConfig: BackupConfigRepository,
    /** 回收站（v9）：解锁后顺带清理过期条目。 */
    val trash: TrashRepository
) {
    internal fun close() = db.close()
}

/**
 * 金库管理器（ADR-001/002）。
 * DEK 生命周期：创建时随机生成 → 双包裹持久化 → 解锁时解到内存 → 重锁时清零。
 *
 * ADR-008 追加：主密码解锁成功时会回调 [onPasswordUnlocked]，把**瞬时存在的 KEK 副本**
 * 与库内 KDF 参数交给自动备份。KEK 不缓存、不落盘，重锁时随 DEK 一起失效。
 */
class VaultManager(
    private val context: Context,
    private val crypto: VaultCrypto
) {
    private val metaStore = VaultMetaStore(context)
    private val mutex = Mutex()

    /**
     * 保护 [session] / [dek] / [_state] 的锁。协程侧走 [mutex] 串行化解锁流程；
     * 但 [lock] 是同步方法（MainActivity 可直接调用），会与后台协程并发命中这几个字段，
     * 因此读写统一用 synchronized 保护，避免「锁屏时旧的 openSession 又把会话写回来」的竞态。
     */
    private val stateLock = Any()

    private val _state = MutableStateFlow<VaultState>(VaultState.Loading)
    val state: StateFlow<VaultState> = _state

    /**
     * 生物识别解锁当前是否处于「已绑定可用」状态：硬件支持强生物识别 + 存在 Keystore 包裹密文
     * + 该密钥仍有效。设置页的「生物识别解锁」开关直接订阅它，避免 UI 自己拼装三处状态。
     */
    private val _biometricBound = MutableStateFlow(false)
    val biometricBound: StateFlow<Boolean> = _biometricBound

    /**
     * 主密码解锁成功后的回调（ADR-008）：参数是 KEK 的**副本**，接收方用完自行清零，
     * 不影响本次解锁流程；回调本身不应阻塞（实现里只做 launch）。
     */
    var onPasswordUnlocked: ((VaultSession, ByteArray, ByteArray, Int) -> Unit)? = null

    /**
     * 会话打开后的回调（主密码解锁、生物识别解锁、首次建库三条路径都会经过 [openSession]）：
     * 供容器挂载回收站清理、自动备份到期刷新等「解锁后一次」的工作。
     * 回调在状态切换之后触发，实现方不应阻塞（只做 launch）。
     */
    var onSessionOpened: ((VaultSession) -> Unit)? = null

    /** 重锁后的回调：供容器清掉解锁态才有效的数据（如自动备份到期标记）。 */
    var onLocked: (() -> Unit)? = null

    private var session: VaultSession? = null
    private var dek: ByteArray? = null

    /** 解锁用的 BiometricPrompt 需要的材料（cipher + 待解密文）。 */
    class BiometricUnlockMaterial(val cipher: Cipher, val ciphertext: ByteArray)

    // ---------- 初始化 ----------

    suspend fun initialize() = mutex.withLock {
        refreshBiometricBound()
        if (!metaStore.exists()) {
            _state.value = VaultState.NeedsSetup
            return
        }
        _state.value = lockedState()
    }

    /** 重新计算「生物识别已绑定可用」：硬件支持 + 有 Keystore 包裹密文 + 密钥仍有效。 */
    private fun refreshBiometricBound() {
        _biometricBound.value = crypto.isBiometricStrongAvailable() &&
            metaStore.load()?.ksWrappedDek != null &&
            keystoreKeyValid()
    }

    /** 生物识别硬件是否支持强等级认证（设置页据此决定开关是否可点）。 */
    fun isBiometricHardwareAvailable(): Boolean = crypto.isBiometricStrongAvailable()

    /** 设置页关闭「生物识别解锁」：删除 Keystore 密钥并清掉包裹密文，下次密码解锁不再自动重绑。 */
    suspend fun disableBiometric() = mutex.withLock {
        crypto.deleteKeystoreKey()
        metaStore.updateKsWrapped(null)
        refreshBiometricBound()
    }

    private fun lockedState(): VaultState.Locked {
        val meta = metaStore.load()
        val strong = crypto.isBiometricStrongAvailable()
        return VaultState.Locked(
            biometricUsable = strong && meta?.ksWrappedDek != null && keystoreKeyValid(),
            keystoreInvalidated = strong && meta?.ksWrappedDek != null && !keystoreKeyValid()
        )
    }

    /**
     * Keystore 密钥是否仍可用：初始化一次解密 cipher 来探测（不执行 doFinal，不触发认证）。
     * 没有包裹密文、密钥缺失、密钥被生物识别变更失效——一律视为「不可用」，
     * 不能把非 invalidation 类异常误判成有效（那会让 UI 引导用户走必然失败的指纹解锁）。
     */
    private fun keystoreKeyValid(): Boolean {
        return try {
            val blob = metaStore.load()?.ksWrappedDek ?: return false
            crypto.keystoreDecryptCipher(blob)
            true
        } catch (e: Exception) {
            // KeyPermanentlyInvalidatedException / IllegalStateException("Keystore key missing") 等
            false
        }
    }

    // ---------- 建库 ----------

    /**
     * 首次创建金库：生成 DEK + 盐，主密码包裹并持久化，随即打开会话。
     * 返回 true 表示生物识别可用、可以继续做 Keystore 包裹（此时 DEK 已在内存，等 attach）。
     */
    suspend fun createVault(password: String): Boolean = mutex.withLock {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        // PBKDF2 600k 次放到 Default 线程：解锁/建库手感（ADR-008 顺带落下的 P0 项）
        val chars = password.toCharArray()
        val kek = try {
            withContext(Dispatchers.Default) { Kdf.deriveKek(chars, salt) }
        } finally {
            chars.fill('\u0000')
        }
        try {
            val newDek = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val pwWrapped = Wrap.encrypt(kek, newDek)
            metaStore.save(
                VaultMeta(
                    schemaVersion = VaultMetaStore.SCHEMA_VERSION,
                    kdfIterations = Kdf.ITERATIONS,
                    salt = salt,
                    pwWrappedDek = pwWrapped,
                    ksWrappedDek = null
                )
            )
            val opened = openSession(newDek)
            // 传给备份的是 KEK 副本：接收方自行清零，不影响本次解锁；这里 finally 清零原 KEK
            onPasswordUnlocked?.invoke(opened, kek.copyOf(), salt.copyOf(), Kdf.ITERATIONS)
        } finally {
            kek.fill(0)
        }
        crypto.isBiometricStrongAvailable()
    }

    /** 建库/重建 Keystore 层时使用：返回待授权的加密 Cipher（CryptoObject 用）。 */
    fun prepareKeystoreWrapCipher(): Cipher = crypto.keystoreEncryptCipher()

    /** 生物识别授权成功后调用：完成对 DEK 的 Keystore 包裹并持久化。 */
    suspend fun completeKeystoreWrap(cipher: Cipher): Boolean = mutex.withLock {
        val dekCopy = synchronized(stateLock) { dek?.copyOf() } ?: return false
        val ok = try {
            val ct = cipher.doFinal(dekCopy)
            metaStore.updateKsWrapped(Wrap.joinBlob(cipher.iv, ct))
            true
        } catch (e: Exception) {
            if (crypto.isInvalidation(e)) crypto.deleteKeystoreKey()
            false
        } finally {
            dekCopy.fill(0)
        }
        refreshBiometricBound()
        ok
    }

    // ---------- 解锁 ----------

    /** 密码解锁：PBKDF2 → 解包裹 DEK → 打开会话。密码错误抛 AEADBadTagException。 */
    suspend fun unlockWithPassword(password: String): Unit = mutex.withLock {
        val meta = metaStore.load() ?: throw IllegalStateException("vault not initialized")
        val chars = password.toCharArray()
        val kek = try {
            withContext(Dispatchers.Default) {
                Kdf.deriveKek(chars, meta.salt, meta.kdfIterations)
            }
        } finally {
            chars.fill('\u0000')
        }
        try {
            val newDek = try {
                Wrap.decrypt(kek, meta.pwWrappedDek)
            } catch (e: Exception) {
                throw WrongPasswordException(e)
            }
            val opened = openSession(newDek)
            // 自动备份（ADR-008）：此刻手里有 KEK，是唯一能"不打扰用户"生成可移植备份的时刻
            onPasswordUnlocked?.invoke(opened, kek.copyOf(), meta.salt.copyOf(), meta.kdfIterations)
        } finally {
            kek.fill(0)
        }
    }

    /** 生物识别解锁前调用；密钥失效返回 null（UI 走密码路径）。 */
    fun prepareBiometricUnlock(): BiometricUnlockMaterial? {
        val meta = metaStore.load() ?: return null
        val blob = meta.ksWrappedDek ?: return null
        return try {
            BiometricUnlockMaterial(crypto.keystoreDecryptCipher(blob), Wrap.splitBlob(blob).second)
        } catch (e: Exception) {
            if (crypto.isInvalidation(e)) crypto.deleteKeystoreKey()
            // 密钥失效时旧包裹密文已经解不开了：一并清掉，让 meta 与 Keystore 状态一致，
            // 这样密码解锁后 keystoreWrapMissing() 会返回 true，正确引导重新绑定生物识别
            metaStore.updateKsWrapped(null)
            refreshBiometricBound()
            null
        }
    }

    /** 生物识别授权成功后调用：用授权过的 cipher 解出 DEK 并打开会话。 */
    suspend fun unlockViaBiometric(cipher: Cipher, ciphertext: ByteArray): Unit = mutex.withLock {
        val newDek = try {
            cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            throw VaultUnlockException(e)
        }
        openSession(newDek)
        // 生物识别路径没有 KEK：自动备份无法在此刻执行，等用户用主密码解锁时补（设置页会提示已到期）
    }

    /**
     * 已解锁会话内的生物识别硬件二次验证（用于明文 CSV 导出等高敏感操作）：
     * 实际调用经过 BiometricPrompt 授权的 [cipher] 解密包裹密文并立刻擦除明文缓冲，
     * 只有真实通过 Android Keystore 硬件认证才会返回 true。
     */
    fun verifyBiometricCipher(cipher: Cipher, ciphertext: ByteArray): Boolean {
        val plain = try {
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            return false
        }
        plain.fill(0)
        return true
    }

    // ---------- 会话 ----------

    private fun openSession(newDek: ByteArray): VaultSession {
        BoxKeyDatabase.loadSqlcipher()
        val db = Room.databaseBuilder(context, BoxKeyDatabase::class.java, BoxKeyDatabase.NAME)
            .openHelperFactory(SupportOpenHelperFactory(newDek.copyOf()))
            .addMigrations(
                BoxKeyDatabase.MIGRATION_1_2,
                BoxKeyDatabase.MIGRATION_2_3,
                BoxKeyDatabase.MIGRATION_3_4,
                BoxKeyDatabase.MIGRATION_4_5,
                BoxKeyDatabase.MIGRATION_5_6,
                BoxKeyDatabase.MIGRATION_6_7,
                BoxKeyDatabase.MIGRATION_7_8,
                BoxKeyDatabase.MIGRATION_8_9,
                BoxKeyDatabase.MIGRATION_9_10
            )
            .build()
        val opened = VaultSession(
            db = db,
            accounts = AccountRepository(db),
            aiConfigs = AiConfigRepository(db),
            prompts = PromptRepository(db),
            tags = TagRepository(db),
            groups = GroupRepository(db),
            totps = TotpRepository(db),
            backupConfig = BackupConfigRepository(db),
            trash = TrashRepository(db)
        )
        synchronized(stateLock) {
            // 重复解锁时先安全关闭旧会话，防止数据库连接泄漏
            val old = session
            session = null
            dek?.fill(0)
            try {
                old?.close()
            } catch (_: Exception) {
            }
            dek = newDek
            session = opened
            _state.value = VaultState.Unlocked(opened)
        }
        // 状态已切换为 Unlocked，再通知外部做解锁后的收尾（不持锁回调，避免容器侧逻辑反向加锁）
        onSessionOpened?.invoke(opened)
        return opened
    }

    /**
     * 解锁会话中是否缺少可用的 Keystore 包裹（需要引导重新启用生物识别）。
     *
     * 两种来源都会返回 true：从未绑定过（密文为 null），以及指纹变更导致密钥失效
     * （密文还在但密钥已不可用）。这样主密码解锁后都会触发 pendingWrap 重新绑定。
     */
    fun keystoreWrapMissing(): Boolean {
        val meta = metaStore.load()
        return crypto.isBiometricStrongAvailable() &&
            (meta?.ksWrappedDek == null || !keystoreKeyValid())
    }

    /** 校验主密码是否正确（导出备份/自动备份前确认身份，ADR-003）。 */
    suspend fun verifyPassword(password: String): Boolean {
        val meta = metaStore.load() ?: return false
        val chars = password.toCharArray()
        val kek = try {
            withContext(Dispatchers.Default) {
                Kdf.deriveKek(chars, meta.salt, meta.kdfIterations)
            }
        } catch (e: Exception) {
            return false
        } finally {
            chars.fill('\u0000')
        }
        return try {
            // 解出的临时明文 DEK 只在本次校验里存在，用完立刻清零，不留在堆上等 GC
            val tmp = Wrap.decrypt(kek, meta.pwWrappedDek)
            try {
                true
            } finally {
                tmp.fill(0)
            }
        } catch (e: Exception) {
            false
        } finally {
            kek.fill(0)
        }
    }

    // ---------- 改主密码（ADR-001：仅重包裹，不动数据库） ----------

    suspend fun changeMasterPassword(old: String, new: String): Boolean = mutex.withLock {
        val meta = metaStore.load() ?: return false
        val dekCopy = synchronized(stateLock) { dek?.copyOf() } ?: return false
        try {
            val oldChars = old.toCharArray()
            val oldKek = try {
                withContext(Dispatchers.Default) {
                    Kdf.deriveKek(oldChars, meta.salt, meta.kdfIterations)
                }
            } catch (e: Exception) {
                return false
            } finally {
                oldChars.fill('\u0000')
            }
            val oldPasswordOk = try {
                // 验证旧密码：解出的明文 DEK 仅用于判定能否解开，用完立即清零
                val tmp = Wrap.decrypt(oldKek, meta.pwWrappedDek)
                try {
                    true
                } finally {
                    tmp.fill(0)
                }
            } catch (e: Exception) {
                false
            } finally {
                oldKek.fill(0)
            }
            if (!oldPasswordOk) return false
            val newSalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val newChars = new.toCharArray()
            val newKek = try {
                withContext(Dispatchers.Default) { Kdf.deriveKek(newChars, newSalt) }
            } catch (e: Exception) {
                return false
            } finally {
                newChars.fill('\u0000')
            }
            try {
                metaStore.updatePasswordWrap(Kdf.ITERATIONS, newSalt, Wrap.encrypt(newKek, dekCopy))
            } finally {
                newKek.fill(0)
            }
            true
        } finally {
            dekCopy.fill(0)
        }
    }

    // ---------- 重锁 ----------

    fun lock() {
        synchronized(stateLock) {
            session?.close()
            session = null
            dek?.fill(0)
            dek = null
            _state.value = if (metaStore.exists()) lockedState() else VaultState.NeedsSetup
        }
        // 状态已落回锁定，再通知外部清理解锁态数据（如自动备份「已到期」标记）
        onLocked?.invoke()
    }
}

class VaultUnlockException(cause: Throwable) : Exception(cause)
class WrongPasswordException(cause: Throwable) : Exception(cause)
