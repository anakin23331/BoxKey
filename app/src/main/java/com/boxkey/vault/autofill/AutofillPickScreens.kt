package com.boxkey.vault.autofill

import android.content.Context
import android.service.autofill.Dataset
import android.view.autofill.AutofillId
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.CustomFieldInput
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkSearchField
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/* ============================== PICK 模式 ============================== */

/**
 * 选择页：按 [otpMode] 分流到账号列表或 2FA 列表。
 *
 * 两个列表共享同一套外壳（顶栏 / 来源胶囊 / 风险横幅 / 搜索栏 / Snackbar），避免两种模式
 * 在视觉与交互上慢慢漂移；来源可信度也只在这里评估一次，两个列表用的是同一判据。
 */
@Composable
fun AutofillPickContent(
    vault: VaultSession,
    otpMode: Boolean,
    usernameId: AutofillId?,
    passwordId: AutofillId?,
    otpId: AutofillId?,
    webDomain: String?,
    webScheme: String?,
    appPackage: String?,
    appLabel: String?,
    onCancel: () -> Unit,
    onFilled: (Dataset) -> Unit
) {
    // 设置里用户显式添加的「受信任浏览器」：与内置浏览器表同等对待，
    // 只影响「这是不是浏览器进程」的判定，不放宽任何域名 / 协议规则。
    val app = LocalContext.current.applicationContext as BoxKeyApp
    val extraBrowsers by app.container.settings.customBrowserPackages.collectAsState()
    // TOFU 钉扎：自定义浏览器必须逐次比对首次信任时锁定的签名指纹，
    // 与服务端 `BoxKeyAutofillService` 读的是同一份配置。
    val customCertPins by app.container.settings.customBrowserCertPins.collectAsState()

    // 防 WebDomain 伪造 / 明文 HTTP / 恶意 App 伪装的唯一判据，统一来自匹配引擎；
    // 浏览器包名还必须在**运行时**通过真伪核验：未安装 / 侧载的 OEM 包名（如小米机上的
    // `com.vivo.browser`）一律降级为「应用内嵌网页」，自动挂风险横幅并隐藏「顺便关联」。
    val originTrust = remember(webDomain, webScheme, appPackage, extraBrowsers, customCertPins) {
        AutofillMatcher.assessOriginTrust(webDomain, webScheme, appPackage, extraBrowsers)
            .verifiedFor(app, appPackage, extraBrowsers, customCertPins)
    }

    if (otpMode) {
        AutofillTotpPick(
            vault, otpId, originTrust, webDomain, webScheme, appPackage, appLabel,
            extraBrowsers, onCancel, onFilled
        )
    } else {
        AutofillAccountPick(
            vault, usernameId, passwordId, originTrust, webDomain, webScheme, appPackage,
            appLabel, extraBrowsers, onCancel, onFilled
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutofillPickShell(
    title: String,
    originTrust: AutofillMatcher.OriginTrust,
    webDomain: String?,
    appPackage: String?,
    appLabel: String?,
    searchPlaceholder: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onCancel: () -> Unit,
    snackbar: SnackbarHostState,
    listContent: LazyListScope.() -> Unit
) {
    val c = BkTheme.colors
    Scaffold(
        containerColor = c.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.background),
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = c.textPrimary
                        )
                    }
                },
                title = {
                    Text(
                        title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize().imePadding()) {
            AutofillSourceBar(originTrust, webDomain, appPackage, appLabel)
            // 正常 HTTPS 浏览器场景零噪音：只有明文 HTTP / App 内嵌页才出横幅。
            if (originTrust.isRiskyOrigin()) {
                AutofillOriginRiskBanner(originTrust, webDomain, appPackage, appLabel)
                Spacer(Modifier.height(8.dp))
            }
            Box(Modifier.padding(horizontal = 16.dp)) {
                BkSearchField(query, onQueryChange, searchPlaceholder)
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = listContent
            )
        }
    }
}

/** 需要红色 / 琥珀色风险提示的来源（其余场景保持零噪音）。 */
internal fun AutofillMatcher.OriginTrust.isRiskyOrigin(): Boolean =
    this == AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP ||
        this == AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP

