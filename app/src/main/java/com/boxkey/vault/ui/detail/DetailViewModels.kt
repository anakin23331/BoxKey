package com.boxkey.vault.ui.detail

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.ai.AiProtocol
import com.boxkey.vault.ai.AiSnippetGenerator
import com.boxkey.vault.ai.ConnectivityTester
import com.boxkey.vault.data.AccountPlatformGrouper
import com.boxkey.vault.data.AccountRepository
import com.boxkey.vault.data.AccountSibling
import com.boxkey.vault.data.AccountTotpMatcher
import com.boxkey.vault.data.AiConfigRepository
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.GroupRepository
import com.boxkey.vault.data.LinkedTotpMatch
import com.boxkey.vault.data.TotpRepository
import com.boxkey.vault.data.db.AccountFull
import com.boxkey.vault.data.db.AiConfigFull
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.vault.CsvExportAccount
import com.boxkey.vault.vault.CsvExporter
import com.boxkey.vault.vault.ExportDirectoryManager
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AccountDetailViewModel(
    private val app: Application,
    private val accounts: AccountRepository,
    private val groups: GroupRepository,
    private val totps: TotpRepository
) : AndroidViewModel(app) {

    data class Ui(
        val data: AccountFull? = null,
        val deleted: Boolean = false,
        val groupName: String? = null,
        /** 与该账号严格隔离匹配后的 2FA 条目（含命中来源，最多 3 条），用于详情页内嵌实时验证码。 */
        val linkedTotps: List<LinkedTotpMatch> = emptyList(),
        /** 同平台兄弟账号（含自身；仅总数 ≥ 2 时非空），用于详情页顶部一键原地切号。 */
        val siblings: List<AccountSibling> = emptyList()
    )

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    private val container = (app as BoxKeyApp).container

    /** CSV 导出目录 URI（与设置页共享同一份持久化配置）。 */
    val csvExportDirUri: StateFlow<String?> = container.settings.csvExportDirUri

    /** 本机是否已绑定可用的强生物识别，决定导出 CSV 时是否展示生物识别验证入口。 */
    val biometricBound: StateFlow<Boolean> = container.vaultManager.biometricBound

    /** 详情页单号 / 同平台批量 CSV 导出的验证与落盘状态机。 */
    data class CsvExportUi(
        val targetIds: List<Long> = emptyList(),
        val platformTitle: String = "",
        val authDialogOpen: Boolean = false,
        val passwordMode: Boolean = false,
        val csvDirValid: Boolean = false,
        val busy: Boolean = false,
        val error: String? = null,
        /** 未设置默认 CSV 目录时，验证通过后交由 SAF CreateDocument 写入的 (文件名, CSV 文本)。 */
        val pendingSafCsv: Pair<String, String>? = null
    )

    private val _csvExport = MutableStateFlow(CsvExportUi())
    val csvExport: StateFlow<CsvExportUi> = _csvExport.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    private var passwordFailures = 0
    private var passwordNextAttemptAt = 0L

    private var currentId: Long = -1
    private var loadJob: Job? = null

    fun load(id: Long) {
        if (currentId == id && loadJob?.isActive == true && _ui.value.data != null) return
        currentId = id
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            accounts.touch(id) // 查看详情计入最近使用（PRD 3.3）
            combine(
                accounts.observeFullById(id),
                groups.observeByScope(GroupScope.ACCOUNT),
                totps.observeAll("", GroupFilter.ALL),
                accounts.observeAll("", null)
            ) { w, allGroups, allTotps, allAccounts ->
                val groupName = allGroups.firstOrNull { it.id == w?.entry?.groupId }?.name
                val linked = AccountTotpMatcher.match(w, allTotps)
                val siblings = AccountPlatformGrouper.findSiblings(
                    current = w?.entry,
                    allAccounts = allAccounts.map { it.entry }
                )
                LoadedAccountState(w, groupName, linked, siblings)
            }.collect { loaded ->
                _ui.update {
                    it.copy(
                        data = loaded.data,
                        groupName = loaded.groupName,
                        linkedTotps = loaded.linkedTotps,
                        siblings = loaded.siblings
                    )
                }
            }
        }
    }

    private data class LoadedAccountState(
        val data: AccountFull?,
        val groupName: String?,
        val linkedTotps: List<LinkedTotpMatch>,
        val siblings: List<AccountSibling>
    )

    /** 内嵌 2FA 的复制：写剪贴板并同时记录 2FA / 账号的最近使用时间。 */
    fun copyTotp(code: String, totpId: Long) {
        copyToClipboard(app, "验证码", code)
        viewModelScope.launch {
            totps.touch(totpId)
            accounts.touch(currentId)
        }
    }

    fun copy(label: String, value: String, sensitive: Boolean = true) {
        copyToClipboard(app, label, value, sensitive)
        viewModelScope.launch { accounts.touch(currentId) }
    }

    /** 删除单条历史密码（v10）：删完由 observeFullById 自动回流刷新列表。 */
    fun deletePasswordHistory(historyId: Long) {
        viewModelScope.launch { accounts.deletePasswordHistory(historyId) }
    }

    /** 清空该账号的全部历史密码（v10）：仅作用于当前查看的账号。 */
    fun clearPasswordHistory() {
        viewModelScope.launch { accounts.clearPasswordHistory(currentId) }
    }

    fun togglePin() {
        val d = _ui.value.data ?: return
        viewModelScope.launch { accounts.setPinned(d.entry.id, !d.entry.pinned) }
    }

    fun delete() {
        viewModelScope.launch {
            accounts.delete(currentId)
            _ui.update { it.copy(deleted = true) }
        }
    }

    // ---- 账号详情页明文 CSV 导出（单号直出 / 同平台多号批量勾选 + 生物识别或主密码验证） ----

    fun clearFeedback() {
        _feedback.value = null
    }

    /** 检查当前保存的 CSV 导出目录权限是否仍有效。 */
    fun refreshCsvExportDirValidity() {
        val dirUri = container.settings.csvExportDirUri.value
        viewModelScope.launch {
            val valid = withContext(Dispatchers.IO) {
                ExportDirectoryManager.hasValidTreePermission(app, dirUri)
            }
            _csvExport.update { it.copy(csvDirValid = valid) }
        }
    }

    /** 导出流程内直接选择或更换 CSV 导出目录。 */
    fun onCsvExportDirSelected(uri: Uri?) {
        if (uri == null) return
        val newUriStr = uri.toString()
        val oldUri = container.settings.csvExportDirUri.value
        val backupUri = container.settings.backupExportDirUri.value
        if (oldUri != null && oldUri != newUriStr && oldUri != backupUri) {
            ExportDirectoryManager.releasePersistablePermission(app, oldUri)
        }
        container.settings.setCsvExportDirUri(newUriStr)
        val label = ExportDirectoryManager.formatTreeUri(newUriStr) ?: newUriStr
        _feedback.value = "CSV 导出目录已设为：$label"
        refreshCsvExportDirValidity()
    }

    /** 清除默认 CSV 目录，回退为每次导出手动选位置。 */
    fun clearCsvExportDir() {
        val oldUri = container.settings.csvExportDirUri.value
        val backupUri = container.settings.backupExportDirUri.value
        container.settings.setCsvExportDirUri(null)
        if (oldUri != null && oldUri != backupUri) {
            ExportDirectoryManager.releasePersistablePermission(app, oldUri)
        }
        _csvExport.update { it.copy(csvDirValid = false) }
        _feedback.value = "已清除 CSV 默认目录，下次导出将手动选择位置"
    }

    /** 发起单账号或批量同平台账号的 CSV 导出鉴权确认。 */
    fun requestCsvExport(targetIds: List<Long>) {
        val cleanIds = targetIds.distinct()
        if (cleanIds.isEmpty()) return
        val title = _ui.value.data?.entry?.title.orEmpty().ifBlank { "account" }
        val preferPassword = !container.vaultManager.biometricBound.value
        _csvExport.value = CsvExportUi(
            targetIds = cleanIds,
            platformTitle = title,
            authDialogOpen = true,
            passwordMode = preferPassword
        )
        refreshCsvExportDirValidity()
    }

    fun switchCsvAuthToPassword() {
        _csvExport.update { it.copy(passwordMode = true, error = null) }
    }

    fun dismissCsvExportDialog() {
        if (!_csvExport.value.busy) {
            _csvExport.value = CsvExportUi(csvDirValid = _csvExport.value.csvDirValid)
        }
    }

    /** 生物识别硬件鉴权导出 CSV：必须通过真实 Keystore Cipher 解密校验，点击取消按钮可切回主密码。 */
    fun verifyBiometricAndExportCsv(activity: FragmentActivity) {
        if (_csvExport.value.busy || _csvExport.value.targetIds.isEmpty()) return
        val material = container.vaultManager.prepareBiometricUnlock()
        if (material == null) {
            _csvExport.update {
                it.copy(passwordMode = true, error = "生物识别密钥暂不可用，请输入主密码验证")
            }
            return
        }
        container.beginRelockExemption()
        try {
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val cipher = result.cryptoObject?.cipher
                        if (cipher == null) {
                            container.endRelockExemption()
                            _csvExport.update { it.copy(error = "生物识别验证失败，请重试或改用主密码") }
                            return
                        }
                        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                val verified = withContext(Dispatchers.Default) {
                                    container.vaultManager.verifyBiometricCipher(cipher, material.ciphertext)
                                }
                                if (verified) {
                                    performCsvExportAfterAuth()
                                } else {
                                    _csvExport.update {
                                        it.copy(passwordMode = true, error = "生物识别校验未通过，请输入主密码")
                                    }
                                }
                            } finally {
                                container.endRelockExemption()
                            }
                        }
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        container.endRelockExemption()
                        when (errorCode) {
                            BiometricPrompt.ERROR_NEGATIVE_BUTTON -> {
                                _csvExport.update { it.copy(passwordMode = true, error = null) }
                            }
                            BiometricPrompt.ERROR_USER_CANCELED,
                            BiometricPrompt.ERROR_CANCELED -> {
                                // 用户主动取消时不显示错误
                            }
                            else -> {
                                _csvExport.update { it.copy(error = errString.toString()) }
                            }
                        }
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("验证身份以导出 CSV")
                .setSubtitle("CSV 包含明文密码，请验证本机生物识别")
                .setNegativeButtonText("改用主密码")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build()
            prompt.authenticate(info, BiometricPrompt.CryptoObject(material.cipher))
        } catch (_: Exception) {
            container.endRelockExemption()
            _csvExport.update { it.copy(passwordMode = true, error = "无法启动生物识别，请输入主密码验证") }
        }
    }

    /** 主密码鉴权导出 CSV（带渐进防爆破冷却）。 */
    fun verifyPasswordAndExportCsv(password: String) {
        if (_csvExport.value.busy || _csvExport.value.targetIds.isEmpty()) return
        val leftMs = passwordNextAttemptAt - SystemClock.elapsedRealtime()
        if (leftMs > 0L) {
            val leftSec = ((leftMs + 999L) / 1000L).coerceAtLeast(1L)
            _csvExport.update { it.copy(error = "密码错误次数过多，请 ${leftSec}s 后再试") }
            return
        }
        viewModelScope.launch {
            _csvExport.update { it.copy(busy = true, error = null) }
            val ok = withContext(Dispatchers.IO) {
                container.vaultManager.verifyPassword(password)
            }
            if (!ok) {
                passwordFailures++
                val penaltyMs = when {
                    passwordFailures <= 2 -> 0L
                    passwordFailures == 3 -> 5_000L
                    passwordFailures == 4 -> 15_000L
                    else -> 60_000L
                }
                if (penaltyMs > 0L) {
                    passwordNextAttemptAt = SystemClock.elapsedRealtime() + penaltyMs
                }
                _csvExport.update { it.copy(busy = false, error = "主密码错误") }
                return@launch
            }
            passwordFailures = 0
            passwordNextAttemptAt = 0L
            performCsvExportAfterAuth()
        }
    }

    /** 身份验证通过后生成 CSV；已配有效 CSV 目录则直接写入，否则拉起 SAF 创建文档。 */
    private suspend fun performCsvExportAfterAuth() {
        val state = _csvExport.value
        val targetIds = state.targetIds
        if (targetIds.isEmpty()) {
            _csvExport.update { it.copy(busy = false, authDialogOpen = false) }
            return
        }
        _csvExport.update { it.copy(busy = true, error = null) }
        try {
            val (fileName, csvText, count) = withContext(Dispatchers.IO) {
                val allAccounts = accounts.observeAll("", null).first()
                    .associate { it.entry.id to it.entry }
                val groupMap = groups.observeByScope(GroupScope.ACCOUNT).first()
                    .associate { it.id to it.name }
                val allTotps = totps.observeAll("", GroupFilter.ALL).first()

                val exportItems = targetIds.mapNotNull { id ->
                    val entry = allAccounts[id] ?: return@mapNotNull null
                    val matchedTotp = AccountTotpMatcher.matchEntry(entry, allTotps, limit = 1)
                        .firstOrNull()?.entry
                    CsvExportAccount(
                        entry = entry,
                        groupName = entry.groupId?.let { groupMap[it] },
                        linkedTotp = matchedTotp
                    )
                }
                if (exportItems.isEmpty()) throw IllegalStateException("未找到可导出的账号")
                val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date())
                val name = CsvExporter.buildFileName(
                    platformTitle = state.platformTitle,
                    accountCount = exportItems.size,
                    timestamp = timestamp
                )
                Triple(name, CsvExporter.export(exportItems), exportItems.size)
            }

            val savedDirUri = container.settings.csvExportDirUri.value
            val dirValid = savedDirUri != null && withContext(Dispatchers.IO) {
                ExportDirectoryManager.hasValidTreePermission(app, savedDirUri)
            }
            if (dirValid) {
                val written = withContext(Dispatchers.IO) {
                    ExportDirectoryManager.writeFileToTree(
                        context = app,
                        treeUriString = savedDirUri!!,
                        displayName = fileName,
                        mimeType = ExportDirectoryManager.MIME_CSV,
                        bytes = csvText.toByteArray(Charsets.UTF_8)
                    )
                }
                if (written.isSuccess) {
                    val info = written.getOrThrow()
                    _csvExport.value = CsvExportUi(csvDirValid = true)
                    _feedback.value = "已导出 $count 个账号至 ${info.folderDisplayName} / ${info.displayName}"
                    return
                }
            }

            // 未设默认目录或权限失效时，回退至系统 SAF 保存对话框
            _csvExport.value = CsvExportUi(
                csvDirValid = dirValid,
                pendingSafCsv = fileName to csvText
            )
        } catch (e: Exception) {
            _csvExport.update { it.copy(busy = false, error = "导出失败：${e.message}") }
        }
    }

    /** 系统 SAF 保存对话框返回后写入 CSV 文本；取消时清理待写缓存。 */
    fun writePendingSafCsvTo(uri: Uri?) {
        val pending = _csvExport.value.pendingSafCsv ?: return
        if (uri == null) {
            _csvExport.update { it.copy(pendingSafCsv = null) }
            _feedback.value = "已取消导出 CSV"
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use {
                        it.write(pending.second.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("无法打开输出流")
                }
                val savedName = withContext(Dispatchers.IO) {
                    ExportDirectoryManager.queryDisplayName(app, uri) ?: pending.first
                }
                _csvExport.update { it.copy(pendingSafCsv = null) }
                _feedback.value = "CSV 已导出：$savedName"
            } catch (e: Exception) {
                _csvExport.update { it.copy(pendingSafCsv = null) }
                _feedback.value = "写入 CSV 失败：${e.message}"
            }
        }
    }

    companion object {
        fun factory(vault: VaultSession) = viewModelFactory {
            initializer {
                AccountDetailViewModel(
                    app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    accounts = vault.accounts,
                    groups = vault.groups,
                    totps = vault.totps
                )
            }
        }
    }
}

