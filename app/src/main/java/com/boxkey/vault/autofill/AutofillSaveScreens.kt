package com.boxkey.vault.autofill

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.data.CustomFieldInput
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupSelector
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/* ============================== 空态 ============================== */

/** 金库尚未初始化：自动填充不能凭空工作，给出一个明确、可退出的引导。 */
@Composable
internal fun NeedsSetupContent(onCancel: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        BkEmpty(
            icon = Icons.Filled.Lock,
            title = stringResource(R.string.fill_setup_title),
            desc = stringResource(R.string.fill_setup_desc),
            action = {
                Box(Modifier.width(180.dp)) {
                    BkPrimaryButton(text = stringResource(R.string.common_close), onClick = onCancel)
                }
            }
        )
    }
}

/**
 * 保存草稿已失效：一次性令牌被消费 / 超时 / 金库重锁清空 / 页面重建丢失。
 *
 * 刻意不渲染任何表单：一份「密码为空」的保存页会诱导用户误存一条残缺记录，
 * 不如明确告诉他回原应用再操作一次。
 */
@Composable
internal fun SaveExpiredContent(onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        BkEmpty(
            icon = Icons.Filled.Warning,
            title = stringResource(R.string.fill_expired_title),
            desc = stringResource(R.string.fill_expired_desc),
            action = {
                Box(Modifier.width(180.dp)) {
                    BkPrimaryButton(text = stringResource(R.string.common_close), onClick = onClose)
                }
            }
        )
    }
}

/* ============================== SAVE 模式 ============================== */