/**
 * 把「包名看起来是浏览器」升级为「运行时核验过是真浏览器」。
 *
 * 仅对 [AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS] /
 * [AutofillMatcher.OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP] 生效：其余等级本来就不可信，
 * 无需再查 `PackageManager`。核验不通过时降级为
 * [AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP] —— 界面据此自动弹出琥珀色
 * 风险横幅、隐藏「顺便关联」开关，保存页也不再允许命中「更新已有密码」。
 *
 * @param customCertPins 自定义浏览器的 TOFU `包名 -> 证书 SHA-256` 锁定值；与服务端
 *        （`BoxKeyAutofillService.assessVerifiedOriginTrust`）用的是同一判据，
 *        避免两处对同一来源给出不一致的结论。
 */
internal fun AutofillMatcher.OriginTrust.verifiedFor(
    context: Context,
    appPackage: String?,
    extraBrowsers: Set<String>,
    customCertPins: Map<String, String>
): AutofillMatcher.OriginTrust {
    val isBrowserTrust = this == AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS ||
        this == AutofillMatcher.OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP
    if (!isBrowserTrust) return this

    val verified = BrowserSignatureVerifier.isVerifiedBrowser(
        context, appPackage, extraBrowsers, customCertPins
    )
    return if (verified) this else AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP
}

/**
 * 是否允许「严格匹配」——即把同名条目当成**可覆盖**的既有账号。
 *
 * 白名单与免确认直出完全一致：可信浏览器 HTTPS / 本机内网 HTTP / 原生 App。
 * 公网明文 HTTP、内嵌 WebView（含浏览器签名核验失败被降级的）与非法协议一律拒绝。
 */
internal fun AutofillMatcher.OriginTrust.allowsStrictAutoMatch(): Boolean =
    this == AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS ||
        this == AutofillMatcher.OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP ||
        this == AutofillMatcher.OriginTrust.NATIVE_APP

/**
 * 来源胶囊：把「到底是谁在要这个密码」摆在第一屏。
 *
 * - 公网明文 HTTP：红色胶囊 + 完整 `http://` 前缀，协议本身即是警示；
 * - 其余网页：品牌色胶囊显示域名；
 * - 原生 App：胶囊显示应用名，下方再用等宽灰字小号补上**真实包名** ——
 *   一个把自己命名为「GitHub」的 App，骗得过应用名，骗不过 `com.fake.xxx`。
 */
@Composable
internal fun AutofillSourceBar(
    originTrust: AutofillMatcher.OriginTrust,
    webDomain: String?,
    appPackage: String?,
    appLabel: String?
) {
    val c = BkTheme.colors
    val domain = webDomain?.trim()?.takeIf { it.isNotEmpty() }
    val label = appLabel?.trim()?.takeIf { it.isNotEmpty() }
    val pkg = appPackage?.trim()?.takeIf { it.isNotEmpty() }
    val insecureHttp = originTrust == AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP
    val native = originTrust == AutofillMatcher.OriginTrust.NATIVE_APP

    // 胶囊文案优先级：网页域名（明文 HTTP 带完整协议）> 原生 App 应用名 > 包名兜底。
    val pillText: String? = when {
        domain != null -> if (insecureHttp) "http://$domain" else domain
        native -> label ?: pkg
        else -> label
    }
    if (pillText == null) return

    val pillStyle = if (insecureHttp && domain != null) PillStyle.ERR else PillStyle.BRAND
    // 只有原生 App 场景才需要补包名：应用名可以随便改，包名不行。
    // 应用名与包名完全相同时不重复两行，避免正常 App 出现无意义噪音。
    val realPackage = if (native && domain == null) {
        pkg?.takeIf { label != null && !it.equals(label, ignoreCase = true) }
    } else {
        null
    }

    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.fill_source_label), fontSize = 11.5.sp, color = c.textTertiary)
            Spacer(Modifier.width(8.dp))
            BkPill(pillText, pillStyle, withDot = false, modifier = Modifier.widthIn(max = 260.dp))
        }
        if (realPackage != null) {
            Spacer(Modifier.height(5.dp))
            Text(
                realPackage, fontSize = 10.5.sp, fontFamily = c.monoFamily,
                color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 34.dp)
            )
        }
    }
}

/**
 * 高危来源横幅（只在明文 HTTP / App 内嵌 WebView 时出现）。
 *
 * 视觉沿用圆润克制的卡片语言：柔和底色 + 同色系描边 + 16dp 图标，
 * 既足够醒目，又不会像系统弹窗一样粗暴打断用户。
 */
