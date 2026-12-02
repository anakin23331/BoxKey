package com.boxkey.vault.ui.totp

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.crypto.RecoveryCodeCodec
import com.boxkey.vault.crypto.RecoveryCodeItem
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpCode
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.GroupRepository
import com.boxkey.vault.data.TotpRepository
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.data.db.VaultGroup
import com.boxkey.vault.ui.components.BkCopyButton
import com.boxkey.vault.ui.components.BkDangerBlock
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkPinButton
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkQrGlyph
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupSelector
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.edit.DiscardChangesDialog
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TotpEditViewModel(
    private val totps: TotpRepository,
    private val groups: GroupRepository
) : ViewModel() {

    data class Ui(
        val id: Long? = null,
        val issuer: String = "",
        val account: String = "",
        val secret: String = "",
        val algorithm: TotpAlgorithm = TotpAlgorithm.SHA1,
        val digits: Int = 6,
        val period: Int = 30,
        val groupId: Long? = null,
        val allGroups: List<VaultGroup> = emptyList(),
        val notes: String = "",
        val pinned: Boolean = false,
        /** 备用恢复码（v10）：平台提供的一次性恢复码 + 是否已使用。 */
        val recoveryCodes: List<RecoveryCodeItem> = emptyList(),
        /** 批量导入的一次性反馈文案（刻意不入快照，不参与「未保存改动」判定）。 */
        val recoveryFeedback: String? = null,
        val loaded: Boolean = false,
        val issuerError: Boolean = false,
        val secretError: String? = null,
        val uriFeedback: String? = null,
        val saved: Boolean = false,
        val deleted: Boolean = false,
        /** 是否存在未保存的用户改动（由 ViewModel 在每次状态变更后重算）。 */
        val hasUnsavedChanges: Boolean = false
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    /**
     * 可编辑字段快照：只用于「是否有未保存改动」判定，不参与业务逻辑。
     * pinned 不进快照——它是点一下立即落库的独立操作，不应该被当成未保存的文本改动。
     */
    private data class Snapshot(
        val issuer: String,
        val account: String,
        val secret: String,
        val algorithm: TotpAlgorithm,
        val digits: Int,
        val period: Int,
        val groupId: Long?,
        val notes: String,
        val recoveryCodes: List<RecoveryCodeItem>
    )

    private fun Ui.snapshot() = Snapshot(
        issuer = issuer,
        account = account,
        secret = secret,
        algorithm = algorithm,
        digits = digits,
        period = period,
        groupId = groupId,
        notes = notes,
        recoveryCodes = recoveryCodes
    )

    /** 基线：新建时为空表单，编辑时为载入的既有数据。 */
    private var initialSnapshot = Ui().snapshot()

    /**
     * 唯一的落库入口：写入后立刻重算 [Ui.hasUnsavedChanges]。
     * 扫码预填（[parseAndApplyUri] 由页面从 AppContainer 一次性通道取到明文后调用）
     * 也会经由这里，因此进入新建页即被标记为「未保存」。
     */
    private fun MutableStateFlow<Ui>.update(block: (Ui) -> Ui) {
        while (true) {
            val cur = value
            val next = block(cur).let { it.copy(hasUnsavedChanges = it.snapshot() != initialSnapshot) }
            if (compareAndSet(cur, next)) return
        }
    }

    /** 载入既有数据 / 新建初始化完成后记录基线：此刻不算「未保存改动」。 */
    private fun markClean() {
        initialSnapshot = _ui.value.snapshot()
        _ui.update { it.copy(hasUnsavedChanges = false) }
    }

    init {
        viewModelScope.launch {
            groups.observeByScope(GroupScope.TOTP).collect { list ->
                _ui.update { it.copy(allGroups = list) }
            }
        }
    }

    fun load(id: Long?) {
        if (id == null) {
            _ui.update { it.copy(loaded = true) }
            return
        }
        if (_ui.value.loaded) return
        viewModelScope.launch {
            val entry = totps.getById(id)
            _ui.update {
                if (entry == null) it.copy(loaded = true)
                else it.copy(
                    id = entry.id,
                    issuer = entry.issuer,
                    account = entry.account,
                    secret = entry.secret,
                    algorithm = TotpAlgorithm.from(entry.algorithm),
                    digits = if (entry.digits == 8) 8 else 6,
                    period = entry.period,
                    groupId = entry.groupId,
                    notes = entry.notes.orEmpty(),
                    pinned = entry.pinned,
                    recoveryCodes = RecoveryCodeCodec.decode(entry.recoveryCodes),
                    loaded = true
                )
            }
            // 既有数据载入完成即为基线，随后的编辑才算未保存改动
            markClean()
        }
    }

    fun parseAndApplyUri(raw: String) {
        val text = raw.trim()
        val parsed = if (text.isEmpty()) null else TotpGenerator.parseOtpAuthUri(text)
        if (parsed != null) {
            _ui.update { cur ->
                cur.copy(
                    issuer = parsed.issuer,
                    account = parsed.account.ifBlank { cur.account },
                    secret = parsed.secret,
                    algorithm = parsed.algorithm,
                    digits = parsed.digits,
                    period = parsed.period,
                    issuerError = false,
                    secretError = null,
                    uriFeedback = "已自动填充「${parsed.issuer}」，核对验证码后点击保存"
                )
            }
            return
        }
        if (text.isNotEmpty() && TotpGenerator.isValidSecret(text)) {
            _ui.update {
                it.copy(
                    secret = TotpGenerator.normalizeSecret(text),
                    secretError = null,
                    uriFeedback = "已识别并填入 Base32 密钥"
                )
            }
            return
        }
        _ui.update { it.copy(uriFeedback = "未识别为有效的 otpauth:// 链接或 Base32 密钥") }
    }

    fun setIssuer(v: String) = _ui.update { it.copy(issuer = v, issuerError = false) }
    fun setAccount(v: String) = _ui.update { it.copy(account = v) }
    fun setSecret(v: String) = _ui.update {
        it.copy(
            secret = v,
            secretError = if (v.isBlank() || TotpGenerator.isValidSecret(v)) null
            else "密钥无效：仅支持 Base32（A-Z 与 2-7）"
        )
    }
    fun setNotes(v: String) = _ui.update { it.copy(notes = v) }
    fun setAlgorithm(v: TotpAlgorithm) = _ui.update { it.copy(algorithm = v) }
    fun setDigits(v: Int) = _ui.update { it.copy(digits = if (v == 8) 8 else 6) }
    fun setPeriod(v: Int) = _ui.update { it.copy(period = if (v == 60) 60 else 30) }
    fun setGroupId(id: Long?) = _ui.update { it.copy(groupId = id) }

    fun createGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val newId = groups.create(GroupScope.TOTP, trimmed)
            if (newId != null) _ui.update { it.copy(groupId = newId) }
        }
    }

    fun togglePin() {
        val next = !_ui.value.pinned
        _ui.update { it.copy(pinned = next) }
        val id = _ui.value.id ?: return
        viewModelScope.launch { totps.setPinned(id, next) }
    }

    /* ============ 备用恢复码（v10） ============ */

    /**
     * 批量导入：解析粘贴文本（换行 / 逗号 / 空格分隔，自动剥序号），
     * 与现有列表按**忽略大小写**去重后追加；已用状态只属于既有条目，不会被覆盖。
     */
    fun importRecoveryCodes(raw: String) {
        val parsed = RecoveryCodeCodec.parseBulkInput(raw)
        if (parsed.isEmpty()) {
            _ui.update { it.copy(recoveryFeedback = "没有识别到可用的恢复码，请检查粘贴内容") }
            return
        }
        _ui.update { cur ->
            val known = cur.recoveryCodes.mapTo(HashSet()) { it.code.lowercase() }
            val added = parsed.filter { known.add(it.code.lowercase()) }
            when {
                added.isEmpty() -> cur.copy(
                    recoveryFeedback = "这 ${parsed.size} 条恢复码都已存在，未重复添加"
                )

                else -> cur.copy(
                    recoveryCodes = cur.recoveryCodes + added,
                    recoveryFeedback = if (parsed.size > added.size) {
                        "已导入 ${added.size} 条，跳过 ${parsed.size - added.size} 条重复"
                    } else {
                        "已导入 ${added.size} 条恢复码"
                    }
                )
            }
        }
    }

    /**
     * 勾选 / 取消「已使用」。
     *
     * 编辑已有条目（id != null）且**没有其他未保存改动**时，顺手直接落库并刷新基线：
     * 用户点一下「已用」就立刻生效，不必再点保存。若表单还有别的改动，
     * 则先留在内存里随保存一起提交，绝不悄悄把半成品写进数据库。
     */
    fun toggleRecoveryCodeUsed(index: Int) {
        val before = _ui.value
        if (index !in before.recoveryCodes.indices) return
        val next = RecoveryCodeCodec.toggleUsed(before.recoveryCodes, index)
        _ui.update { it.copy(recoveryCodes = next, recoveryFeedback = null) }

        val id = before.id ?: return
        val otherFieldsDirty =
            before.snapshot().copy(recoveryCodes = emptyList()) !=
                initialSnapshot.copy(recoveryCodes = emptyList())
        if (otherFieldsDirty) return
        viewModelScope.launch {
            totps.updateRecoveryCodes(id, RecoveryCodeCodec.encode(next))
            markRecoveryCodesClean(next)
        }
    }

    /** 移除单条恢复码（下次保存才落库）。 */
    fun removeRecoveryCode(index: Int) = _ui.update { cur ->
        if (index !in cur.recoveryCodes.indices) {
            cur
        } else {
            cur.copy(
                recoveryCodes = cur.recoveryCodes.filterIndexed { i, _ -> i != index },
                recoveryFeedback = null
            )
        }
    }

    /** 清空全部恢复码（下次保存才落库）。 */
    fun clearRecoveryCodes() = _ui.update { cur ->
        if (cur.recoveryCodes.isEmpty()) cur
        else cur.copy(recoveryCodes = emptyList(), recoveryFeedback = null)
    }

    /**
     * 只把「恢复码」同步进基线：其他字段的未保存改动仍然保持脏状态。
     * 用于「点一下已用」直接落库后，让“未保存”提示立刻消失。
     */
    private fun markRecoveryCodesClean(codes: List<RecoveryCodeItem>) {
        initialSnapshot = initialSnapshot.copy(recoveryCodes = codes)
        _ui.update { it.copy(hasUnsavedChanges = it.snapshot() != initialSnapshot) }
    }

    fun save() {
        val s = _ui.value
        val issuerBlank = s.issuer.isBlank()
        val secretOk = TotpGenerator.isValidSecret(s.secret)
        if (issuerBlank || !secretOk) {
            _ui.update {
                it.copy(
                    issuerError = issuerBlank,
                    secretError = if (secretOk) null else "密钥无效：仅支持 Base32（A-Z 与 2-7）"
                )
            }
            return
        }
        viewModelScope.launch {
            totps.save(
                TotpEntry(
                    id = s.id ?: 0L,
                    issuer = s.issuer.trim(),
                    account = s.account.trim(),
                    secret = TotpGenerator.normalizeSecret(s.secret),
                    algorithm = s.algorithm.name,
                    digits = if (s.digits == 8) 8 else 6,
                    period = if (s.period > 0) s.period else 30,
                    groupId = s.groupId,
                    notes = s.notes.trim().takeIf { it.isNotEmpty() },
                    pinned = s.pinned,
                    recoveryCodes = RecoveryCodeCodec.encode(s.recoveryCodes)
                )
            )
            _ui.update { it.copy(saved = true) }
        }
    }

    fun delete() {
        val id = _ui.value.id ?: return
        viewModelScope.launch {
            totps.delete(id)
            _ui.update { it.copy(deleted = true) }
        }
    }

    companion object {
        fun factory(vault: VaultSession) = viewModelFactory {
            initializer { TotpEditViewModel(vault.totps, vault.groups) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TotpEditScreen(
    vault: VaultSession,
    totpId: Long?,
    nav: NavController
) {
    val vm: TotpEditViewModel = viewModel(factory = TotpEditViewModel.factory(vault))
    val ui by vm.ui.collectAsState()
    val c = BkTheme.colors
    val context = LocalContext.current
    val app = context.applicationContext as BoxKeyApp
    val scope = rememberCoroutineScope()

    var uriInput by remember { mutableStateOf("") }
    var pasteBarOpen by remember { mutableStateOf(false) }
    var advancedOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showQrExport by remember { mutableStateOf(false) }

    fun requestBack() {
        if (ui.hasUnsavedChanges && !ui.saved) showDiscardDialog = true else nav.popBackStack()
    }

    BackHandler(enabled = ui.hasUnsavedChanges && !ui.saved) { showDiscardDialog = true }

    /**
     * 消费扫码页经 [com.boxkey.vault.di.AppContainer] 进程内通道留下的一次性明文。
     *
     * - 只从内存取（`getAndSet(null)`），绝不读 `SavedStateHandle` / 路由参数，Bundle 里没有 secret；
     * - 先等 `load()` 落库完成再套用：编辑态从扫码页返回时，若解析结果早于数据库回填，
     *   就会被 `load()` 覆盖成旧值（新建态 `loaded` 立刻为 true，不会阻塞）。
     */
    fun consumePendingScan() {
        scope.launch {
            vm.ui.first { it.loaded }
            app.container.consumeScannedTotpUri()?.let { vm.parseAndApplyUri(it) }
        }
    }

    LaunchedEffect(totpId) {
        vm.load(totpId)
        consumePendingScan()
    }
    // 从扫码页 popBackStack 回来时本页只触发 ON_RESUME，不会再重跑 LaunchedEffect(totpId)，
    // 因此这里必须再取一次；通道本身只交付一次，两处都调用也不会重复套用。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { consumePendingScan() }
    LaunchedEffect(ui.saved) { if (ui.saved) nav.popBackStack() }
    LaunchedEffect(ui.deleted) { if (ui.deleted) nav.popBackStack() }

    fun importFromClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            .orEmpty()
        uriInput = text
        vm.parseAndApplyUri(text)
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = c.surface,
            title = { Text("移入回收站？", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Text(
                    "「${ui.issuer.ifBlank { "该条目" }}」将移入回收站保留 30 天，期间可随时恢复；平台上的两步验证不受影响。",
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.delete() }) {
                    Text("移入回收站", color = c.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    if (showDiscardDialog) {
        DiscardChangesDialog(
            onDiscard = {
                showDiscardDialog = false
                nav.popBackStack()
            },
            onKeepEditing = { showDiscardDialog = false }
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.borderStrong,
        errorBorderColor = c.danger
    )
    val secretError = ui.secretError
    val secretValid = TotpGenerator.isValidSecret(ui.secret)
    val isCreate = totpId == null

    // 顶栏「导出二维码」：编辑态直接把当前参数编码成 otpauth:// 供另一台设备扫码迁移
    if (showQrExport && secretValid) {
        TotpQrDialog(
            issuer = ui.issuer,
            account = ui.account,
            secret = ui.secret,
            algorithm = ui.algorithm,
            digits = ui.digits,
            period = ui.period,
            onDismiss = { showQrExport = false }
        )
    }

    Scaffold(
        containerColor = c.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.background),
                title = {
                    Text(
                        if (isCreate) "添加 2FA" else "编辑 2FA",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { requestBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = c.textPrimary)
                    }
                },
                actions = {
                    // 导出二维码：仅编辑态且密钥合法时可点，紧挨置顶星标左侧，克制无文字
                    if (!isCreate && secretValid) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .semantics { contentDescription = "导出二维码" }
                                .tactileClickable(pressedScale = 0.88f, haptic = true) { showQrExport = true },
                            contentAlignment = Alignment.Center
                        ) {
                            BkQrGlyph(tint = c.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (!isCreate) {
                        BkPinButton(pinned = ui.pinned, onClick = vm::togglePin)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = c.accent,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .tactileClickable(pressedScale = 0.94f, haptic = true) { vm.save() }
                    ) {
                        Text(
                            "保存",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.onAccent,
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 7.dp)
                        )
                    }
                }
            )
        }
    ) { inner ->
        Column(
            Modifier
                .padding(inner)
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 新建态：顶部紧凑双快捷入口（扫码 + 剪贴板），可按需展开链接粘贴框
            if (isCreate) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1.1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.accent)
                                .tactileClickable(pressedScale = 0.96f, haptic = true) {
                                    nav.navigate("totp/scan?fromHome=false")
                                }
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BkQrGlyph(tint = c.onAccent, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = if (secretValid) "重新扫码" else "扫描二维码",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.onAccent,
                                maxLines = 1
                            )
                        }
                        Row(
                            Modifier
                                .weight(0.9f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.surface)
                                .border(0.75.dp, c.borderStrong, RoundedCornerShape(12.dp))
                                .tactileClickable(pressedScale = 0.96f, haptic = true) { importFromClipboard() }
                                .padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "剪贴板导入",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary,
                                maxLines = 1
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = ui.uriFeedback != null,
                        enter = fadeIn(tween(160)) + expandVertically(BkMotion.smooth()),
                        exit = fadeOut(tween(120)) + shrinkVertically(BkMotion.smooth())
                    ) {
                        val fb = ui.uriFeedback.orEmpty()
                        val ok = fb.startsWith("已")
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (ok) c.okSoft else c.dangerSoft)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(fb, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (ok) c.ok else c.danger)
                        }
                    }
                }
            }

            // 实时验证码预览：密钥有效立即置顶可见，保存前核对零滚动
            AnimatedVisibility(
                visible = secretValid,
                enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
            ) {
                LiveCodePreview(
                    secret = ui.secret,
                    digits = ui.digits,
                    period = ui.period,
                    algorithm = ui.algorithm
                )
            }

            // 单行分组选择器：紧贴顶部，绝不把表单挤到屏外
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("分组")
                BkGroupCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                    GroupSelector(
                        groups = ui.allGroups,
                        selectedGroupId = ui.groupId,
                        onSelect = vm::setGroupId,
                        onCreateGroup = vm::createGroup
                    )
                }
            }

            // 账户与密钥核心表单
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(
                    text = "账户信息",
                    trailing = {
                        Text(
                            text = if (pasteBarOpen) "收起链接解析" else "粘贴 otpauth://",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .tactileClickable(pressedScale = 0.94f) { pasteBarOpen = !pasteBarOpen }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                )
                BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AnimatedVisibility(
                            visible = pasteBarOpen,
                            enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(150)),
                            exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(110))
                        ) {
                            OutlinedTextField(
                                value = uriInput,
                                onValueChange = { uriInput = it },
                                label = { Text("粘贴 otpauth:// 链接或纯密钥") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = fieldColors,
                                // 密钥类输入：使用 Password 键盘语义并关闭自动纠错，
                                // 避免 Base32 密钥或 otpauth URI 被输入法历史记录或候选词缓存。
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Next
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = { vm.parseAndApplyUri(uriInput) },
                                    onDone = { vm.parseAndApplyUri(uriInput) }
                                ),
                                trailingIcon = {
                                    Text(
                                        "解析",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.accent,
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(c.accentSoft)
                                            .tactileClickable(pressedScale = 0.92f) { vm.parseAndApplyUri(uriInput) }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        OutlinedTextField(
                            value = ui.issuer,
                            onValueChange = vm::setIssuer,
                            label = { Text("服务商名称 *") },
                            placeholder = { Text("如 GitHub / Cloudflare / Google") },
                            isError = ui.issuerError,
                            supportingText = if (ui.issuerError) {
                                { Text("请填写服务商名称") }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.account,
                            onValueChange = vm::setAccount,
                            label = { Text("账号 / 邮箱（可选）") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.secret,
                            onValueChange = vm::setSecret,
                            label = { Text("Base32 密钥 *") },
                            placeholder = { Text("JBSWY3DPEHPK3PXP") },
                            isError = secretError != null,
                            supportingText = secretError?.let { err -> { Text(err) } },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = c.monoFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textPrimary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            // Base32 密钥必须阻止输入法记录：Password 键盘语义配合 autoCorrectEnabled = false
                            // 关闭联想 / 自动纠错 / 候选学习，让密钥不进输入法词库与历史。
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 高级参数（默认收起）
            BkGroupCard {
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .tactileClickable(pressedScale = 0.99f) { advancedOpen = !advancedOpen }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("高级参数", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                            Text(
                                "${ui.algorithm.label} · ${ui.digits} 位 · ${ui.period} 秒",
                                fontSize = 12.sp,
                                color = c.textTertiary
                            )
                        }
                        val arrow by animateFloatAsState(
                            targetValue = if (advancedOpen) 180f else 0f,
                            animationSpec = BkMotion.smooth(),
                            label = "advancedArrow"
                        )
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (advancedOpen) "收起" else "展开",
                            tint = c.textTertiary,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = arrow }
                        )
                    }
                    AnimatedVisibility(
                        visible = advancedOpen,
                        enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(160)),
                        exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
                    ) {
                        Column(
                            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ParamPicker(
                                label = "验证码位数",
                                options = listOf("6 位", "8 位"),
                                selectedIndex = if (ui.digits == 8) 1 else 0,
                                onSelect = { vm.setDigits(if (it == 1) 8 else 6) }
                            )
                            ParamPicker(
                                label = "刷新周期",
                                options = listOf("30 秒", "60 秒"),
                                selectedIndex = if (ui.period == 60) 1 else 0,
                                onSelect = { vm.setPeriod(if (it == 1) 60 else 30) }
                            )
                            ParamPicker(
                                label = "哈希算法",
                                options = listOf("SHA-1", "SHA-256", "SHA-512"),
                                selectedIndex = when (ui.algorithm) {
                                    TotpAlgorithm.SHA1 -> 0
                                    TotpAlgorithm.SHA256 -> 1
                                    TotpAlgorithm.SHA512 -> 2
                                },
                                onSelect = { vm.setAlgorithm(TotpAlgorithm.entries[it]) }
                            )
                        }
                    }
                }
            }

            // 备用恢复码（v10）：高级参数之下、备注之上，属于「用了才需要」的能力
            RecoveryCodesSection(
                codes = ui.recoveryCodes,
                feedback = ui.recoveryFeedback,
                onToggleUsed = vm::toggleRecoveryCodeUsed,
                onRemove = vm::removeRecoveryCode,
                onClear = vm::clearRecoveryCodes,
                onImport = vm::importRecoveryCodes
            )

            // 备注
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("备注")
                BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                    OutlinedTextField(
                        value = ui.notes,
                        onValueChange = vm::setNotes,
                        placeholder = { Text("备用恢复说明、绑定时间等（可选）", fontSize = 14.sp, color = c.textTertiary) },
                        minLines = 2,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            BkPrimaryButton(text = "保存 2FA", onClick = vm::save)

            if (!isCreate) {
                BkDangerBlock(
                    title = "移入回收站",
                    desc = "移入回收站后本机将暂停生成这组验证码，30 天内可在首页顶栏或设置中的「回收站」恢复；平台侧绑定不受影响。",
                    buttonText = "移入回收站",
                    onButton = { confirmDelete = true }
                )
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

/* ============ 备用恢复码卡片（导入 / 逐条复制 / 标记已用） ============ */

/**
 * 2FA 备用恢复码（v10）：平台给的一次性码，登录受阻时用来救场。
 *
 * - 标题行右侧给「剩余 X / Y」统计与「批量导入」，不占正文空间；
 * - 空态只留一句引导 + 一个导入按钮，不渲染无意义的空卡片；
 * - 每行左侧圆点即「已使用」勾选（点一下未用 ↔ 已用），已用灰态并加删除线；
 * - 恢复码属于敏感内容，复制统一按 sensitive 写剪贴板，系统预览不显示明文。
 */
@Composable
private fun RecoveryCodesSection(
    codes: List<RecoveryCodeItem>,
    feedback: String?,
    onToggleUsed: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
    onImport: (String) -> Unit
) {
    val c = BkTheme.colors
    val context = LocalContext.current
    var showAll by remember { mutableStateOf(true) }
    var importOpen by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val unused = RecoveryCodeCodec.unusedCount(codes)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.borderStrong,
        errorBorderColor = c.danger
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BkSectionLabel(
            text = "备用恢复码",
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (codes.isNotEmpty()) {
                        Text(
                            text = "剩余 $unused / ${codes.size}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (unused > 0) c.ok else c.textTertiary
                        )
                    }
                    Text(
                        text = "批量导入",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .tactileClickable(pressedScale = 0.94f) {
                                importText = ""
                                importOpen = true
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        )

        if (codes.isEmpty()) {
            // 空态：一句引导 + 一个入口，保持页面清爽
            BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "可粘贴平台提供的一次性备用恢复码，逐条复制并标记已使用",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = c.textTertiary
                    )
                    BkSecondaryButton(
                        text = "粘贴导入恢复码",
                        onClick = {
                            importText = ""
                            importOpen = true
                        }
                    )
                }
            }
        } else {
            BkGroupCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "点左侧圆点标记已使用",
                        fontSize = 11.sp,
                        color = c.textTertiary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (showAll) "隐藏全部" else "显示全部",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .tactileClickable(pressedScale = 0.94f) { showAll = !showAll }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                codes.forEachIndexed { index, item ->
                    BkGroupDivider(startIndent = 0.dp)
                    RecoveryCodeRow(
                        item = item,
                        visible = showAll,
                        onToggleUsed = { onToggleUsed(index) },
                        onCopy = { copyToClipboard(context, "2FA 恢复码", item.code, sensitive = true) },
                        onRemove = { onRemove(index) }
                    )
                }
                BkGroupDivider(startIndent = 0.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "清空全部恢复码",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.danger,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .tactileClickable(pressedScale = 0.94f) { confirmClear = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        feedback?.let {
            Text(
                text = it,
                fontSize = 12.sp,
                color = c.textSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    if (importOpen) {
        AlertDialog(
            onDismissRequest = { importOpen = false },
            containerColor = c.surface,
            title = { Text("批量导入恢复码", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "支持多行粘贴，序号会被自动去除；重复的恢复码不会重复添加。",
                        fontSize = 12.5.sp,
                        color = c.textSecondary
                    )
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        placeholder = {
                            Text(
                                text = "每行一条，或用逗号/空格分隔，自动去除序号",
                                fontSize = 13.sp,
                                color = c.textTertiary
                            )
                        },
                        minLines = 4,
                        maxLines = 8,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        // 一次性恢复码等同凭据：Password 键盘语义 + 关闭自动纠错，避免被输入法缓存
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onImport(importText)
                    importText = ""
                    importOpen = false
                }) {
                    Text("导入", color = c.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton({ importOpen = false }) { Text("取消", color = c.textSecondary) }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = c.surface,
            title = { Text("清空全部恢复码？", fontWeight = FontWeight.SemiBold, color = c.textPrimary) },
            text = {
                Text(
                    text = "将移除当前条目的 ${codes.size} 条备用恢复码，保存前仍可放弃更改。",
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton({
                    confirmClear = false
                    onClear()
                }) {
                    Text("清空", color = c.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton({ confirmClear = false }) { Text("取消", color = c.textSecondary) }
            }
        )
    }
}

/** 单条恢复码：左侧「已使用」圆点 + 等宽码值 + 复制 / 删除。 */
@Composable
private fun RecoveryCodeRow(
    item: RecoveryCodeItem,
    visible: Boolean,
    onToggleUsed: () -> Unit,
    onCopy: () -> Unit,
    onRemove: () -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (item.used) c.surfaceMuted else c.accentSoft)
                .border(
                    width = 0.75.dp,
                    color = if (item.used) c.border else c.accent.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(999.dp)
                )
                .tactileClickable(pressedScale = 0.9f, haptic = true, onClick = onToggleUsed),
            contentAlignment = Alignment.Center
        ) {
            if (item.used) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "标记为未使用",
                    tint = c.ok,
                    modifier = Modifier.size(14.dp)
                )
            } else {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(c.accent)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = if (visible) item.code else "••••-••••-••••",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = c.monoFamily,
                letterSpacing = 0.4.sp,
                textDecoration = if (item.used) TextDecoration.LineThrough else TextDecoration.None,
                color = if (item.used) c.textTertiary else c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (item.used) "已使用" else "未使用",
                fontSize = 11.sp,
                color = if (item.used) c.textTertiary else c.ok
            )
        }
        BkCopyButton(
            onCopy = onCopy,
            compact = true,
            contentDescription = "复制恢复码",
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .tactileClickable(pressedScale = 0.9f, onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "删除恢复码",
                tint = c.textTertiary,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
private fun LiveCodePreview(
    secret: String,
    digits: Int,
    period: Int,
    algorithm: TotpAlgorithm
) {
    val c = BkTheme.colors
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var copied by remember { mutableStateOf(false) }
    var nextCopied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }
    LaunchedEffect(nextCopied) {
        if (nextCopied) {
            delay(1400)
            nextCopied = false
        }
    }
    LaunchedEffect(secret, digits, period, algorithm) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(250)
        }
    }

    val code: TotpCode? = remember(secret, digits, period, algorithm, nowMs) {
        runCatching {
            TotpGenerator.generateCode(
                secret = secret,
                nowMs = nowMs,
                period = period,
                digits = digits,
                algorithm = algorithm
            )
        }.getOrNull()
    }
    if (code == null) return

    val urgent = code.remainingSeconds <= 5

    // 末 5 秒预显下一窗口验证码：按「周期窗口」做 remember 键，窗口内不重复计算 HMAC
    val safePeriod = period.coerceAtLeast(1)
    val periodMs = safePeriod * 1000L
    val window = Math.floorDiv(nowMs / 1000L, safePeriod.toLong())
    val nextCode: TotpCode? = remember(secret, digits, safePeriod, algorithm, window, urgent) {
        if (!urgent) null
        else runCatching {
            TotpGenerator.generateCode(
                secret = secret,
                nowMs = (window + 1L) * periodMs,
                period = safePeriod,
                digits = digits,
                algorithm = algorithm
            )
        }.getOrNull()
    }

    val codeColor by animateColorAsState(
        targetValue = when {
            copied -> c.ok
            urgent -> c.danger
            else -> c.textPrimary
        },
        animationSpec = tween(260),
        label = "previewCodeColor"
    )

    fun copyNow() {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        copyToClipboard(context, "验证码", code.code)
        copied = true
    }

    BkGroupCard(
        modifier = Modifier.tactileClickable(pressedScale = 0.99f) { copyNow() },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "实时验证码 · 点击复制核对",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.textTertiary
                )
                Spacer(Modifier.height(4.dp))
                AnimatedContent(
                    targetState = code.formatted,
                    transitionSpec = {
                        (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(180)))
                            .togetherWith(slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "previewCode"
                ) { formatted ->
                    Text(
                        text = formatted,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        letterSpacing = 1.5.sp,
                        color = codeColor
                    )
                }
                // 末 5 秒把下一窗口的码提前摆出来，避免用户抄到一半撞上跳变
                AnimatedVisibility(
                    visible = urgent && nextCode != null,
                    enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                    exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(130))
                ) {
                    nextCode?.let { next ->
                        Row(
                            Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (nextCopied) c.okSoft else c.surfaceMuted)
                                .tactileClickable(pressedScale = 0.94f) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    copyToClipboard(context, "下一周期验证码", next.code)
                                    nextCopied = true
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = if (nextCopied) "已复制下一码" else "下一码",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (nextCopied) c.ok else c.textTertiary
                            )
                            Text(
                                text = next.formatted,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = c.monoFamily,
                                letterSpacing = 0.8.sp,
                                color = if (nextCopied) c.ok else c.textSecondary
                            )
                        }
                    }
                }
            }
            PreviewCountdownRing(
                progress = code.progress,
                seconds = code.remainingSeconds,
                danger = urgent,
                diameter = 42.dp
            )
            Spacer(Modifier.width(4.dp))
            BkCopyButton(
                onCopy = { copyNow() },
                compact = true,
                externalCopied = copied,
                contentDescription = "复制验证码"
            )
        }
    }
}

@Composable
private fun PreviewCountdownRing(
    progress: Float,
    seconds: Int,
    danger: Boolean,
    diameter: Dp = 40.dp
) {
    val c = BkTheme.colors
    val arcColor by animateColorAsState(if (danger) c.danger else c.accent, tween(360), label = "ringColor")
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(220, easing = LinearEasing), label = "ringProg")
    val secondsColor by animateColorAsState(if (danger) c.danger else c.textSecondary, tween(360), label = "ringSec")

    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 3.dp.toPx()
            val inset = sw / 2f
            val arcSize = Size(size.width - sw, size.height - sw)
            drawArc(c.surfaceMuted, -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            if (animated > 0.002f) {
                drawArc(arcColor, -90f, 360f * animated, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            }
        }
        Text(
            text = "$seconds",
            fontSize = (diameter.value * 0.31f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = c.monoFamily,
            color = secondsColor
        )
    }
}

@Composable
private fun ParamPicker(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val c = BkTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.textTertiary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { index, option ->
                BkFilterPill(
                    label = option,
                    selected = index == selectedIndex,
                    onClick = { onSelect(index) },
                    compact = true
                )
            }
        }
    }
}