/**
 * 保存确认页：识别同站点、同用户名的既有条目后，默认给出「更新已有密码」；
 * 用户也可一键切换成「保存为新账号」，走完整的新建表单。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutofillSaveContent(
    vault: VaultSession,
    webDomain: String?,
    webScheme: String?,
    appPackage: String?,
    appLabel: String?,
    saveUsername: String,
    savePassword: String,
    onCancel: () -> Unit,
    onSaved: () -> Unit
) {
    val c = BkTheme.colors
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    // 与选择页同一判据：设置里显式添加的受信任浏览器也要在保存页生效，
    // 否则同一来源会出现「选择页认它是浏览器、保存页却把包名当应用名」的认知分裂。
    val app = LocalContext.current.applicationContext as BoxKeyApp
    val extraBrowsers by app.container.settings.customBrowserPackages.collectAsState()
    // 与服务端同一份 TOFU 钉扎配置：签名对不上就不许当成可信浏览器。
    val customCertPins by app.container.settings.customBrowserCertPins.collectAsState()

    // 保存页比选择页更需要「真伪」：这里一旦把来源认成可信浏览器，用户就能一键覆盖
    // 该域名下的真实密码。因此浏览器签名核验失败同样降级为「应用内嵌网页」。
    val originTrust = remember(
        webDomain,
        webScheme,
        appPackage,
        extraBrowsers,
        customCertPins,
        app
    ) {
        AutofillMatcher.assessOriginTrust(webDomain, webScheme, appPackage, extraBrowsers)
            .verifiedFor(app, appPackage, extraBrowsers, customCertPins)
    }

    val accountsFlow = remember(vault) { vault.accounts.observeAll("", null, GroupFilter.ALL) }
    val accounts by accountsFlow.collectAsState(initial = emptyList())
    val entries = remember(accounts) { accounts.map { it.entry } }

    val groupsFlow = remember(vault) { vault.groups.observeByScope(GroupScope.ACCOUNT) }
    val groups by groupsFlow.collectAsState(initial = emptyList())

    // 改密更新支持：同站点候选里，用户名与本次抓取的用户名完全一致的那一条。
    //
    // 这里刻意从宽松的 `matchAccounts`（65 / 50 / 40 分的标题与备注猜测都会命中）改为
    // 严格的 `matchAccountsForAutoFill`，并额外要求来源本身允许严格匹配：
    // 一个把自己应用名改成「GitHub」的假 App，或一个公网明文 HTTP 页面，都不能把
    // 用户真实保存的 GitHub 条目呈现成「更新已有密码」——那一次点击就会覆盖真实密码。
    val existingCandidate = remember(
        entries,
        webDomain,
        webScheme,
        appPackage,
        appLabel,
        saveUsername,
        extraBrowsers,
        originTrust
    ) {
        if (saveUsername.isBlank() || !originTrust.allowsStrictAutoMatch()) {
            null
        } else {
            AutofillMatcher.matchAccountsForAutoFill(
                entries,
                webDomain,
                webScheme,
                appPackage,
                appLabel,
                extraBrowsers
            ).firstOrNull { it.username.equals(saveUsername, ignoreCase = true) }
        }
    }

    val suggestedTitle = remember(webDomain, appLabel, appPackage, extraBrowsers) {
        AutofillMatcher.suggestTitle(webDomain, appLabel, appPackage, extraBrowsers)
    }
    val defaultWebsite = remember(webDomain, webScheme, appPackage, extraBrowsers) {
        when {
            !webDomain.isNullOrBlank() -> {
                // 保留原始协议：内网 / 老站点常跑明文 HTTP，强行补成 https:// 会存下一条
                // 打不开的假网址，下次匹配也就对不上了。
                if (webScheme?.trim()?.lowercase() == "http") {
                    "http://$webDomain"
                } else {
                    "https://$webDomain"
                }
            }
            !appPackage.isNullOrBlank() &&
                !AutofillMatcher.isBrowserPackage(appPackage, extraBrowsers) -> "androidapp://$appPackage"
            else -> ""
        }
    }

    var updateMode by rememberSaveable { mutableStateOf(true) }
    var title by rememberSaveable { mutableStateOf(suggestedTitle) }
    var username by rememberSaveable { mutableStateOf(saveUsername) }
    // 明文密码仅驻留内存，绝不经 rememberSaveable 写入 onSaveInstanceState Bundle。
    var password by remember { mutableStateOf(savePassword) }
    var websiteUrl by rememberSaveable { mutableStateOf(defaultWebsite) }
    var groupId by remember { mutableStateOf<Long?>(null) }
    var groupTouched by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 只存资源 id（必要时附带格式化参数），避免把已本地化的文案当哨兵值比较。
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var errorDetail by remember { mutableStateOf<String?>(null) }

    // 已有条目的分组只在用户尚未手动选组时作为新建表单的默认值。
    LaunchedEffect(existingCandidate?.id) {
        val candidate = existingCandidate
        if (candidate != null && !groupTouched) groupId = candidate.groupId
    }

    fun submit() {
        if (busy) return
        val target = if (updateMode) existingCandidate else null
        if (target == null && title.isBlank()) {
            errorRes = R.string.fill_error_title_required
            errorDetail = null
            return
        }
        if (target != null && password.isBlank()) {
            errorRes = R.string.fill_error_password_required
            errorDetail = null
            return
        }
        errorRes = null
        errorDetail = null
        busy = true
        scope.launch {
            val result = runCatching {
                if (target != null) {
                    val full = vault.accounts.observeFullById(target.id).first()
                    if (full != null) {
                        // 仅改密码（及缺失的网址），标签 / 自定义字段 / 备注 / 分组原样保留。
                        val patchedUrl = full.entry.websiteUrl?.takeIf { it.isNotBlank() }
                            ?: websiteUrl.trim().takeIf { it.isNotBlank() }
                        vault.accounts.saveWithFields(
                            full.entry.copy(password = password, websiteUrl = patchedUrl),
                            full.customFields.map { CustomFieldInput(it.name, it.value, it.sensitive) },
                            full.tags.map { it.name }
                        )
                    } else {
                        val patchedUrl = target.websiteUrl?.takeIf { it.isNotBlank() }
                            ?: websiteUrl.trim().takeIf { it.isNotBlank() }
                        vault.accounts.save(
                            target.copy(password = password, websiteUrl = patchedUrl),
                            emptyList(),
                            emptyList()
                        )
                    }
                } else {
                    vault.accounts.save(
                        AccountEntry(
                            title = title.trim(),
                            username = username.trim(),
                            password = password,
                            websiteUrl = websiteUrl.trim().takeIf { it.isNotBlank() },
                            groupId = groupId
                        ),
                        emptyList(),
                        emptyList()
                    )
                }
            }
            busy = false
            result.onSuccess {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onSaved()
            }.onFailure {
                errorRes = R.string.fill_error_save_failed
                errorDetail = it.localizedMessage
            }
        }
    }

    val saveFailedFallback = stringResource(R.string.fill_error_save_fallback)
    val errorMessage = errorRes?.let { res ->
        if (res == R.string.fill_error_save_failed) {
            stringResource(res, errorDetail ?: saveFailedFallback)
        } else {
            stringResource(res)
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.borderStrong,
        errorBorderColor = c.danger
    )

    Scaffold(
        containerColor = c.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.background),
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = c.textPrimary
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.fill_save_title),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    ) { inner ->
        Column(
            Modifier
                .padding(inner)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
        ) {
            // 来源横幅置顶（在「更新 / 新建」决策之前）：保存页比选择页更需要先回答
            // 「到底是谁在要这个密码」。一个把自己应用名改成「GitHub」的假 App，
            // 若能让用户点中「更新已有密码」，真实 GitHub 的密码就被静默覆盖了。
            AutofillSourceBar(
                originTrust = originTrust,
                webDomain = webDomain,
                appPackage = appPackage,
                appLabel = appLabel
            )
            if (originTrust.isRiskyOrigin()) {
                AutofillOriginRiskBanner(
                    originTrust = originTrust,
                    webDomain = webDomain,
                    appPackage = appPackage,
                    appLabel = appLabel
                )
                Spacer(Modifier.height(8.dp))
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (existingCandidate != null) {
                    SaveModeToggle(
                        updateMode = updateMode,
                        onSelect = { next ->
                            updateMode = next
                            errorRes = null
                            errorDetail = null
                        }
                    )
                    if (updateMode) {
                        Text(
                            text = stringResource(
                                R.string.fill_update_hint, existingCandidate.title
                            ),
                            fontSize = 12.5.sp,
                            color = c.textSecondary,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }

                if (updateMode && existingCandidate != null) {
                    AutofillExistingTargetCard(existingCandidate)

                    BkSectionLabel(stringResource(R.string.fill_section_new_password))
                    BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                        AutofillSecretField(
                            value = password,
                            onValueChange = {
                                password = it
                                if (errorRes == R.string.fill_error_password_required) {
                                    errorRes = null
                                    errorDetail = null
                                }
                            },
                            label = stringResource(R.string.fill_label_new_password)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel(stringResource(R.string.fill_section_group))
                        BkGroupCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                            GroupSelector(
                                groups = groups,
                                selectedGroupId = groupId,
                                onSelect = {
                                    groupTouched = true
                                    groupId = it
                                },
                                onCreateGroup = { name ->
                                    scope.launch {
                                        val newId = vault.groups.create(GroupScope.ACCOUNT, name)
                                        if (newId != null) {
                                            groupTouched = true
                                            groupId = newId
                                        }
                                    }
                                }
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel(stringResource(R.string.fill_section_login_info))
                        BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = title,
                                    onValueChange = {
                                        title = it
                                        if (errorRes == R.string.fill_error_title_required) {
                                            errorRes = null
                                            errorDetail = null
                                        }
                                    },
                                    label = { Text(stringResource(R.string.fill_label_title)) },
                                    isError = errorRes == R.string.fill_error_title_required,
                                    supportingText = if (errorRes == R.string.fill_error_title_required) {
                                        ({ Text(stringResource(R.string.fill_field_title_support)) })
                                    } else {
                                        null
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text(stringResource(R.string.fill_label_username)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                AutofillSecretField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = stringResource(R.string.fill_label_password)
                                )
                                OutlinedTextField(
                                    value = websiteUrl,
                                    onValueChange = { websiteUrl = it },
                                    label = { Text(stringResource(R.string.fill_label_website)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                errorMessage?.let { message ->
                    Text(
                        text = message,
                        fontSize = 12.5.sp,
                        color = c.danger,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                BkPrimaryButton(
                    text = if (updateMode && existingCandidate != null) {
                        stringResource(R.string.fill_action_update_password)
                    } else {
                        stringResource(R.string.fill_save_title)
                    },
                    onClick = { submit() },
                    busy = busy
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** 两段式柔和胶囊切换（与主题切换同语言，但只承载「更新 / 新建」这一个决策）。 */
@Composable
private fun SaveModeToggle(
    updateMode: Boolean,
    onSelect: (Boolean) -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(c.surfaceMuted)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SaveModeSegment(
            text = stringResource(R.string.fill_mode_update),
            selected = updateMode,
            modifier = Modifier.weight(1f)
        ) { onSelect(true) }
        SaveModeSegment(
            text = stringResource(R.string.fill_mode_create),
            selected = !updateMode,
            modifier = Modifier.weight(1f)
        ) { onSelect(false) }
    }
}