@Composable
internal fun AutofillOriginRiskBanner(
    originTrust: AutofillMatcher.OriginTrust,
    webDomain: String?,
    appPackage: String?,
    appLabel: String?
) {
    val c = BkTheme.colors
    val insecureHttp = originTrust == AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP
    val embeddedWebView = originTrust == AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP
    if (!insecureHttp && !embeddedWebView) return

    val tint = if (insecureHttp) c.danger else c.warn
    val background = if (insecureHttp) c.dangerSoft else c.warnSoft
    val title = if (insecureHttp) {
        stringResource(R.string.fill_risk_http_title)
    } else {
        stringResource(R.string.fill_risk_webview_title)
    }
    val desc = if (insecureHttp) {
        stringResource(R.string.fill_risk_http_desc)
    } else {
        val safeLabel = appLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: stringResource(R.string.fill_risk_unknown_app)
        val safePkg = appPackage?.trim()?.takeIf { it.isNotEmpty() }
            ?: stringResource(R.string.fill_risk_unknown_package)
        val safeDomain = webDomain?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
        stringResource(R.string.fill_risk_webview_desc, safeLabel, safePkg, safeDomain)
    }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(0.8.dp, tint.copy(alpha = 0.38f), RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            Icons.Filled.Warning, contentDescription = null,
            tint = tint, modifier = Modifier.padding(top = 1.dp).size(16.dp)
        )
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint)
            Spacer(Modifier.height(3.dp))
            Text(desc, fontSize = 12.sp, color = tint.copy(alpha = 0.88f), lineHeight = 17.sp)
        }
    }
}

