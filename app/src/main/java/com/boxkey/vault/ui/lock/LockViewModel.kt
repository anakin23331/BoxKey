package com.boxkey.vault.ui.lock

import android.app.Application
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.vault.VaultState
import com.boxkey.vault.vault.WrongPasswordException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.crypto.Cipher

/**
 * 锁屏与首次设置的共享 ViewModel（Activity 级作用域）。
 * 生物识别的 Cipher 必须在 prompt 之前 init、成功之后 doFinal（CryptoObject 约束）。
 */
class LockViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as BoxKeyApp).container
    private val manager = container.vaultManager
    private val crypto = container.crypto

    val managerState: StateFlow<VaultState> = manager.state

    // ---- 锁屏：主密码路径 ----
    val passwordMode = MutableStateFlow(false)
    val password = MutableStateFlow("")
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val throttleLeft = MutableStateFlow(0)
    private var attempts = 0
    private var throttleJob: Job? = null

    // ---- 首次设置 ----
    val setupPw1 = MutableStateFlow("")
    val setupPw2 = MutableStateFlow("")
    val setupError = MutableStateFlow<String?>(null)
    val setupBusy = MutableStateFlow(false)
    val useBiometric = MutableStateFlow(true)
    val biometricCapable = MutableStateFlow(false)

    /** 建库或密码解锁后待执行的 Keystore（重新）包裹。 */
    val pendingWrap = MutableStateFlow(false)

    init {
        biometricCapable.value = crypto.isBiometricStrongAvailable()
        useBiometric.value = biometricCapable.value
        // 恢复被中断的节流：杀掉进程再进锁屏不应重置渐进等待。
        attempts = container.settings.getLockFailedAttempts()
        val untilWall = container.settings.getLockThrottleUntilMs()
        val untilElapsed = container.settings.getLockThrottleUntilElapsedMs()
        val durationMs = container.settings.getLockThrottleDurationMs()
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        if (untilElapsed > 0L && durationMs > 0L && nowElapsed >= untilElapsed - durationMs) {
            // 同一开机周期（单调时钟未归零）：直接以 untilElapsed 为准。
            // 即使系统墙钟被调快数小时，也无法跳过这段等待。
            if (untilElapsed > nowElapsed) startThrottleUntilElapsed(untilElapsed)
        } else if (untilWall > nowWall) {
            // 未记录单调截止时刻，或单调时钟已因重启归零：回退墙钟换算，
            // 且最长只认 60 秒，避免墙钟被大幅调快后永久锁死。
            val targetWall = minOf(untilWall, nowWall + 60_000L)
            startThrottleUntilElapsed(nowElapsed + (targetWall - nowWall))
        }
    }

    // ---------- 锁屏 ----------

    fun setPassword(v: String) {
        password.value = v
        if (error.value != null) error.value = null
    }

    fun setPasswordMode(v: Boolean) {
        passwordMode.value = v
        error.value = null
    }

    fun unlockWithPassword() {
        if (busy.value || throttleLeft.value > 0) return
        viewModelScope.launch {
            busy.value = true
            error.value = null
            try {
                manager.unlockWithPassword(password.value)
                attempts = 0
                throttleJob?.cancel()
                throttleJob = null
                throttleLeft.value = 0
                container.settings.clearLockFailures()
                // 用户显式关闭过生物识别解锁时不再自动弹窗强行重绑（设置页可随时手动开启）
                if (!container.settings.isBiometricDisabledByUser() &&
                    manager.keystoreWrapMissing() &&
                    crypto.isBiometricStrongAvailable()
                ) {
                    pendingWrap.value = true
                }
                password.value = ""
            } catch (e: WrongPasswordException) {
                attempts++
                val sec = throttleSec(attempts)
                val durationMs = sec * 1000L
                val untilWall = if (sec > 0) System.currentTimeMillis() + durationMs else 0L
                val untilElapsed = if (sec > 0) SystemClock.elapsedRealtime() + durationMs else 0L
                container.settings.recordLockFailure(attempts, untilWall, untilElapsed, durationMs)
                startThrottleUntilElapsed(untilElapsed)
                error.value = if (sec > 0) "主密码错误（${sec}s 后可重试）" else "主密码错误"
            } catch (e: Exception) {
                error.value = "解锁失败：${e.localizedMessage}"
            }
            busy.value = false
        }
    }

    fun startBiometricUnlock(activity: FragmentActivity) {
        val material = manager.prepareBiometricUnlock() ?: return
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val cipher = result.cryptoObject?.cipher ?: return
                    viewModelScope.launch {
                        try {
                            manager.unlockViaBiometric(cipher, material.ciphertext)
                            attempts = 0
                            throttleJob?.cancel()
                            throttleJob = null
                            throttleLeft.value = 0
                            container.settings.clearLockFailures()
                        } catch (e: Exception) {
                            error.value = "生物识别解锁失败，请使用主密码"
                            passwordMode.value = true
                        }
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // 用户取消 / 点了「使用主密码」：静默切到密码输入
                    passwordMode.value = true
                    if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_USER_CANCELED
                    ) {
                        error.value = errString.toString()
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("解锁密盒")
            .setSubtitle("验证生物识别以进入金库")
            .setNegativeButtonText("使用主密码")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(material.cipher))
    }

    // ---------- Keystore 包裹（建库后 / 失效重建） ----------

    fun startKeystoreWrap(activity: FragmentActivity, onDone: (Boolean) -> Unit) {
        val cipher = try {
            manager.prepareKeystoreWrapCipher()
        } catch (e: Exception) {
            crypto.deleteKeystoreKey()
            onDone(false)
            return
        }
        // BiometricPrompt 期间用户可能停留在系统验证页，需豁免后台重锁；
        // 每一条退出分支都必须成对释放，否则计数永久 > 0，后台重锁会整体失效。
        container.beginRelockExemption()
        try {
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val c = result.cryptoObject?.cipher
                        if (c == null) {
                            container.endRelockExemption()
                            onDone(false)
                            return
                        }
                        // UNDISPATCHED：即使回调返回后 ViewModel 立即被清理，也保证进入
                        // try/finally，豁免计数一定被释放（绝不泄漏）。
                        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                val ok = manager.completeKeystoreWrap(c)
                                // 绑定成功即清除「用户已关闭」标记，之后密码解锁/失效重建都能正常引导
                                if (ok) container.settings.setBiometricDisabledByUser(false)
                                onDone(ok)
                            } finally {
                                container.endRelockExemption()
                            }
                        }
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        container.endRelockExemption()
                        onDone(false)
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("启用生物识别解锁")
                .setSubtitle("验证以将金库密钥绑定到本机生物识别")
                .setNegativeButtonText("取消")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build()
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        } catch (e: Exception) {
            // authenticate 同步抛异常时不会有任何回调，必须在这里释放豁免
            container.endRelockExemption()
            onDone(false)
        }
    }

    // ---------- 首次设置 ----------

    fun setSetupPw1(v: String) {
        setupPw1.value = v
        if (setupError.value != null) setupError.value = null
    }

    fun setSetupPw2(v: String) {
        setupPw2.value = v
        if (setupError.value != null) setupError.value = null
    }

    fun setUseBiometric(v: Boolean) {
        useBiometric.value = v
    }

    fun submitSetup() {
        if (setupBusy.value) return
        val p1 = setupPw1.value
        val p2 = setupPw2.value
        if (p1.length < 8) {
            setupError.value = "主密码至少 8 位"
            return
        }
        if (p1 != p2) {
            setupError.value = "两次输入的密码不一致"
            return
        }
        viewModelScope.launch {
            setupBusy.value = true
            setupError.value = null
            try {
                val canBiometric = manager.createVault(p1)
                // 首次建库：主密码一经使用即刻从内存 UI 状态中抹除（无论是否启用生物识别）
                setupPw1.value = ""
                setupPw2.value = ""
                if (useBiometric.value && canBiometric) {
                    // 建库时勾选了生物识别：清除「用户已关闭」标记，允许完成 Keystore 包裹
                    container.settings.setBiometricDisabledByUser(false)
                    pendingWrap.value = true
                } else if (canBiometric) {
                    // 用户在建库页主动取消了生物识别开关：记住这个意图，
                    // 下次主密码解锁不再自动弹出「启用生物识别解锁」
                    container.settings.setBiometricDisabledByUser(true)
                }
            } catch (e: Exception) {
                setupError.value = "创建失败：${e.localizedMessage}"
            }
            setupBusy.value = false
        }
    }

    // ---------- 节流（ADR-002：渐进等待，无销毁） ----------

    private fun throttleSec(n: Int): Int = when {
        n < 3 -> 0
        n < 5 -> 5
        n < 8 -> 15
        else -> 60
    }

    /**
     * 以绝对单调时钟截止时间（`SystemClock.elapsedRealtime()`）连续倒计时。
     *
     * 彻底不受运行途中修改系统时间影响：把墙钟调快/调慢都不会缩短或延长等待。
     * 进程重启恢复时同样走这条路径（由 [init] 换算后传入）。
     */
    private fun startThrottleUntilElapsed(untilElapsedMs: Long) {
        throttleJob?.cancel()
        throttleJob = viewModelScope.launch {
            while (true) {
                val left = ((untilElapsedMs - SystemClock.elapsedRealtime()) / 1000L).toInt() + 1
                throttleLeft.value = maxOf(0, left)
                if (left <= 0) break
                delay(1000)
            }
        }
    }

    override fun onCleared() {
        throttleJob?.cancel()
        // 退出即抹除内存中的主密码明文
        password.value = ""
        setupPw1.value = ""
        setupPw2.value = ""
        super.onCleared()
    }
}
