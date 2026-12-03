package com.boxkey.vault.ui.totp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.boxkey.vault.crypto.RecoveryCodeCodec
import com.boxkey.vault.crypto.RecoveryCodeItem
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.GroupRepository
import com.boxkey.vault.data.TotpRepository
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.data.db.VaultGroup
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