@Composable
private fun AutofillAccountPick(
    vault: VaultSession,
    usernameId: AutofillId?,
    passwordId: AutofillId?,
    originTrust: AutofillMatcher.OriginTrust,
    webDomain: String?,
    webScheme: String?,
    appPackage: String?,
    appLabel: String?,
    extraBrowsers: Set<String>,
    onCancel: () -> Unit,
    onFilled: (Dataset) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as BoxKeyApp
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }

    // 默认关闭：只有用户主动打开才写入关联，零静默篡改账号资料。
    var rememberBinding by rememberSaveable { mutableStateOf(false) }

    val accountsFlow = remember(vault) { vault.accounts.observeAll("", null, GroupFilter.ALL) }
    val accounts by accountsFlow.collectAsState(initial = emptyList())
    val entries = remember(accounts) { accounts.map { it.entry } }

    val recommended = remember(entries, webDomain, webScheme, appPackage, appLabel, extraBrowsers) {
        AutofillMatcher.matchAccounts(
            entries, webDomain, webScheme, appPackage, appLabel, extraBrowsers
        )
    }
    val recommendedIds = remember(recommended) { recommended.map { it.id }.toSet() }
    val others = remember(entries, recommendedIds) {
        if (recommendedIds.isEmpty()) entries else entries.filter { it.id !in recommendedIds }
    }
    val filtered: List<AccountEntry> = remember(entries, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            emptyList()
        } else {
            entries.filter { e ->
                e.title.contains(q, true) || e.username.contains(q, true) ||
                    e.email?.contains(q, true) == true ||
                    e.websiteUrl?.contains(q, true) == true ||
                    e.notes?.contains(q, true) == true
            }
        }
    }

    /**
     * 「顺便关联」的目标展示名；同时充当**是否允许绑定**的安全闸门。
     *
     * 只有可信浏览器（HTTPS / 本机内网 HTTP）与原生 App 才有值：
     * 公网明文 HTTP、App 内嵌 WebView、BLOCKED 一律为 `null`，开关根本不会被渲染 ——
     * 绝不给钓鱼来源或内嵌页一次被用户点头绑进账号的机会。
     */
    val bindTargetDisplay: String? = remember(originTrust, webDomain, appPackage, appLabel) {
        when (originTrust) {
            AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS,
            AutofillMatcher.OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP ->
                AutofillMatcher.extractHost(webDomain)
            AutofillMatcher.OriginTrust.NATIVE_APP ->
                appLabel?.trim()?.takeIf { it.isNotEmpty() }
                    ?: appPackage?.trim()?.takeIf { it.isNotEmpty() }
            else -> null
        }
    }

    fun fill(entry: AccountEntry) {
        val dataset = AutofillContract.buildAccountDataset(
            context, entry.title, entry.username, entry.password, usernameId, passwordId
        )
        if (dataset == null) {
            scope.launch { snackbar.showSnackbar(context.getString(R.string.fill_snack_no_credentials)) }
            return
        }
        // 回填与「关联来源」彻底解耦：先在后台登记绑定 + 最近使用，再立即把 Dataset 交给系统。
        // - appScope 不随本页 finish() 取消，用户点完就走也不会把写入丢在半路；
        // - observeFullById 取完整条目，标签 / 自定义字段原样回写，不丢资料；
        // - appendBinding 幂等，已有主网址时改写到备注（双绑），重复点击不产生多余写入。
        val shouldBind = rememberBinding && bindTargetDisplay != null
        app.container.appScope.launch(Dispatchers.IO) {
            if (shouldBind) {
                runCatching {
                    val full = vault.accounts.observeFullById(entry.id).first()
                    if (full != null) {
                        val bound = AutofillMatcher.appendBinding(
                            full.entry, webDomain, webScheme, appPackage, extraBrowsers
                        )
                        if (bound != full.entry) {
                            vault.accounts.saveWithFields(
                                bound,
                                full.customFields.map { CustomFieldInput(it.name, it.value, it.sensitive) },
                                full.tags.map { it.name }
                            )
                        }
                    }
                }
            }
            runCatching { vault.accounts.touch(entry.id) }
        }
        onFilled(dataset)
    }

    val searching = query.isNotBlank()
    val showRecommended = !searching && recommended.isNotEmpty()
    val showAll = !searching && others.isNotEmpty()
    val showSearch = searching && filtered.isNotEmpty()
    val showEmpty = !showRecommended && !showAll && !showSearch

    AutofillPickShell(
        title = stringResource(R.string.fill_pick_title_account),
        originTrust = originTrust,
        webDomain = webDomain, appPackage = appPackage, appLabel = appLabel,
        searchPlaceholder = stringResource(R.string.fill_pick_search_account),
        query = query, onQueryChange = { query = it },
        onCancel = onCancel, snackbar = snackbar
    ) {
        // 置顶一行「顺便关联」：来源不可安全绑定时 bindTargetDisplay 为 null，整块不渲染。
        val bindTarget = bindTargetDisplay
        if (bindTarget != null && entries.isNotEmpty()) {
            item(key = "bind-toggle") {
                AutofillBindToggle(rememberBinding, bindTarget) { rememberBinding = it }
            }
        }
        if (searching) {
            if (filtered.isNotEmpty()) {
                item(key = "search-header") {
                    BkSectionLabel(
                        stringResource(R.string.fill_section_search_results, filtered.size)
                    )
                }
                items(items = filtered, key = { "q-${it.id}" }) { entry ->
                    AutofillAccountCard(entry, highlight = false) { fill(entry) }
                }
            }
        } else {
            if (recommended.isNotEmpty()) {
                item(key = "rec-header") {
                    // 来源可疑时先把「请核对来源」写在标题里，把二次确认前置到点击之前。
                    BkSectionLabel(
                        if (originTrust.isRiskyOrigin()) {
                            stringResource(R.string.fill_section_maybe_match)
                        } else {
                            stringResource(R.string.fill_section_recommended)
                        }
                    )
                }
                items(items = recommended, key = { "rec-${it.id}" }) { entry ->
                    AutofillAccountCard(entry, highlight = true) { fill(entry) }
                }
            }
            if (others.isNotEmpty()) {
                item(key = "all-header") {
                    BkSectionLabel(stringResource(R.string.fill_section_all_accounts))
                }
                items(items = others, key = { "all-${it.id}" }) { entry ->
                    AutofillAccountCard(entry, highlight = false) { fill(entry) }
                }
            }
        }
        if (showEmpty) {
            item(key = "empty") {
                AutofillPickEmpty(
                    title = if (searching) {
                        stringResource(R.string.fill_empty_search_account_title)
                    } else {
                        stringResource(R.string.fill_empty_account_title)
                    },
                    desc = if (searching) {
                        stringResource(R.string.fill_empty_search_account_desc)
                    } else {
                        stringResource(R.string.fill_empty_account_desc)
                    }
                )
            }
        }
    }
}

/**
 * 「填充时顺便关联此来源」轻量开关。
 *
 * 只在来源**安全可绑定**时由 `AutofillAccountPick` 渲染（见 `bindTargetDisplay`）：
 * 公网明文 HTTP、App 内嵌 WebView、BLOCKED 场景连这个入口都不存在，从源头上不给
 * 钓鱼来源一次被「顺手」写进账号的机会。默认关闭，点击整行或开关都可切换。
 */
