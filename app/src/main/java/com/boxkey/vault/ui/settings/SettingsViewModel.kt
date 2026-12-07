package com.boxkey.vault.ui.settings

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.autofill.AutofillMatcher
import com.boxkey.vault.autofill.BrowserSignatureVerifier
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.AppLanguage
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.MarathonTheme
import com.boxkey.vault.data.SettingsStore
import com.boxkey.vault.data.ThemeMode
import com.boxkey.vault.data.UiStyle
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.vault.AutoBackupCoordinator
import com.boxkey.vault.vault.AutoBackupPolicy
import com.boxkey.vault.vault.BackupEnvelope
import com.boxkey.vault.vault.BackupManager
import com.boxkey.vault.vault.BackupUploader
import com.boxkey.vault.vault.CsvImporter
import com.boxkey.vault.vault.CsvParseResult
import com.boxkey.vault.vault.ExportDirKind
import com.boxkey.vault.vault.ExportDirectoryManager
import com.boxkey.vault.vault.ExportFileRecognition
import com.boxkey.vault.vault.ExportedFolderFile
import com.boxkey.vault.vault.VaultState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** 单个 CSV 文件的读取上限（10 MB）：超过即中止读取并提示，防止超大文件撑爆堆内存。 */
private const val MAX_CSV_BYTES = 10 * 1024 * 1024

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as BoxKeyApp).container

    val relockTimeoutSec: StateFlow<Int> = container.settings.relockTimeoutSec
    val themeMode: StateFlow<ThemeMode> = container.settings.themeMode
    val uiStyle: StateFlow<UiStyle> = container.settings.uiStyle
    val marathonTheme: StateFlow<MarathonTheme> = container.settings.marathonTheme
    val allowScreenshot: StateFlow<Boolean> = container.settings.allowScreenshot
    val clipboardClearSec: StateFlow<Int> = container.settings.clipboardClearSec

    /** 界面语言偏好（跟随系统 / 简体中文 / English）。 */
    val appLanguage: StateFlow<AppLanguage> = container.settings.appLanguage

    /** 备份是否排除提示词图片：为 true 时导出走「精简备份」。
     * 默认 false（包含图片），与历史导出行为完全一致。
     */
    val backupExcludeImages: StateFlow<Boolean> = container.settings.backupExcludeImages

    /** 加密备份导出目录 URI（SAF 持久树权限）；null 表示每次导出由系统选择保存位置。 */
    val backupExportDirUri: StateFlow<String?> = container.settings.backupExportDirUri

    /** CSV 导出目录 URI（SAF 持久树权限）；null 表示每次导出由系统选择保存位置。 */
    val csvExportDirUri: StateFlow<String?> = container.settings.csvExportDirUri

    /** 自动填充「保存新账号」提示开关（默认开启，关闭后只填充不再打扰）。 */
    val autofillSavePrompt: StateFlow<Boolean> = container.settings.autofillSavePrompt

    /** 账号列表是否按同平台折叠聚合（默认开启，关闭后按单条平铺展示）。 */
    val groupSamePlatformAccounts: StateFlow<Boolean> = container.settings.groupSamePlatformAccounts

    // ---- 生物识别解锁 ----

    /** 硬件是否支持强生物识别（不支持则设置页不显示开关，避免死路）。 */
    val biometricHardwareAvailable: Boolean = container.vaultManager.isBiometricHardwareAvailable()

    /** 是否已绑定可用（硬件 + Keystore 包裹密文 + 密钥仍有效），由 VaultManager 统一维护。 */
    val biometricBound: StateFlow<Boolean> = container.vaultManager.biometricBound

    /**
     * 回收站条目总数（首页/设置页共用的实时计数）：
     * 只订阅「已解锁」会话的回收站流，锁定/未就绪时归零，避免持有已关闭数据库的 Flow。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val trashCount: StateFlow<Int> = container.vaultManager.state
        .flatMapLatest { state ->
            (state as? VaultState.Unlocked)?.vault?.trash?.observeCount() ?: flowOf(0)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun setRelockTimeout(sec: Int) = container.settings.setRelockTimeoutSec(sec)
    fun setThemeMode(mode: ThemeMode) = container.settings.setThemeMode(mode)
    fun setUiStyle(style: UiStyle) = container.settings.setUiStyle(style)
    fun setMarathonTheme(theme: MarathonTheme) = container.settings.setMarathonTheme(theme)
    fun setAllowScreenshot(allow: Boolean) = container.settings.setAllowScreenshot(allow)
    fun setClipboardClearSec(sec: Int) = container.settings.setClipboardClearSec(sec)
    fun setAutofillSavePrompt(enabled: Boolean) = container.settings.setAutofillSavePrompt(enabled)
    fun setGroupSamePlatformAccounts(enabled: Boolean) =
        container.settings.setGroupSamePlatformAccounts(enabled)
    fun setAppLanguage(lang: AppLanguage) = container.settings.setAppLanguage(lang)
    fun setBackupExcludeImages(exclude: Boolean) = container.settings.setBackupExcludeImages(exclude)

    // ---- 自定义受信任浏览器（自动填充把命中的包名当作浏览器进程） ----

    /** 用户显式添加的受信任浏览器包名（已归一化，交给 AutofillMatcher 与内置表同等对待）。 */
    val customBrowsers: StateFlow<Set<String>> = container.settings.customBrowserPackages

    /**
     * 自定义浏览器的 TOFU 签名指纹（`包名 -> APK 证书 SHA-256`）。
     * 自动填充侧会把这份表传给 [BrowserSignatureVerifier.isVerifiedBrowser]。
     */
    val customBrowserCertPins: StateFlow<Map<String, String>> =
        container.settings.customBrowserCertPins

    /** 内置浏览器包名数量，仅用于设置页展示「内置 N 款」。 */
    val builtInBrowserCount: Int = AutofillMatcher.builtInBrowserCount()

    /** 已硬编码官方签名指纹的主流浏览器数量，设置页展示「N 款已钉扎签名」。 */
    val pinnedBrowserCount: Int get() = BrowserSignatureVerifier.PINNED_BROWSER_SIGNATURES.size

    /**
     * 添加一个受信任浏览器包名：校验 → **读取 APK 签名并 TOFU 锁定** → 落库。
     *
     * 必须要求「当前已安装」：允许添加一个尚未安装的包名，等于把信任白送给未来任何
     * 抢注该包名的应用 —— 它一装上就直接拿到免确认直出的资格。拒绝添加不会有副作用，
     * 用户装好浏览器后再添加即可。
     *
     * 多签名 APK（同一包有多份活跃签名者）只记录第一份指纹是危险的：核验时要求
     * 「全部签名者都等于指纹」，因此多签名时干脆不给指纹，退化为需要证书的 INTENT_ONLY，
     * 并提示用户这是无法唯一钉扎的自定义浏览器。
     *
     * @return `null` 表示添加成功；非空字符串是给用户看的校验错误，可直接作为输入框报错。
     */
    fun addCustomBrowser(pkg: String): String? {
        val trimmed = pkg.trim().lowercase()
        if (trimmed.isEmpty()) return "请输入浏览器应用包名"
        if (!SettingsStore.isValidPackageName(trimmed)) return "包名格式无效（示例：com.example.browser）"
        if (AutofillMatcher.isBrowserPackage(trimmed)) return "该浏览器已在内置受信任列表中"
        if (container.settings.customBrowserPackages.value.contains(trimmed)) return "该包名已存在"

        val certs = BrowserSignatureVerifier.getSigningCertSha256s(
            getApplication<Application>(),
            trimmed
        )
        if (certs.isEmpty()) {
            return "未检测到该应用，请先安装后再添加以自动锁定其签名指纹"
        }
        // 单签名：正常路径，把唯一指纹 TOFU 锁定；多签名：无法唯一钉扎，只加包名不加指纹。
        val singleCert = certs.singleOrNull()
        val added = container.settings.addCustomBrowserPackage(trimmed, singleCert)
        if (!added) return "该包名已存在"
        _message.value = if (singleCert != null) {
            "已添加受信任浏览器：$trimmed（签名已锁定 ${BrowserSignatureVerifier.shortFingerprint(singleCert)}）"
        } else {
            "已添加受信任浏览器：$trimmed（该应用有 ${certs.size} 份签名，无法唯一锁定指纹）"
        }
        return null
    }

    fun removeCustomBrowser(pkg: String) {
        container.settings.removeCustomBrowserPackage(pkg)
        _message.value = "已移除：$pkg"
    }

    /**
     * 启用生物识别：Keystore 加密 Cipher → BiometricPrompt 授权 → 包裹 DEK 持久化。
     *
     * 重锁豁免必须在**每一条退出分支**成对释放（成功 / 认证错误 / 认证抛异常 / cipher 缺失），
     * 否则引用计数永久 > 0，后台重锁会整体失效。
     */
    fun enableBiometric(activity: FragmentActivity) {
        val cipher = try {
            container.vaultManager.prepareKeystoreWrapCipher()
        } catch (e: Exception) {
            container.crypto.deleteKeystoreKey()
            _message.value = "无法初始化生物识别密钥"
            return
        }
        // BiometricPrompt 期间用户可能停留在系统验证页，需豁免后台重锁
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
                            _message.value = "生物识别绑定失败，请重试"
                            return
                        }
                        // UNDISPATCHED：即使认证回调返回后 ViewModel 立即被清理，
                        // 也保证进入 try/finally，豁免计数一定被释放（绝不泄漏）
                        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                val ok = container.vaultManager.completeKeystoreWrap(c)
                                if (ok) {
                                    // 绑定成功即清除「用户已关闭」标记，让密码解锁后也能正常引导
                                    container.settings.setBiometricDisabledByUser(false)
                                    _message.value = "已启用生物识别解锁"
                                } else {
                                    _message.value = "生物识别绑定失败，请重试"
                                }
                            } catch (e: Exception) {
                                _message.value = "生物识别绑定失败，请重试"
                            } finally {
                                container.endRelockExemption()
                            }
                        }
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        container.endRelockExemption()
                        // 用户主动取消 / 点「取消」不提示错误，其余错误原样反馈
                        if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                            errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                        ) {
                            _message.value = errString.toString()
                        }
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
            _message.value = "无法启动生物识别验证"
        }
    }

    /** 关闭生物识别：删除 Keystore 密钥与包裹密文，并记住「用户显式关闭」意图。 */
    fun disableBiometric() {
        viewModelScope.launch {
            container.vaultManager.disableBiometric()
            container.settings.setBiometricDisabledByUser(true)
            _message.value = "已关闭生物识别解锁，下次将使用主密码"
        }
    }

    // ---- 敏感主密码校验共享节流（更改主密码 / 导出备份 / 立即备份） ----

    /**
     * 共享失败计数与下次可尝试时间点：三类敏感操作的密码校验共用同一份计数，
     * 避免攻击者在多个入口之间「轮换」绕过冷却。用 [SystemClock.elapsedRealtime]
     * 而非墙上时钟，改系统时间无法解除冷却。
     */
    private var sensitivePasswordFailures = 0
    private var sensitivePasswordNextAttemptAt = 0L

    /** 连续失败 3 次起渐进冷却：第 3 次 5s、第 4 次 15s、第 5 次及以后 60s。 */
    private fun checkSensitivePasswordCooldown(): String? {
        val leftMs = sensitivePasswordNextAttemptAt - SystemClock.elapsedRealtime()
        if (leftMs <= 0L) return null
        val leftSec = ((leftMs + 999L) / 1000L).coerceAtLeast(1L)
        return "密码错误次数过多，请 ${leftSec}s 后再试"
    }

    private fun recordSensitivePasswordFailure() {
        sensitivePasswordFailures++
        val penaltyMs = when {
            sensitivePasswordFailures <= 2 -> 0L
            sensitivePasswordFailures == 3 -> 5_000L
            sensitivePasswordFailures == 4 -> 15_000L
            else -> 60_000L
        }
        if (penaltyMs > 0L) {
            sensitivePasswordNextAttemptAt = SystemClock.elapsedRealtime() + penaltyMs
        }
    }

    private fun resetSensitivePasswordFailures() {
        sensitivePasswordFailures = 0
        sensitivePasswordNextAttemptAt = 0L
    }

    // ---- 更改主密码 ----

    fun changeMasterPassword(old: String, new: String, confirm: String, onDone: (Boolean) -> Unit) {
        if (new.length < 8) {
            _message.value = "新主密码至少 8 位"
            onDone(false)
            return
        }
        if (new != confirm) {
            _message.value = "两次输入的新密码不一致"
            onDone(false)
            return
        }
        checkSensitivePasswordCooldown()?.let {
            _message.value = it
            onDone(false)
            return
        }
        viewModelScope.launch {
            val ok = container.vaultManager.changeMasterPassword(old, new)
            if (ok) resetSensitivePasswordFailures() else recordSensitivePasswordFailure()
            _message.value = if (ok) "主密码已更改" else "当前主密码错误"
            onDone(ok)
        }
    }

    // ---- 备份导出（ADR-003：主密码加密单文件） ----

    data class ExportUi(
        val dialogOpen: Boolean = false,
        val busy: Boolean = false,
        val error: String? = null,
        /** 主密码验证通过后生成的信封 JSON；Screen 观察到非空即 launch SAF。 */
        val pendingEnvelope: String? = null
    )

    private val _export = MutableStateFlow(ExportUi())
    val export = _export.asStateFlow()

    fun openExportDialog() {
        _export.value = ExportUi(dialogOpen = true)
        refreshExportFolders()
    }
    fun dismissExportDialog() {
        if (!_export.value.busy) _export.value = ExportUi()
    }

    /** 验证主密码 → 生成信封 → 交给 SAF 选择保存位置。 */
    fun startExport(password: String) {
        if (_export.value.busy) return
        checkSensitivePasswordCooldown()?.let { cooling ->
            _export.value = _export.value.copy(busy = false, error = cooling)
            return
        }
        viewModelScope.launch {
            _export.value = _export.value.copy(busy = true, error = null)
            val ok = withContext(Dispatchers.IO) {
                container.vaultManager.verifyPassword(password)
            }
            if (!ok) {
                recordSensitivePasswordFailure()
                _export.value = _export.value.copy(busy = false, error = "主密码错误")
                return@launch
            }
            resetSensitivePasswordFailures()
            val session = (container.vaultManager.state.value as? VaultState.Unlocked)?.vault
            if (session == null) {
                _export.value = _export.value.copy(busy = false, error = "金库未解锁")
                return@launch
            }
            try {
                // 用户在设置页可选择「精简备份」（排除提示词图片）；默认包含，与历史行为一致。
                val includeImages = !container.settings.backupExcludeImages.value
                val envelope = withContext(Dispatchers.IO) {
                    container.backupManager(session)
                        .export(password, includePromptImages = includeImages)
                }
                val savedDirUri = container.settings.backupExportDirUri.value
                val app = getApplication<Application>()
                if (!savedDirUri.isNullOrBlank() &&
                    withContext(Dispatchers.IO) {
                        ExportDirectoryManager.hasValidTreePermission(app, savedDirUri)
                    }
                ) {
                    val fileName = "boxkey-backup-" +
                        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date()) + ".boxkey"
                    val written = withContext(Dispatchers.IO) {
                        ExportDirectoryManager.writeFileToTree(
                            context = app,
                            treeUriString = savedDirUri,
                            displayName = fileName,
                            mimeType = ExportDirectoryManager.MIME_BOXKEY,
                            bytes = envelope.toByteArray(Charsets.UTF_8)
                        )
                    }
                    if (written.isSuccess) {
                        val info = written.getOrThrow()
                        _export.value = ExportUi()
                        _message.value = "备份已导出至 ${info.folderDisplayName} / ${info.displayName}"
                        refreshExportFolders()
                        return@launch
                    }
                }
                _export.value = _export.value.copy(busy = false, pendingEnvelope = envelope, dialogOpen = false)
            } catch (e: Exception) {
                _export.value = _export.value.copy(
                    busy = false,
                    error = "导出失败：${e.javaClass.simpleName} ${e.message}"
                )
            }
        }
    }

    /** SAF 选定位置后写入文件；用户取消时清理待写信封（解除重锁豁免）。 */
    fun writeExportTo(uri: Uri?) {
        val envelope = _export.value.pendingEnvelope ?: return
        if (uri == null) {
            _export.value = ExportUi()
            _message.value = "已取消导出"
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use {
                        it.write(envelope.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("无法打开输出流")
                }
                _export.value = ExportUi()
                _message.value = "备份已导出"
                refreshExportFolders()
            } catch (e: Exception) {
                _export.value = _export.value.copy(pendingEnvelope = null)
                _message.value = "写入失败：${e.message}"
            }
        }
    }

    // ---- 备份导入（合并 / 覆盖双模式，需二次确认） ----

    data class ImportUi(
        /** 已从 SAF 读入的原始文件内容。非空即弹「输入备份主密码」对话框。 */
        val pickedJson: String? = null,
        val busy: Boolean = false,
        val error: String? = null,
        /** 密码验证通过、待用户确认导入模式。 */
        val verified: Pair<BackupManager.ImportSummary, JSONObject>? = null,
        /** 导入模式，默认更安全的「合并」，用户可在确认弹窗里切换为整库覆盖。 */
        val mode: BackupManager.ImportMode = BackupManager.ImportMode.MERGE
    )

    private val _import = MutableStateFlow(ImportUi())
    val import = _import.asStateFlow()

    fun setImportMode(mode: BackupManager.ImportMode) {
        _import.value = _import.value.copy(mode = mode)
    }

    /**
     * SAF 选中的 `.boxkey`：限流读取（上限 [BackupUploader.MAX_UPLOAD_BYTES]）后再交给导入对话框。
     * 逐块读取并提前中止，避免用户误选大文件时 `readBytes()` 一次性撑爆堆内存。
     */
    fun onFilePicked(uri: Uri) {
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val (name, mime, text) = withContext(Dispatchers.IO) {
                    val displayName = ExportDirectoryManager.queryDisplayName(app, uri)
                    val mimeType = ExportDirectoryManager.queryMimeType(app, uri)
                    val bytes = readBoundedBytes(uri, BackupUploader.MAX_UPLOAD_BYTES)
                        ?: return@withContext Triple(displayName, mimeType, null)
                    Triple(displayName, mimeType, bytes.toString(Charsets.UTF_8))
                }
                if (text == null) {
                    _message.value =
                        "备份文件过大（上限 ${BackupUploader.MAX_UPLOAD_BYTES / 1024 / 1024} MB）"
                    return@launch
                }
                val detected = ExportFileRecognition.detectFileKind(name, mime, text.take(4096))
                if (detected == ExportDirKind.CSV) {
                    _message.value = "识别到这是 CSV 账号文件，请使用「从 CSV 导入账号」"
                    return@launch
                }
                if (detected != ExportDirKind.BACKUP && !ExportFileRecognition.looksLikeBoxKeyEnvelope(text)) {
                    _message.value = "未识别为有效的 .boxkey 密盒备份文件"
                    return@launch
                }
                _import.value = ImportUi(pickedJson = text)
            } catch (e: Exception) {
                _message.value = "读取文件失败：${e.message}"
            }
        }
    }

    fun dismissImport() {
        if (!_import.value.busy) _import.value = ImportUi()
    }

    /** 用备份时的主密码解密校验；成功后进入确认替换步骤。 */
    fun tryImport(password: String) {
        val json = _import.value.pickedJson ?: return
        if (_import.value.busy) return
        viewModelScope.launch {
            _import.value = _import.value.copy(busy = true, error = null)
            try {
                val payload = withContext(Dispatchers.IO) {
                    container.backupManager(
                        (container.vaultManager.state.value as? VaultState.Unlocked)?.vault
                            ?: throw IllegalStateException("金库未解锁")
                    ).decryptPayload(json, password)
                }
                val summary = BackupManager.ImportSummary(
                    accounts = payload.optJSONArray("accounts")?.length() ?: 0,
                    aiConfigs = payload.optJSONArray("aiConfigs")?.length() ?: 0,
                    prompts = payload.optJSONArray("prompts")?.length() ?: 0,
                    totps = payload.optJSONArray("totps")?.length() ?: 0
                )
                _import.value = _import.value.copy(busy = false, verified = summary to payload)
            } catch (e: BackupEnvelope.WrongPasswordException) {
                _import.value = _import.value.copy(busy = false, error = "主密码错误")
            } catch (e: Exception) {
                _import.value = _import.value.copy(busy = false, error = e.message ?: "解析失败")
            }
        }
    }

    fun confirmImport() {
        val verified = _import.value.verified ?: return
        if (_import.value.busy) return
        val mode = _import.value.mode
        viewModelScope.launch {
            _import.value = _import.value.copy(busy = true, error = null)
            try {
                val session = (container.vaultManager.state.value as? VaultState.Unlocked)?.vault
                    ?: throw IllegalStateException("金库未解锁")
                val summary = withContext(Dispatchers.IO) {
                    container.backupManager(session).import(verified.second, mode)
                }
                _import.value = ImportUi()
                _message.value = when (mode) {
                    BackupManager.ImportMode.MERGE -> {
                        val added = summary.accounts + summary.aiConfigs + summary.prompts + summary.totps
                        val skippedSuffix =
                            if (summary.skipped > 0) "，跳过重复 ${summary.skipped} 项" else ""
                        "合并导入完成：新增 $added 项（账号 ${summary.accounts} / AI ${summary.aiConfigs} / " +
                            "提示词 ${summary.prompts} / 2FA ${summary.totps}）" + skippedSuffix
                    }

                    BackupManager.ImportMode.OVERWRITE ->
                        "已覆盖导入 ${summary.accounts} 个账号、${summary.aiConfigs} 个 AI 配置、" +
                            "${summary.prompts} 条提示词、${summary.totps} 个 2FA"
                }
            } catch (e: Exception) {
                _import.value = _import.value.copy(busy = false, error = "导入失败：${e.message}")
            }
        }
    }

    // ---- 离线 CSV 导入（Chrome / Edge / Bitwarden / 通用中文表格） ----

    /** CSV 导入的预检结果与确认选项；[result] 非空即界面弹出确认框。 */
    data class CsvImportUi(
        val result: CsvParseResult? = null,
        val duplicateCount: Int = 0,
        val totpCount: Int = 0,
        val folderCount: Int = 0,
        val createGroups: Boolean = true,
        val importTotps: Boolean = true,
        val busy: Boolean = false,
        val error: String? = null
    )

    private val _csvImport = MutableStateFlow(CsvImportUi())
    val csvImport: StateFlow<CsvImportUi> = _csvImport.asStateFlow()

    fun setCsvCreateGroups(enabled: Boolean) {
        _csvImport.value = _csvImport.value.copy(createGroups = enabled)
    }

    fun setCsvImportTotps(enabled: Boolean) {
        _csvImport.value = _csvImport.value.copy(importTotps = enabled)
    }

    fun dismissCsvImport() {
        if (!_csvImport.value.busy) _csvImport.value = CsvImportUi()
    }

    /**
     * SAF 选中的 CSV：限流读取 → 离线解析 → 与当前金库比对去重 / 2FA / 文件夹数量。
     *
     * 只有预检通过（至少识别出一条账号）才进入确认弹窗；上限 10 MB 是为了避免
     * 超大文件把 `readBytes()` 撑爆堆内存 —— 这里是逐块读取并提前中止。
     */
    fun onCsvFilePicked(uri: Uri) {
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val (name, mime, rawText) = withContext(Dispatchers.IO) {
                    val displayName = ExportDirectoryManager.queryDisplayName(app, uri)
                    val mimeType = ExportDirectoryManager.queryMimeType(app, uri)
                    val bytes = readBoundedBytes(uri, MAX_CSV_BYTES)
                        ?: return@withContext Triple(displayName, mimeType, null)
                    Triple(displayName, mimeType, bytes.toString(Charsets.UTF_8))
                }
                if (rawText == null) {
                    _message.value = "CSV 文件过大（上限 10 MB）"
                    return@launch
                }
                val detected = ExportFileRecognition.detectFileKind(name, mime, rawText.take(4096))
                if (detected == ExportDirKind.BACKUP) {
                    _message.value = "识别到这是 .boxkey 加密备份文件，请使用「导入备份文件」"
                    return@launch
                }
                val parsed = withContext(Dispatchers.IO) {
                    CsvImporter.parse(rawText)
                }
                if (parsed.rows.isEmpty()) {
                    _message.value = "未在 CSV 中识别到可导入的账号条目"
                    return@launch
                }
                val session = unlocked() ?: run {
                    _message.value = "金库未解锁"
                    return@launch
                }
                val (duplicateCount, totpCount) = withContext(Dispatchers.IO) {
                    val existing = session.accounts.observeAll("", null, GroupFilter.ALL).first()
                    // seen 同时承担「库内已存在」与「CSV 内部自身重复」两种判重
                    val seen = existing.mapTo(mutableSetOf<String>()) { CsvImporter.dedupKey(it.entry) }
                    var duplicates = 0
                    var totps = 0
                    parsed.rows.forEach { row ->
                        if (!seen.add(CsvImporter.dedupKey(row))) duplicates++
                        val raw = row.totpRaw
                        if (!raw.isNullOrBlank() &&
                            (TotpGenerator.parseOtpAuthUri(raw) != null || TotpGenerator.isValidSecret(raw))
                        ) {
                            totps++
                        }
                    }
                    duplicates to totps
                }
                val folderCount = parsed.rows.mapNotNull { it.folder }.distinct().size
                _csvImport.value = CsvImportUi(
                    result = parsed,
                    duplicateCount = duplicateCount,
                    totpCount = totpCount,
                    folderCount = folderCount
                )
            } catch (e: Exception) {
                _message.value = "读取 CSV 失败：${e.message}"
            }
        }
    }

    /**
     * 逐块读取文件字节（64 KB 缓冲）；一旦累计超过 [maxBytes] 立即终止并返回 `null`，
     * 调用方按「文件过大」提示，避免一次性把整个超大文件读进内存。
     */
    private fun readBoundedBytes(uri: Uri, maxBytes: Int): ByteArray? {
        val resolver = getApplication<Application>().contentResolver
        val input = resolver.openInputStream(uri) ?: throw IllegalStateException("无法读取文件")
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) return@use null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    /**
     * 执行导入：账号与 2FA 都按各自的去重指纹跳过重复项，绝不复写既有条目。
     * 文件夹 → 分组只在真正用到时按需创建（同名分组由仓库层去重）。
     */
    fun confirmCsvImport() {
        val ui = _csvImport.value
        val result = ui.result
        if (result == null || ui.busy) return
        val session = unlocked() ?: run {
            _csvImport.value = ui.copy(error = "金库未解锁")
            return
        }
        _csvImport.value = ui.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val counts = withContext(Dispatchers.IO) {
                    val seenAccountKeys = session.accounts
                        .observeAll("", null, GroupFilter.ALL).first()
                        .mapTo(mutableSetOf<String>()) { CsvImporter.dedupKey(it.entry) }
                    val seenTotpKeys = session.totps
                        .observeAll("", GroupFilter.ALL).first()
                        .mapTo(mutableSetOf<String>()) { totpDedupKey(it.secret, it.issuer, it.account) }
                    val folderToGroupId = mutableMapOf<String, Long>()
                    var addedAccounts = 0
                    var addedTotps = 0
                    var skippedDup = 0

                    for (row in result.rows) {
                        if (!seenAccountKeys.add(CsvImporter.dedupKey(row))) {
                            skippedDup++
                            continue
                        }
                        val folder = row.folder
                        val gid: Long? = if (ui.createGroups && folder != null) {
                            folderToGroupId[folder]
                                ?: session.groups.create(GroupScope.ACCOUNT, folder)?.also {
                                    folderToGroupId[folder] = it
                                }
                        } else {
                            null
                        }
                        session.accounts.save(
                            AccountEntry(
                                title = row.title,
                                username = row.username,
                                password = row.password,
                                email = row.email,
                                phone = row.phone,
                                websiteUrl = row.websiteUrl,
                                notes = row.notes,
                                groupId = gid,
                                pinned = row.pinned
                            ),
                            emptyList(),
                            emptyList()
                        )
                        addedAccounts++

                        val rawTotp = row.totpRaw
                        if (ui.importTotps && !rawTotp.isNullOrBlank()) {
                            val totpEntry = buildImportedTotp(rawTotp, row.title, row.username)
                            if (totpEntry != null && seenTotpKeys.add(
                                    totpDedupKey(totpEntry.secret, totpEntry.issuer, totpEntry.account)
                                )
                            ) {
                                session.totps.save(totpEntry)
                                addedTotps++
                            }
                        }
                    }
                    ImportCounts(addedAccounts, addedTotps, skippedDup)
                }
                _csvImport.value = CsvImportUi()
                _message.value = buildString {
                    append("CSV 导入完成：新增 ${counts.accounts} 个账号")
                    if (counts.totps > 0) append("、${counts.totps} 个 2FA")
                    if (counts.skippedDup > 0) append("，跳过重复 ${counts.skippedDup} 条")
                }
            } catch (e: Exception) {
                _csvImport.value = _csvImport.value.copy(busy = false, error = "导入失败：${e.message}")
            }
        }
    }

    private data class ImportCounts(val accounts: Int, val totps: Int, val skippedDup: Int)

    /**
     * 把 CSV 的 TOTP 原文转成条目：优先解析完整 `otpauth://` URI（保留算法 / 位数 / 周期），
     * 退化为裸 Base32 密钥（SHA1 / 6 位 / 30 秒）。两处 issuer / account 为空时回落到账号字段。
     */
    private fun buildImportedTotp(raw: String, fallbackIssuer: String, fallbackAccount: String): TotpEntry? {
        val parsed = TotpGenerator.parseOtpAuthUri(raw)
        if (parsed != null) {
            return TotpEntry(
                issuer = parsed.issuer.ifBlank { fallbackIssuer },
                account = parsed.account.ifBlank { fallbackAccount },
                secret = TotpGenerator.normalizeSecret(parsed.secret).trimEnd('='),
                algorithm = parsed.algorithm.name,
                digits = parsed.digits,
                period = parsed.period
            )
        }
        if (!TotpGenerator.isValidSecret(raw)) return null
        return TotpEntry(
            issuer = fallbackIssuer,
            account = fallbackAccount,
            secret = TotpGenerator.normalizeSecret(raw).trimEnd('='),
            algorithm = TotpAlgorithm.SHA1.name,
            digits = 6,
            period = 30
        )
    }

    /** 2FA 去重指纹：密钥归一化 + issuer / account 小写，与账号指纹同用 Unit Separator 分隔。 */
    private fun totpDedupKey(secret: String, issuer: String, account: String): String =
        TotpGenerator.normalizeSecret(secret).trimEnd('=') + "\u001F" +
            issuer.trim().lowercase() + "\u001F" + account.trim().lowercase()

    // ---- 导出文件夹管理与 .boxkey / .csv 文件识别 ----

    data class ExportFoldersUi(
        val openKind: ExportDirKind? = null,
        val backupDirValid: Boolean = false,
        val csvDirValid: Boolean = false,
        val backupFileCount: Int = 0,
        val csvFileCount: Int = 0,
        val loading: Boolean = false,
        val files: List<ExportedFolderFile> = emptyList()
    )

    private val _exportFolders = MutableStateFlow(ExportFoldersUi())
    val exportFolders: StateFlow<ExportFoldersUi> = _exportFolders.asStateFlow()

    /** 扫描两个导出目录的权限有效性与已识别文件数；若目录面板正开着，同步刷新当前列表。 */
    fun refreshExportFolders() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val backupUri = container.settings.backupExportDirUri.value
            val csvUri = container.settings.csvExportDirUri.value
            val openKind = _exportFolders.value.openKind
            val snapshot = withContext(Dispatchers.IO) {
                val backupValid = ExportDirectoryManager.hasValidTreePermission(app, backupUri)
                val csvValid = ExportDirectoryManager.hasValidTreePermission(app, csvUri)
                val backupFiles = if (backupValid) {
                    ExportDirectoryManager.listRecognizedFiles(app, backupUri, ExportDirKind.BACKUP)
                } else emptyList()
                val csvFiles = if (csvValid) {
                    ExportDirectoryManager.listRecognizedFiles(app, csvUri, ExportDirKind.CSV)
                } else emptyList()
                val activeList = when (openKind) {
                    ExportDirKind.BACKUP -> backupFiles
                    ExportDirKind.CSV -> csvFiles
                    null -> emptyList()
                }
                ExportFoldersUi(
                    openKind = openKind,
                    backupDirValid = backupValid,
                    csvDirValid = csvValid,
                    backupFileCount = backupFiles.size,
                    csvFileCount = csvFiles.size,
                    loading = false,
                    files = activeList
                )
            }
            _exportFolders.value = snapshot.copy(openKind = _exportFolders.value.openKind)
        }
    }

    /** 打开备份或 CSV 导出文件夹面板并现场识别目录中的对应文件。 */
    fun openExportFolderBrowser(kind: ExportDirKind) {
        _exportFolders.value = _exportFolders.value.copy(openKind = kind, loading = true)
        refreshExportFolders()
    }

    fun closeExportFolderBrowser() {
        _exportFolders.value = _exportFolders.value.copy(openKind = null, loading = false)
    }

    /** 选定加密备份或 CSV 导出目录并持久化 SAF 树权限。 */
    fun onExportDirSelected(kind: ExportDirKind, uri: Uri?) {
        if (uri == null) return
        val app = getApplication<Application>()
        val newUriStr = uri.toString()
        val oldUri = when (kind) {
            ExportDirKind.BACKUP -> container.settings.backupExportDirUri.value
            ExportDirKind.CSV -> container.settings.csvExportDirUri.value
        }
        val otherUri = when (kind) {
            ExportDirKind.BACKUP -> container.settings.csvExportDirUri.value
            ExportDirKind.CSV -> container.settings.backupExportDirUri.value
        }
        if (oldUri != null && oldUri != newUriStr && oldUri != otherUri) {
            ExportDirectoryManager.releasePersistablePermission(app, oldUri)
        }
        when (kind) {
            ExportDirKind.BACKUP -> container.settings.setBackupExportDirUri(newUriStr)
            ExportDirKind.CSV -> container.settings.setCsvExportDirUri(newUriStr)
        }
        val label = ExportDirectoryManager.formatTreeUri(newUriStr) ?: newUriStr
        _message.value = when (kind) {
            ExportDirKind.BACKUP -> "备份导出目录已设为：$label"
            ExportDirKind.CSV -> "CSV 导出目录已设为：$label"
        }
        refreshExportFolders()
    }

    /** 清除自定义导出目录，恢复为每次导出由系统文件选择器指定位置。 */
    fun clearExportDir(kind: ExportDirKind) {
        val app = getApplication<Application>()
        val oldUri = when (kind) {
            ExportDirKind.BACKUP -> container.settings.backupExportDirUri.value
            ExportDirKind.CSV -> container.settings.csvExportDirUri.value
        }
        val otherUri = when (kind) {
            ExportDirKind.BACKUP -> container.settings.csvExportDirUri.value
            ExportDirKind.CSV -> container.settings.backupExportDirUri.value
        }
        when (kind) {
            ExportDirKind.BACKUP -> container.settings.setBackupExportDirUri(null)
            ExportDirKind.CSV -> container.settings.setCsvExportDirUri(null)
        }
        if (oldUri != null && oldUri != otherUri) {
            ExportDirectoryManager.releasePersistablePermission(app, oldUri)
        }
        _message.value = when (kind) {
            ExportDirKind.BACKUP -> "已清除备份默认目录，下次导出将手动选择位置"
            ExportDirKind.CSV -> "已清除 CSV 默认目录，下次导出将手动选择位置"
        }
        refreshExportFolders()
    }

    /** 从目录识别列表直接导入 `.boxkey` 备份或 `.csv` 账号文件。 */
    fun importFromFolderFile(file: ExportedFolderFile) {
        closeExportFolderBrowser()
        when (file.kind) {
            ExportDirKind.BACKUP -> onFilePicked(file.uri)
            ExportDirKind.CSV -> onCsvFilePicked(file.uri)
        }
    }

    /** 删除导出目录中已识别的单个 `.boxkey` 或 `.csv` 文件并刷新列表。 */
    fun deleteExportedFile(file: ExportedFolderFile) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                ExportDirectoryManager.deleteFile(app, file.uri)
            }
            _message.value = if (ok) "已删除 ${file.displayName}" else "删除失败：文件可能已被移动或无写入权限"
            refreshExportFolders()
        }
    }

    /**
     * 承接外部文件管理器点开的 `.boxkey` / `.csv` 文件：
     * 自动识别文件类型并路由至对应的加密恢复或 CSV 导入预检流程。
     */
    fun onExternalFileReceived(uri: Uri, hintedKind: ExportDirKind?) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val resolvedKind = hintedKind ?: withContext(Dispatchers.IO) {
                val name = ExportDirectoryManager.queryDisplayName(app, uri)
                val mime = ExportDirectoryManager.queryMimeType(app, uri)
                val preview = runCatching {
                    readBoundedBytes(uri, 8192)?.toString(Charsets.UTF_8)
                }.getOrNull()
                ExportFileRecognition.detectFileKind(name, mime, preview)
            }
            when (resolvedKind) {
                ExportDirKind.BACKUP -> onFilePicked(uri)
                ExportDirKind.CSV -> onCsvFilePicked(uri)
                null -> _message.value = "未识别的文件格式，仅支持 .boxkey 备份文件与 .csv 账号表格"
            }
        }
    }

    // ---- 自动备份与服务器上传（ADR-008，每 7 天一次） ----

    /** 本地自动备份的一份文件（只读快照，恢复/删除按文件名定位）。 */
    data class LocalBackupItem(
        val name: String,
        val sizeBytes: Long,
        val modifiedAt: Long
    )

    data class AutoBackupUi(
        val autoEnabled: Boolean = false,
        val serverUrl: String = "",
        val hasToken: Boolean = false,
        val lastSuccessAt: Long? = null,
        val lastFile: String? = null,
        val lastError: String? = null,
        /** 是否已到期（到期但本次会话未经主密码解锁时，需用户点「立即备份并上传」）。 */
        val due: Boolean = true,
        val nextText: String = "",
        val localCount: Int = 0,
        val localFiles: List<LocalBackupItem> = emptyList(),
        val promptImageBytes: Long = 0L,
        val busy: Boolean = false,
        val serverDialogOpen: Boolean = false,
        val passwordDialogOpen: Boolean = false,
        val lastResult: String? = null
    )

    private val _auto = MutableStateFlow(AutoBackupUi())
    val auto: StateFlow<AutoBackupUi> = _auto.asStateFlow()

    init {
        refreshAutoBackup()
        refreshExportFolders()
    }

    private fun unlocked() = (container.vaultManager.state.value as? VaultState.Unlocked)?.vault

    fun refreshAutoBackup() {
        val session = unlocked() ?: return
        viewModelScope.launch {
            // 逾期状态与首页角标共用 autoBackup.overdue 单一来源：开关/手动备份后立即同步
            runCatching { container.autoBackup.refreshOverdue(session) }
            val cfg = session.backupConfig.get()
            val now = System.currentTimeMillis()
            val localFiles = withContext(Dispatchers.IO) {
                container.autoBackup.listAutoFiles().map { file ->
                    LocalBackupItem(
                        name = file.name,
                        sizeBytes = file.length(),
                        modifiedAt = file.lastModified()
                    )
                }
            }
            val promptImageBytes = withContext(Dispatchers.IO) {
                runCatching { BackupManager(session.db).estimatePromptImageBytes() }.getOrDefault(0L)
            }
            _auto.value = _auto.value.copy(
                autoEnabled = cfg.autoEnabled,
                serverUrl = cfg.serverUrl.orEmpty(),
                hasToken = !cfg.serverToken.isNullOrBlank(),
                lastSuccessAt = cfg.lastSuccessAt,
                lastFile = cfg.lastFile,
                lastError = cfg.lastError,
                due = AutoBackupPolicy.isDue(cfg.lastSuccessAt, now),
                nextText = AutoBackupPolicy.describe(cfg.lastSuccessAt, now),
                localCount = localFiles.size,
                localFiles = localFiles,
                promptImageBytes = promptImageBytes
            )
        }
    }

    /**
     * 直接用一份本地自动备份走现有导入流程：只读取文本进 [ImportUi.pickedJson]，
     * 之后仍必须输入备份主密码解密 + 二次确认导入模式，安全边界不变。
     */
    fun importLocalAutoBackup(fileName: String) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    // 只接受纯文件名，避免目录穿越读到备份目录之外的文件。
                    if (File(fileName).name != fileName) throw IllegalStateException("非法的备份文件名")
                    val file = File(container.autoBackup.dir, fileName)
                    if (!file.isFile) throw IllegalStateException("备份文件不存在")
                    file.readText(Charsets.UTF_8)
                }
                if (text.isBlank()) throw IllegalStateException("备份文件为空")
                _import.value = ImportUi(pickedJson = text)
            } catch (e: Exception) {
                _message.value = "读取本地备份失败：${e.message}"
            }
        }
    }

    fun deleteLocalAutoBackup(fileName: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                container.autoBackup.deleteAutoFile(fileName)
            }
            if (ok) {
                _message.value = "已删除本地备份"
                refreshAutoBackup()
            } else {
                _message.value = "删除失败：文件不存在或无法删除"
            }
        }
    }

    fun setAutoEnabled(enabled: Boolean) {
        val session = unlocked() ?: return
        viewModelScope.launch {
            session.backupConfig.setAutoEnabled(enabled)
            _message.value = if (enabled) {
                "自动备份已开启：每 ${AutoBackupPolicy.PERIOD_DAYS} 天一次，在下次主密码解锁时执行"
            } else {
                "自动备份已关闭"
            }
            refreshAutoBackup()
        }
    }

    fun openServerDialog() {
        _auto.value = _auto.value.copy(serverDialogOpen = true)
    }

    fun dismissServerDialog() {
        _auto.value = _auto.value.copy(serverDialogOpen = false)
    }

    /** [token] 传 null 表示保留已存令牌（对话框不回显机密，避免误清空）。 */
    fun saveServer(url: String, token: String?) {
        val session = unlocked() ?: return
        val trimmedUrl = url.trim()
        // 公网地址必须 HTTPS；仅局域网（私网 IP / localhost）允许明文 HTTP。
        if (trimmedUrl.isNotEmpty() && !BackupUploader.isSafeUploadUrl(trimmedUrl)) {
            _message.value = "公网备份地址必须使用 HTTPS（仅局域网允许 HTTP）"
            return
        }
        viewModelScope.launch {
            val current = session.backupConfig.get()
            val effectiveToken = token?.trim()?.ifEmpty { null } ?: current.serverToken
            session.backupConfig.setServer(trimmedUrl, effectiveToken)
            _auto.value = _auto.value.copy(serverDialogOpen = false)
            _message.value = if (trimmedUrl.isBlank()) "已清空服务器地址（之后只做本地备份）" else "服务器配置已保存"
            refreshAutoBackup()
        }
    }

    fun openBackupPasswordDialog() {
        _auto.value = _auto.value.copy(passwordDialogOpen = true)
    }

    fun dismissBackupPasswordDialog() {
        _auto.value = _auto.value.copy(passwordDialogOpen = false)
    }

    /** 立即备份并上传（需主密码；先校验，防止用错密码生成一份永远打不开的备份）。 */
    fun backupNow(password: String, onDone: (Boolean) -> Unit) {
        if (_auto.value.busy) return
        // 与更改主密码 / 导出共享同一份失败冷却，冷却中直接拒绝，绝不再触发一次 KDF 校验
        checkSensitivePasswordCooldown()?.let { cooling ->
            _auto.value = _auto.value.copy(busy = false, lastResult = cooling)
            onDone(false)
            return
        }
        viewModelScope.launch {
            _auto.value = _auto.value.copy(busy = true, lastResult = null)
            val outcome = container.autoBackup.runManual(password)
            val ok = outcome is AutoBackupCoordinator.Outcome.Done
            if (ok) {
                resetSensitivePasswordFailures()
            } else if (outcome is AutoBackupCoordinator.Outcome.Failed &&
                outcome.reason.contains("主密码错误")
            ) {
                // runManual 内部以主密码校验作为前置门槛，这里依据其失败原因累计失败次数
                recordSensitivePasswordFailure()
            }
            _auto.value = _auto.value.copy(
                busy = false,
                passwordDialogOpen = false,
                lastResult = describeOutcome(outcome)
            )
            refreshAutoBackup()
            onDone(ok)
        }
    }

    /** 重试上传：本地文件已加密，直接重传，**不需要主密码**，也不重新加密。 */
    fun retryUpload() {
        if (_auto.value.busy) return
        viewModelScope.launch {
            _auto.value = _auto.value.copy(busy = true, lastResult = null)
            val outcome = container.autoBackup.retryUploadLatest()
            _auto.value = _auto.value.copy(busy = false, lastResult = describeOutcome(outcome))
            refreshAutoBackup()
        }
    }

    fun clearLastResult() {
        _auto.value = _auto.value.copy(lastResult = null)
    }

    private fun describeOutcome(outcome: AutoBackupCoordinator.Outcome): String = when (outcome) {
        is AutoBackupCoordinator.Outcome.Done ->
            "已生成 ${outcome.fileName}（${outcome.bytes / 1024}KB）；${outcome.uploadNote}"

        is AutoBackupCoordinator.Outcome.Failed -> "失败：${outcome.reason}"
    }

    fun clearMessage() {
        _message.value = null
    }

    val versionName: String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }
}