class AiConfigDetailViewModel(
    private val app: Application,
    private val aiConfigs: AiConfigRepository,
    private val groups: GroupRepository
) : AndroidViewModel(app) {

    data class Ui(
        val data: AiConfigFull? = null,
        val deleted: Boolean = false,
        val groupName: String? = null
    )

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    /**
     * 连通性测试面板状态（v2 探测引擎）：
     * - 结果直接渲染在测试面板内（[report]），并同步按 Key ID 缓存在 [sessionReports]；
     * - 任意时刻均可取消正在运行的请求或关闭面板，绝不锁死用户交互。
     */
    data class TestState(
        val visible: Boolean = false,
        val selectedKeyIndex: Int = 0,
        val protocol: AiProtocol = AiProtocol.OPENAI,
        val protocolLockedByUser: Boolean = false,
        val mode: ConnectivityTester.ProbeMode = ConnectivityTester.ProbeMode.SMART,
        val openAiApiStyle: ConnectivityTester.OpenAiApiStyle = ConnectivityTester.OpenAiApiStyle.CHAT_COMPLETIONS,
        val selectedModel: String = "",
        val running: Boolean = false,
        val report: ConnectivityTester.ProbeReport? = null,
        val sessionReports: Map<Long, ConnectivityTester.ProbeReport> = emptyMap(),
        val latestReport: ConnectivityTester.ProbeReport? = null
    )

    private val _test = MutableStateFlow(TestState())
    val test = _test.asStateFlow()

    private var currentId: Long = -1
    private var testJob: Job? = null

    fun load(id: Long) {
        if (currentId == id && _ui.value.data != null) return
        currentId = id
        viewModelScope.launch {
            aiConfigs.touch(id)
            combine(aiConfigs.observeFullById(id), groups.observeByScope(GroupScope.AI)) { w, allGroups ->
                // 分组名实时跟随分组重命名 / 删除（删除后返回 null）
                w to allGroups.firstOrNull { it.id == w?.entry?.groupId }?.name
            }.collect { (w, groupName) ->
                _ui.update { it.copy(data = w, groupName = groupName) }
                _test.update { s ->
                    val keyCount = w?.keys?.size ?: 0
                    val clampedIndex = if (keyCount > 0) s.selectedKeyIndex.coerceIn(0, keyCount - 1) else 0
                    val validKeyIds = w?.keys?.map { it.id }?.toSet().orEmpty()
                    val prunedReports = s.sessionReports.filterKeys { it in validKeyIds }
                    s.copy(
                        selectedKeyIndex = clampedIndex,
                        sessionReports = prunedReports
                    )
                }
            }
        }
    }

    /**
     * 打开连通性测试面板；传入 [initialKeyIndex] 时直接定位到指定 Key，
     * 自动按 BaseURL + 模型推断协议，并还原该 Key 本次会话最近一次诊断报告（如有）。
     */
    fun showTestDialog(initialKeyIndex: Int? = null) {
        val d = _ui.value.data ?: return
        if (d.keys.isEmpty()) return
        testJob?.cancel()
        testJob = null

        val cur = _test.value
        val targetIndex = (initialKeyIndex ?: cur.selectedKeyIndex).coerceIn(0, d.keys.lastIndex)
        val targetKey = d.keys[targetIndex]
        val keepExistingModel = initialKeyIndex == null &&
            targetIndex == cur.selectedKeyIndex &&
            cur.selectedModel.isNotBlank()
        val initialModel = if (keepExistingModel) {
            cur.selectedModel
        } else {
            targetKey.models.firstOrNull().orEmpty()
        }
        val detectedProtocol = AiSnippetGenerator.detectProtocol(
            d.entry.baseUrl,
            initialModel.ifBlank { null }
        )

        _test.update { s ->
            s.copy(
                visible = true,
                selectedKeyIndex = targetIndex,
                protocol = detectedProtocol,
                protocolLockedByUser = false,
                selectedModel = initialModel,
                running = false,
                report = s.sessionReports[targetKey.id]
            )
        }
    }

    /** 关闭测试面板：若请求进行中则立刻取消底层 HTTP 调用，但保留本次会话已有报告。 */
    fun hideTestDialog() {
        testJob?.cancel()
        testJob = null
        _test.update { it.copy(visible = false, running = false) }
    }

    /** 手动取消当前进行中的探测请求，不产生虚假错误。 */
    fun cancelTest() {
        testJob?.cancel()
        testJob = null
        _test.update { it.copy(running = false) }
    }

    /** 切换 Key：自动同步该 Key 的首个捆绑模型与历史测试报告，避免拿上一把 Key 的结果误导用户。 */
    fun selectKey(index: Int) {
        val d = _ui.value.data ?: return
        val key = d.keys.getOrNull(index) ?: return
        if (_test.value.running) return
        val firstModel = key.models.firstOrNull().orEmpty()
        _test.update { s ->
            val nextProtocol = if (s.protocolLockedByUser) {
                s.protocol
            } else {
                AiSnippetGenerator.detectProtocol(d.entry.baseUrl, firstModel.ifBlank { null })
            }
            s.copy(
                selectedKeyIndex = index,
                selectedModel = firstModel,
                protocol = nextProtocol,
                report = s.sessionReports[key.id]
            )
        }
    }

    fun selectProtocol(protocol: AiProtocol) {
        if (_test.value.running) return
        _test.update { it.copy(protocol = protocol, protocolLockedByUser = true, report = null) }
    }

    fun selectMode(mode: ConnectivityTester.ProbeMode) {
        if (_test.value.running) return
        _test.update { it.copy(mode = mode, report = null) }
    }

    fun selectOpenAiApiStyle(style: ConnectivityTester.OpenAiApiStyle) {
        if (_test.value.running) return
        _test.update { it.copy(openAiApiStyle = style, report = null) }
    }

    fun updateModel(model: String) {
        if (_test.value.running) return
        val clean = model.replace("\n", "").replace("\r", "")
        val baseUrl = _ui.value.data?.entry?.baseUrl.orEmpty()
        _test.update { s ->
            val nextProtocol = if (s.protocolLockedByUser || clean.isBlank()) {
                s.protocol
            } else {
                AiSnippetGenerator.detectProtocol(baseUrl, clean.trim())
            }
            s.copy(selectedModel = clean, protocol = nextProtocol, report = null)
        }
    }

    /** 点击探测发现的模型胶囊：自动填入模型并切换为「真实测通」，供用户确认后发起深测。 */
    fun pickDiscoveredModelForInference(model: String) {
        if (_test.value.running) return
        val clean = model.trim()
        if (clean.isEmpty()) return
        val baseUrl = _ui.value.data?.entry?.baseUrl.orEmpty()
        _test.update { s ->
            val nextProtocol = if (s.protocolLockedByUser) {
                s.protocol
            } else {
                AiSnippetGenerator.detectProtocol(baseUrl, clean)
            }
            s.copy(
                selectedModel = clean,
                protocol = nextProtocol,
                mode = ConnectivityTester.ProbeMode.INFERENCE,
                report = null
            )
        }
    }

    fun startTest() {
        val d = _ui.value.data ?: return
        val s = _test.value
        if (s.running) return
        val key = d.keys.getOrNull(s.selectedKeyIndex) ?: return
        val trimmedModel = s.selectedModel.trim()
        if (s.mode == ConnectivityTester.ProbeMode.INFERENCE && trimmedModel.isEmpty()) return

        val keyLabel = key.name.ifBlank { "API Key #${s.selectedKeyIndex + 1}" }
        val request = ConnectivityTester.ProbeRequest(
            baseUrl = d.entry.baseUrl,
            apiKey = key.apiKey,
            protocol = s.protocol,
            mode = s.mode,
            model = trimmedModel,
            openAiApiStyle = s.openAiApiStyle,
            keyName = keyLabel
        )

        testJob?.cancel()
        _test.update { it.copy(running = true, report = null) }
        testJob = viewModelScope.launch {
            try {
                val report = ConnectivityTester.probe(request)
                _test.update { cur ->
                    cur.copy(
                        running = false,
                        report = report,
                        latestReport = report,
                        sessionReports = cur.sessionReports + (key.id to report)
                    )
                }
                aiConfigs.recordTest(currentId, report.toCompactStatus())
            } catch (e: CancellationException) {
                _test.update { it.copy(running = false) }
                throw e
            } finally {
                testJob = null
            }
        }
    }

    /** 复制脱敏诊断报告（绝对不包含任何 API Key 明文）。 */
    fun copyDiagnosticReport(report: ConnectivityTester.ProbeReport) {
        copyToClipboard(app, "连通性诊断报告", formatSanitizedReport(report), sensitive = false)
        viewModelScope.launch { aiConfigs.touch(currentId) }
    }

    fun copy(label: String, value: String) {
        copyToClipboard(app, label, value)
        viewModelScope.launch { aiConfigs.touch(currentId) }
    }

    fun togglePin() {
        val d = _ui.value.data ?: return
        viewModelScope.launch { aiConfigs.setPinned(d.entry.id, !d.entry.pinned) }
    }

    fun delete() {
        viewModelScope.launch {
            aiConfigs.delete(currentId)
            _ui.update { it.copy(deleted = true) }
        }
    }

    override fun onCleared() {
        testJob?.cancel()
        super.onCleared()
    }

    companion object {
        /** 构造脱敏文本诊断报告，方便用户排查网关问题，绝不附带 API Key 明文。 */
        internal fun formatSanitizedReport(report: ConnectivityTester.ProbeReport): String = buildString {
            val status = if (report.success) "通过" else "失败"
            appendLine("密盒 BoxKey · API 连通性诊断报告")
            appendLine("结论：$status · ${report.headline}")
            appendLine("协议 / 模式：${report.protocol.label} / ${report.mode.label}")
            appendLine("测试 Key：${report.testedKeyName}")
            report.testedModel?.takeIf { it.isNotBlank() }?.let {
                appendLine("测试模型：$it")
            }
            report.responseModel?.takeIf { it.isNotBlank() }?.let {
                appendLine("响应模型：$it")
            }
            appendLine("目标地址：${report.finalUrl.ifBlank { report.endpointPath }}")
            appendLine("状态与耗时：${report.httpCode?.let { "HTTP $it" } ?: "无 HTTP 响应"} · ${report.latencyMs}ms")
            if (report.detail.isNotBlank()) {
                appendLine("详情：${report.detail}")
            }
            if (report.steps.isNotEmpty()) {
                appendLine("诊断步骤：")
                report.steps.forEachIndexed { idx, step ->
                    val mark = if (step.ok) "✓" else "✗"
                    val ms = step.latencyMs?.let { " (${it}ms)" }.orEmpty()
                    appendLine("  ${idx + 1}. [$mark] ${step.title}$ms — ${step.detail}")
                }
            }
            report.suggestion?.takeIf { it.isNotBlank() }?.let {
                appendLine("排查建议：$it")
            }
        }.trimEnd()

        fun factory(vault: VaultSession) = viewModelFactory {
            initializer {
                AiConfigDetailViewModel(
                    app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    aiConfigs = vault.aiConfigs,
                    groups = vault.groups
                )
            }
        }
    }
}