@Composable
private fun AutofillBindToggle(
    checked: Boolean,
    target: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = BkTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (checked) c.accentSoft else c.surface,
        border = BorderStroke(
            width = if (checked) 0.9.dp else 0.5.dp,
            color = if (checked) c.accent.copy(alpha = 0.42f) else c.border
        ),
        modifier = Modifier.fillMaxWidth().tactileClickable(pressedScale = 0.99f, haptic = true) {
            onCheckedChange(!checked)
        }
    ) {
        Row(
            Modifier.padding(start = 13.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.fill_bind_title), fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold, color = c.textPrimary
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(R.string.fill_bind_desc, target),
                    fontSize = 11.5.sp, color = c.textSecondary, lineHeight = 16.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun AutofillTotpPick(
    vault: VaultSession,
    otpId: AutofillId?,
    originTrust: AutofillMatcher.OriginTrust,
    webDomain: String?,
    webScheme: String?,
    appPackage: String?,
    appLabel: String?,
    extraBrowsers: Set<String>,
    onCancel: () -> Unit,
    onFilled: (Dataset) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as BoxKeyApp
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }

    // 250ms 心跳：既驱动倒计时秒数，也保证跨周期瞬间自动翻到新码。
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(250)
        }
    }

    val totpsFlow = remember(vault) { vault.totps.observeAll("", GroupFilter.ALL) }
    val totps by totpsFlow.collectAsState(initial = emptyList())

    val recommended = remember(totps, webDomain, webScheme, appPackage, appLabel, extraBrowsers) {
        AutofillMatcher.matchTotps(
            totps, webDomain, webScheme, appPackage, appLabel, extraBrowsers
        )
    }
    val recommendedIds = remember(recommended) { recommended.map { it.id }.toSet() }
    val others = remember(totps, recommendedIds) {
        if (recommendedIds.isEmpty()) totps else totps.filter { it.id !in recommendedIds }
    }
    val filtered: List<TotpEntry> = remember(totps, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            emptyList()
        } else {
            totps.filter { e ->
                e.issuer.contains(q, true) || e.account.contains(q, true) ||
                    e.notes?.contains(q, true) == true
            }
        }
    }

    fun fill(entry: TotpEntry) {
        val targetId = otpId
        if (targetId == null) {
            scope.launch { snackbar.showSnackbar(context.getString(R.string.fill_snack_no_otp_field)) }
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
            scope.launch { snackbar.showSnackbar(context.getString(R.string.fill_snack_invalid_totp)) }
            return
        }
        val dataset = AutofillContract.buildOtpDataset(
            context, entry.issuer.ifBlank { context.getString(R.string.qfill_label_totp) },
            entry.account, code.code, targetId
        )
        app.container.appScope.launch(Dispatchers.IO) {
            runCatching { vault.totps.touch(entry.id) }
        }
        onFilled(dataset)
    }

    val searching = query.isNotBlank()
    val showRecommended = !searching && recommended.isNotEmpty()
    val showAll = !searching && others.isNotEmpty()
    val showSearch = searching && filtered.isNotEmpty()
    val showEmpty = !showRecommended && !showAll && !showSearch

    AutofillPickShell(
        title = stringResource(R.string.fill_pick_title_totp),
        originTrust = originTrust,
        webDomain = webDomain, appPackage = appPackage, appLabel = appLabel,
        searchPlaceholder = stringResource(R.string.fill_pick_search_totp),
        query = query, onQueryChange = { query = it },
        onCancel = onCancel, snackbar = snackbar
    ) {
        if (searching) {
            if (filtered.isNotEmpty()) {
                item(key = "search-header") {
                    BkSectionLabel(
                        stringResource(R.string.fill_section_search_results, filtered.size)
                    )
                }
                items(items = filtered, key = { "q-${it.id}" }) { entry ->
                    AutofillTotpCard(entry, nowMs, highlight = false) { fill(entry) }
                }
            }
        } else {
            if (recommended.isNotEmpty()) {
                item(key = "rec-header") {
                    BkSectionLabel(stringResource(R.string.fill_section_recommended))
                }
                items(items = recommended, key = { "rec-${it.id}" }) { entry ->
                    AutofillTotpCard(entry, nowMs, highlight = true) { fill(entry) }
                }
            }
            if (others.isNotEmpty()) {
                item(key = "all-header") {
                    BkSectionLabel(stringResource(R.string.fill_section_all_totp))
                }
                items(items = others, key = { "all-${it.id}" }) { entry ->
                    AutofillTotpCard(entry, nowMs, highlight = false) { fill(entry) }
                }
            }
        }
        if (showEmpty) {
            item(key = "empty") {
                AutofillPickEmpty(
                    title = if (searching) {
                        stringResource(R.string.fill_empty_search_totp_title)
                    } else {
                        stringResource(R.string.fill_empty_totp_title)
                    },
                    desc = if (searching) {
                        stringResource(R.string.fill_empty_search_totp_desc)
                    } else {
                        stringResource(R.string.fill_empty_totp_desc)
                    }
                )
            }
        }
    }
}