@Composable
private fun SaveModeSegment(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    val bg by animateColorAsState(
        targetValue = if (selected) c.surfaceElevated else Color.Transparent,
        animationSpec = tween(160),
        label = "saveModeBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) c.textPrimary else c.textSecondary,
        animationSpec = tween(160),
        label = "saveModeFg"
    )
    Box(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .then(
                if (selected) {
                    Modifier.border(0.5.dp, c.border, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                }
            )
            .tactileClickable(pressedScale = 0.97f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}

/** 更新模式的目标账号摘要：只读展示，杜绝误改既有资料。 */
@Composable
private fun AutofillExistingTargetCard(entry: AccountEntry) {
    val c = BkTheme.colors
    val subtitle = listOfNotNull(
        entry.username.takeIf { it.isNotBlank() },
        entry.email?.takeIf { it.isNotBlank() && it != entry.username }
    ).joinToString(" · ").ifBlank { stringResource(R.string.fill_no_username) }

    BkGroupCard(contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BkAvatar(name = entry.title, size = 42.dp, pinned = entry.pinned)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.5.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            BkPill(
                text = stringResource(R.string.fill_pill_update),
                style = PillStyle.BRAND,
                withDot = false
            )
        }
    }
}

/** 密码输入 + 眼睛显隐（复用全站 `ic_eye` / `ic_eye_off`，不引入扩展图标库）。 */
@Composable
private fun AutofillSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String
) {
    val c = BkTheme.colors
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accent,
            unfocusedBorderColor = c.borderStrong,
            errorBorderColor = c.danger
        ),
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    painter = painterResource(
                        if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye
                    ),
                    contentDescription = if (visible) {
                        stringResource(R.string.common_hide_password)
                    } else {
                        stringResource(R.string.common_show_password)
                    },
                    tint = if (visible) c.accent else c.textTertiary,
                    modifier = Modifier.size(19.dp)
                )
            }
        },
        // 输入法隐私：显隐仅由 visualTransformation 控制，键盘类型始终使用 Password 语义
        // 并关闭自动纠错 / 联想，避免第三方输入法将密码记入个人词库或云端同步。
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
