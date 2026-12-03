package com.boxkey.vault.quickfill

import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.AiKey
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSearchField
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.lock.LockViewModel
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.util.PinyinSearch
import com.boxkey.vault.vault.VaultSession
import com.boxkey.vault.vault.VaultState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ============================== 浮层骨架 ============================== */

/** 浮层最大高度：留出上方一条原 App 的可见区域，明确「我只是一层浮层」。 */
internal const val SHEET_MAX_HEIGHT = 0.78f

/** 浮层顶部圆角。 */
internal val SHEET_CORNER = 28.dp

/** 遮罩：主题本身已有系统 dim，这一层只做轻微加强，保证浅色页面也能看清浮层边界。 */
internal val SCRIM_COLOR = Color(0x33000000)

/** 2FA 倒计时心跳：200ms 一次，既驱动秒数也保证跨周期瞬间自动翻到新码。 */
internal const val TICK_MS = 200L

/** 按状态给出浮层高度：解锁态固定 78%，锁定 / 引导态用紧凑卡片。 */
internal fun sheetSize(state: VaultState): Modifier = when (state) {
    VaultState.Loading -> Modifier.height(220.dp)
    VaultState.NeedsSetup -> Modifier.height(268.dp)
    is VaultState.Locked -> Modifier.height(if (state.biometricUsable) 400.dp else 356.dp)
    is VaultState.Unlocked -> Modifier.fillMaxHeight(SHEET_MAX_HEIGHT)
}

/**
 * 检索分类：全部 / 账号 / 2FA / AI Key。
 *
 * 只持有字符串资源 id（而不是已本地化的文本），这样枚举本身与当前 Locale 无关，
 * 语言切换时不会残留旧语言的标签。
 */
internal enum class QuickFilter(@param:StringRes val labelRes: Int) {
    ALL(R.string.qfill_filter_all),
    ACCOUNT(R.string.qfill_filter_account),
    TOTP(R.string.qfill_label_totp),
    AI(R.string.qfill_label_ai_key),
}

@Composable
internal fun QuickFillSheet(
    state: VaultState,
    activity: FragmentActivity,
    canPostNotifications: Boolean,
    onRequestNotification: () -> Unit,
    onFinish: () -> Unit
) {
    val lockVm: LockViewModel = viewModel()
    when (state) {
        VaultState.Loading -> QuickFillLoading(onFinish = onFinish)
        VaultState.NeedsSetup -> QuickFillNeedsSetup(onFinish = onFinish)
        is VaultState.Locked -> QuickFillUnlock(
            vm = lockVm,
            locked = state,
            activity = activity,
            onFinish = onFinish
        )

        is VaultState.Unlocked -> QuickFillSearch(
            vault = state.vault,
            canPostNotifications = canPostNotifications,
            onRequestNotification = onRequestNotification,
            onFinish = onFinish
        )
    }
}

/** 顶部拖动指示条（纯视觉：告诉用户这是一层可以滑走的浮层）。 */
@Composable
internal fun QuickFillHandle() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(BkTheme.colors.borderStrong.copy(alpha = 0.75f))
        )
    }
}

/** 浮层标题栏：标题 + 右上角关闭。 */
@Composable
internal fun QuickFillHeader(title: String, onClose: () -> Unit) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.common_close),
                tint = c.textSecondary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/* ============================== 空态 / 加载 ============================== */