/* ============================== 列表卡片 ============================== */

@Composable
private fun AutofillAccountCard(
    entry: AccountEntry,
    highlight: Boolean,
    onFill: () -> Unit
) {
    val c = BkTheme.colors
    val subtitle = listOfNotNull(
        entry.username.takeIf { it.isNotBlank() },
        entry.email?.takeIf { it.isNotBlank() && it != entry.username }
    ).joinToString(" · ").ifBlank { stringResource(R.string.fill_no_username) }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(
            width = if (highlight) 0.9.dp else 0.5.dp,
            color = if (highlight) c.accent.copy(alpha = 0.42f) else c.border
        ),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier.fillMaxWidth()
            .tactileClickable(pressedScale = 0.985f, haptic = true, onClick = onFill)
    ) {
        Row(
            Modifier.padding(start = 13.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BkAvatar(name = entry.title, size = 42.dp, pinned = entry.pinned)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    subtitle, fontSize = 12.5.sp, color = c.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.fill_action_fill), fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, color = c.accent
            )
        }
    }
}

@Composable
private fun AutofillTotpCard(
    entry: TotpEntry,
    nowMs: Long,
    highlight: Boolean,
    onFill: () -> Unit
) {
    val c = BkTheme.colors
    val period = entry.period.coerceAtLeast(1)
    val periodMs = period * 1000L
    // 与 TotpGenerator 完全一致的整数窗口计算：跨窗口瞬间不抖动。
    val window = Math.floorDiv(nowMs / 1000L, period.toLong())
    val code = remember(entry.secret, entry.algorithm, entry.digits, entry.period, window) {
        runCatching {
            TotpGenerator.generateCode(
                secret = entry.secret,
                nowMs = window * periodMs,
                period = period,
                digits = entry.digits,
                algorithm = TotpAlgorithm.from(entry.algorithm)
            )
        }.getOrNull()
    }
    val remaining = (((periodMs - Math.floorMod(nowMs, periodMs)) + 999L) / 1000L)
        .toInt()
        .coerceIn(1, period)
    val urgent = remaining <= 5
    val subtitle = entry.account.takeIf { it.isNotBlank() }
        ?: entry.notes?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.fill_no_account)

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(
            width = if (highlight) 0.9.dp else 0.5.dp,
            color = if (highlight) c.accent.copy(alpha = 0.42f) else c.border
        ),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier.fillMaxWidth()
            .tactileClickable(pressedScale = 0.985f, haptic = true, onClick = onFill)
    ) {
        Row(
            Modifier.padding(start = 13.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BkAvatar(
                name = entry.issuer.ifBlank { stringResource(R.string.qfill_label_totp) },
                size = 42.dp,
                pinned = entry.pinned
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.issuer.ifBlank { stringResource(R.string.fill_unnamed_totp) },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, color = c.textPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle, fontSize = 12.sp, color = c.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = code?.formatted ?: stringResource(R.string.fill_totp_invalid),
                        fontSize = if (code != null) 22.sp else 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (code != null) c.monoFamily else null,
                        letterSpacing = if (code != null) 1.5.sp else 0.sp,
                        color = if (code == null) {
                            c.textTertiary
                        } else if (urgent) {
                            c.danger
                        } else {
                            c.textPrimary
                        }
                    )
                    if (code != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.fill_totp_remaining, remaining), fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium, fontFamily = c.monoFamily,
                            color = if (urgent) c.danger else c.textTertiary
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.fill_action_fill), fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, color = c.accent
            )
        }
    }
}

@Composable
private fun AutofillPickEmpty(title: String, desc: String) {
    val c = BkTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(top = 56.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(58.dp).clip(CircleShape).background(c.surfaceMuted),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Search, contentDescription = null,
                tint = c.textTertiary, modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold,
            color = c.textPrimary, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(5.dp))
        Text(
            desc, fontSize = 13.sp, color = c.textSecondary,
            textAlign = TextAlign.Center, lineHeight = 19.sp
        )
    }
}