@Composable
internal fun QuickFillLoading(onFinish: () -> Unit) {
    val c = BkTheme.colors
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        QuickFillHandle()
        QuickFillHeader(title = stringResource(R.string.qfill_title), onClose = onFinish)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(
                color = c.accent,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.qfill_loading_title),
                fontSize = 13.sp,
                color = c.textSecondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.qfill_loading_desc),
                fontSize = 11.5.sp,
                color = c.textTertiary,
                textAlign = TextAlign.Center,
                lineHeight = 16.sp
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** 金库尚未初始化：速填不能凭空工作，给出明确、可退出的引导（绝不代替用户建库）。 */
@Composable
internal fun QuickFillNeedsSetup(onFinish: () -> Unit) {
    val c = BkTheme.colors
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        QuickFillHandle()
        QuickFillHeader(title = stringResource(R.string.qfill_title), onClose = onFinish)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.qfill_setup_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.qfill_setup_desc),
                fontSize = 12.5.sp,
                color = c.textSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(16.dp))
            Box(Modifier.width(168.dp)) {
                BkPrimaryButton(
                    text = stringResource(R.string.common_close),
                    onClick = onFinish,
                    height = 44.dp
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/* ============================== 锁定态：快速解锁面板 ============================== */

/**
 * 锁屏态只给一条路：指纹或主密码。解锁逻辑完全复用 [LockViewModel]，
 * 因此失败次数、渐进节流、错误文案与锁屏页/自动填充页严格一致，不存在第二个口径。
 */
@Composable
internal fun QuickFillUnlock(
    vm: LockViewModel,
    locked: VaultState.Locked,
    activity: FragmentActivity,
    onFinish: () -> Unit
) {
    val c = BkTheme.colors
    val password by vm.password.collectAsState()
    val error by vm.error.collectAsState()
    val busy by vm.busy.collectAsState()
    val throttle by vm.throttleLeft.collectAsState()

    // 进入页面自动发起一次生物识别；用户取消后仍可点「再次验证指纹」或直接输入主密码。
    var biometricTried by remember { mutableStateOf(false) }
    LaunchedEffect(locked.biometricUsable) {
        if (locked.biometricUsable && !biometricTried) {
            biometricTried = true
            // 稍等一帧，确保窗口已获得焦点，避免系统拒绝拉起验证框。
            delay(320)
            runCatching { vm.startBiometricUnlock(activity) }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        QuickFillHandle()
        QuickFillHeader(title = stringResource(R.string.qfill_title), onClose = onFinish)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.qfill_unlock_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.qfill_unlock_subtitle),
                fontSize = 12.5.sp,
                color = c.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = password,
                onValueChange = vm::setPassword,
                placeholder = {
                    Text(
                        text = stringResource(R.string.qfill_master_password_hint),
                        color = c.textTertiary
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                isError = error != null,
                enabled = throttle == 0 && !busy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { vm.unlockWithPassword() }),
                shape = RoundedCornerShape(13.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accent,
                    unfocusedBorderColor = c.borderStrong,
                    focusedContainerColor = c.surface,
                    unfocusedContainerColor = c.surface,
                    errorBorderColor = c.danger
                ),
                modifier = Modifier.fillMaxWidth()
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.dangerSoft)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = error.orEmpty(),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.danger
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            BkPrimaryButton(
                text = if (throttle > 0) {
                    stringResource(R.string.qfill_unlock_wait, throttle)
                } else {
                    stringResource(R.string.qfill_action_unlock)
                },
                enabled = throttle == 0 && password.isNotEmpty(),
                busy = busy,
                height = 46.dp,
                onClick = vm::unlockWithPassword
            )
            if (locked.biometricUsable) {
                Spacer(Modifier.height(10.dp))
                BkSecondaryButton(
                    text = stringResource(R.string.qfill_action_retry_biometric),
                    height = 44.dp,
                    onClick = { runCatching { vm.startBiometricUnlock(activity) } }
                )
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

/* ============================== 解锁态：速填检索 ============================== */

@Composable
internal fun QuickFillSearch(
    vault: VaultSession,
    canPostNotifications: Boolean,
    onRequestNotification: () -> Unit,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as BoxKeyApp
    val focusRequester = remember { FocusRequester() }

    var query by rememberSaveable { mutableStateOf("") }
    var filter by remember { mutableStateOf(QuickFilter.ALL) }
    var hintDismissed by rememberSaveable { mutableStateOf(false) }
    var fallbackAccountId by remember { mutableStateOf<Long?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // 单一心跳同时驱动所有 2FA 行的倒计时与跨周期刷新，避免每行各起一个协程。
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(TICK_MS)
        }
    }
    LaunchedEffect(Unit) {
        delay(240)
        runCatching { focusRequester.requestFocus() }
    }

    val accountFlow = remember(vault) { vault.accounts.observeAll("", null, GroupFilter.ALL) }
    val accountRows by accountFlow.collectAsState(initial = emptyList())
    val totpFlow = remember(vault) { vault.totps.observeAll("", GroupFilter.ALL) }
    val totpRows by totpFlow.collectAsState(initial = emptyList())
    val aiFlow = remember(vault) { vault.aiConfigs.observeAll("", null, GroupFilter.ALL) }
    val aiRows by aiFlow.collectAsState(initial = emptyList())

    val accounts = remember(accountRows) {
        accountRows.map { it.entry }.filter { it.deletedAt == null }
    }
    val totps = remember(totpRows) { totpRows.filter { it.deletedAt == null } }
    val aiConfigs = remember(aiRows) { aiRows.filter { it.entry.deletedAt == null } }

    // 账号 → 关联 2FA 的映射只算一次：行内徽标与「点行接力」共用同一份结论。
    val linkedTotps = remember(accounts, totps) {
        accounts.associate { it.id to matchLinkedTotp(it, totps) }
    }

    val trimmedQuery = query.trim()
    val rankedAccounts = remember(accounts, trimmedQuery) {
        accounts
            .map { entry ->
                entry to PinyinSearch.matchScore(
                    trimmedQuery,
                    entry.title,
                    entry.username,
                    entry.email,
                    entry.websiteUrl
                )
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<AccountEntry, Int>> { it.second }
                    .thenByDescending { it.first.lastUsedAt }
                    .thenBy { it.first.title }
            )
            .map { it.first }
    }
    val rankedTotps = remember(totps, trimmedQuery) {
        totps
            .map { entry ->
                entry to PinyinSearch.matchScore(
                    trimmedQuery,
                    entry.issuer,
                    entry.account,
                    entry.notes
                )
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<TotpEntry, Int>> { it.second }
                    .thenByDescending { it.first.lastUsedAt }
                    .thenBy { it.first.issuer }
            )
            .map { it.first }
    }
    val rankedAi = remember(aiConfigs, trimmedQuery) {
        aiConfigs
            .map { config ->
                config to PinyinSearch.matchScore(
                    trimmedQuery,
                    config.entry.title,
                    config.entry.baseUrl,
                    config.entry.notes,
                    config.keys.joinToString(" ") { it.name }
                )
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<AiConfigWithTags, Int>> { it.second }
                    .thenByDescending { it.first.entry.lastUsedAt }
                    .thenBy { it.first.entry.title }
            )
            .map { it.first }
    }

    // 非 @Composable 的 lambda（点行 / 复制 / Toast）里不能调 stringResource，
    // 统一在组合作用域内提前取值，闭包只捕获已经本地化好的字符串。
    val clipUsername = stringResource(R.string.qfill_clip_username)
    val clipPassword = stringResource(R.string.qfill_clip_password)
    val clipTotp = stringResource(R.string.qfill_clip_totp)
    val clipApiKey = stringResource(R.string.qfill_clip_api_key)
    val toastNoUsername = stringResource(R.string.qfill_toast_no_username)
    val toastCopiedUsername = stringResource(R.string.qfill_toast_copied_username)
    val toastNoPassword = stringResource(R.string.qfill_toast_no_password)
    val toastCopiedPassword = stringResource(R.string.qfill_toast_copied_password)
    val toastNoTotp = stringResource(R.string.qfill_toast_no_totp)
    val toastInvalidTotp = stringResource(R.string.qfill_toast_invalid_totp)
    val toastCopiedTotp = stringResource(R.string.qfill_toast_copied_totp)
    val toastEmptyKey = stringResource(R.string.qfill_toast_empty_key)
    val toastCopiedKey = stringResource(R.string.qfill_toast_copied_key)
    val toastNothingToCopy = stringResource(R.string.qfill_toast_nothing_to_copy)
    val relayStatusAccount = stringResource(R.string.qfill_relay_status_account)
    val itemUsername = stringResource(R.string.qfill_item_username)
    val itemPassword = stringResource(R.string.qfill_item_password)
    val totpFallbackLabel = stringResource(R.string.qfill_label_totp)
    val toastRelayPassword = stringResource(R.string.qfill_toast_relay_password)
    val toastRelayUsername = stringResource(R.string.qfill_toast_relay_username)
    val toastRelayPasswordOnly = stringResource(R.string.qfill_toast_relay_password_only)
    val toastFallbackUsername = stringResource(R.string.qfill_toast_fallback_username)
    val toastFallbackPassword = stringResource(R.string.qfill_toast_fallback_password)

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun touchAccount(entry: AccountEntry) {
        app.container.appScope.launch { runCatching { vault.accounts.touch(entry.id) } }
    }

    fun touchTotp(entry: TotpEntry) {
        app.container.appScope.launch { runCatching { vault.totps.touch(entry.id) } }
    }

    fun touchAi(config: AiConfigWithTags) {
        app.container.appScope.launch { runCatching { vault.aiConfigs.touch(config.entry.id) } }
    }

    /** 行内接力条里的复制：不关页面，允许用户连续复制用户名 → 密码 → 2FA。 */
    fun copyUsername(entry: AccountEntry, close: Boolean) {
        if (entry.username.isBlank()) {
            toast(toastNoUsername)
            return
        }
        copyToClipboard(context, clipUsername, entry.username, sensitive = true)
        touchAccount(entry)
        toast(toastCopiedUsername)
        if (close) onFinish()
    }

    fun copyPassword(entry: AccountEntry, close: Boolean) {
        if (entry.password.isEmpty()) {
            toast(toastNoPassword)
            return
        }
        copyToClipboard(context, clipPassword, entry.password, sensitive = true)
        touchAccount(entry)
        toast(toastCopiedPassword)
        if (close) onFinish()
    }

    fun copyTotp(entry: TotpEntry?, close: Boolean) {
        if (entry == null) {
            toast(toastNoTotp)
            return
        }
        val code = runCatching {
            TotpGenerator.generateCode(
                secret = entry.secret,
                nowMs = System.currentTimeMillis(),
                period = entry.period.coerceAtLeast(1),
                digits = entry.digits,
                algorithm = TotpAlgorithm.from(entry.algorithm)
            )
        }.getOrNull()
        if (code == null) {
            toast(toastInvalidTotp)
            return
        }
        copyToClipboard(context, clipTotp, code.code, sensitive = true)
        touchTotp(entry)
        toast(toastCopiedTotp)
        if (close) onFinish()
    }

    fun copyApiKey(config: AiConfigWithTags, key: AiKey) {
        if (key.apiKey.isBlank()) {
            toast(toastEmptyKey)
            return
        }
        copyToClipboard(context, clipApiKey, key.apiKey, sensitive = true)
        touchAi(config)
        toast(toastCopiedKey)
        onFinish()
    }

    /**
     * 点整行：先复制用户名（为空则直接复制密码），再起一条通知栏接力会话。
     *
     * 通知能发出去 = 用户下拉通知栏就能继续拿密码 / 2FA，本页立刻退出，回到原 App 粘贴；
     * 发不出去（未授权 / 用户关了通知）= 不退出，就地展开行内接力条，能力一点不打折。
     */
    fun openAccount(entry: AccountEntry) {
        val hasUsername = entry.username.isNotBlank()
        val primary = if (hasUsername) entry.username else entry.password
        if (primary.isBlank()) {
            toast(toastNothingToCopy)
            return
        }
        copyToClipboard(
            context,
            if (hasUsername) clipUsername else clipPassword,
            primary,
            sensitive = true
        )

        val totp = linkedTotps[entry.id]
        val session = runCatching { startRelaySession(context, entry, totp) }.getOrNull()
        val copiedLabel = if (hasUsername) itemUsername else itemPassword
        // 先算出「还能继续复制什么」，再挑对应的单数 / 复数句模板，避免拼接句子碎片。
        val remaining = listOfNotNull(
            itemPassword.takeIf { entry.password.isNotEmpty() },
            totpFallbackLabel.takeIf { totp != null }
        )
        val status = when (remaining.size) {
            0 -> relayStatusAccount
            1 -> context.getString(
                R.string.qfill_relay_status_continue_one,
                copiedLabel,
                remaining[0]
            )
            else -> context.getString(
                R.string.qfill_relay_status_continue_many,
                copiedLabel,
                remaining[0],
                remaining[1]
            )
        }
        val shown = session?.let { s ->
            runCatching { RelayCopyNotification.show(context, s, status) }.getOrDefault(false)
        } ?: false

        if (shown) {
            touchAccount(entry)
            toast(
                when {
                    hasUsername && entry.password.isNotEmpty() -> toastRelayPassword
                    hasUsername -> toastRelayUsername
                    else -> toastRelayPasswordOnly
                }
            )
            onFinish()
        } else {
            fallbackAccountId = entry.id
            toast(if (hasUsername) toastFallbackUsername else toastFallbackPassword)
        }
    }

    val showAccounts = filter == QuickFilter.ALL || filter == QuickFilter.ACCOUNT
    val showTotps = filter == QuickFilter.ALL || filter == QuickFilter.TOTP
    val showAi = filter == QuickFilter.ALL || filter == QuickFilter.AI
    val hitCount = (if (showAccounts) rankedAccounts.size else 0) +
        (if (showTotps) rankedTotps.size else 0) +
        (if (showAi) rankedAi.size else 0)

    // 通知权限提示条：只在 Android 13+ 且确实拿不到通知时出现，且可一键关掉。
    val showNotifyHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !canPostNotifications && !hintDismissed

    Column(
        Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
    ) {
        QuickFillHandle()
        QuickFillHeader(title = stringResource(R.string.qfill_title), onClose = onFinish)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .focusRequester(focusRequester)
        ) {
            BkSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.qfill_search_placeholder)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickFilter.entries.forEach { item ->
                BkFilterPill(
                    label = stringResource(item.labelRes),
                    selected = filter == item,
                    compact = true,
                    onClick = { filter = item }
                )
            }
        }
        if (showNotifyHint) {
            Spacer(Modifier.height(8.dp))
            QuickNotifyHint(
                onEnable = onRequestNotification,
                onDismiss = { hintDismissed = true }
            )
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showAccounts && rankedAccounts.isNotEmpty()) {
                if (filter == QuickFilter.ALL) {
                    item(key = "header-account") {
                        BkSectionLabel(
                            stringResource(R.string.qfill_section_accounts, rankedAccounts.size)
                        )
                    }
                }
                items(items = rankedAccounts, key = { "account-${it.id}" }) { entry ->
                    val linked = linkedTotps[entry.id]
                    Column {
                        QuickAccountRow(
                            entry = entry,
                            hasTotp = linked != null,
                            onOpen = { openAccount(entry) },
                            onCopyUsername = { copyUsername(entry, true) },
                            onCopyPassword = { copyPassword(entry, true) }
                        )
                        if (fallbackAccountId == entry.id) {
                            QuickInlineRelay(
                                hasUsername = entry.username.isNotBlank(),
                                hasPassword = entry.password.isNotEmpty(),
                                hasTotp = linked != null,
                                onCopyUsername = { copyUsername(entry, false) },
                                onCopyPassword = { copyPassword(entry, false) },
                                onCopyTotp = { copyTotp(linked, false) },
                                onDone = onFinish
                            )
                        }
                    }
                }
            }
            if (showTotps && rankedTotps.isNotEmpty()) {
                if (filter == QuickFilter.ALL) {
                    item(key = "header-totp") {
                        BkSectionLabel(
                            stringResource(R.string.qfill_section_totp, rankedTotps.size)
                        )
                    }
                }
                items(items = rankedTotps, key = { "totp-${it.id}" }) { entry ->
                    QuickTotpRow(
                        entry = entry,
                        nowMs = nowMs,
                        onCopy = { copyTotp(entry, true) }
                    )
                }
            }
            if (showAi && rankedAi.isNotEmpty()) {
                if (filter == QuickFilter.ALL) {
                    item(key = "header-ai") {
                        BkSectionLabel(
                            stringResource(R.string.qfill_section_ai, rankedAi.size)
                        )
                    }
                }
                items(items = rankedAi, key = { "ai-${it.entry.id}" }) { config ->
                    QuickAiRow(
                        config = config,
                        onCopyKey = { key -> copyApiKey(config, key) }
                    )
                }
            }
            if (hitCount == 0) {
                item(key = "empty") {
                    BkEmpty(
                        icon = Icons.Filled.Search,
                        title = if (trimmedQuery.isNotEmpty()) {
                            stringResource(R.string.qfill_empty_search_title)
                        } else {
                            stringResource(R.string.qfill_empty_title)
                        },
                        desc = if (trimmedQuery.isNotEmpty()) {
                            stringResource(R.string.qfill_empty_search_desc)
                        } else {
                            stringResource(R.string.qfill_empty_desc)
                        }
                    )
                }
            }
        }
    }
}

/** 通知权限提示条：一句解释 + 一个直接请求的按钮，可一键关掉不挡内容。 */
@Composable
internal fun QuickNotifyHint(onEnable: () -> Unit, onDismiss: () -> Unit) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.accentSoft)
            .padding(start = 12.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Notifications,
            contentDescription = null,
            tint = c.accent,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.qfill_notify_hint),
            fontSize = 11.5.sp,
            color = c.accent,
            lineHeight = 16.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.qfill_notify_action),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.onAccent,
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(c.accent)
                .tactileClickable(pressedScale = 0.93f, haptic = true) { onEnable() }
                .padding(horizontal = 9.dp, vertical = 5.dp)
        )
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .tactileClickable(pressedScale = 0.9f) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.qfill_cd_dismiss_hint),
                tint = c.accent.copy(alpha = 0.7f),
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
