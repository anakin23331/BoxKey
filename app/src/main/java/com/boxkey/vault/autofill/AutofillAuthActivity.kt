package com.boxkey.vault.autofill

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.CustomFieldInput
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.ThemeMode
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSearchField
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupSelector
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.lock.LockScreen
import com.boxkey.vault.ui.lock.LockViewModel
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BoxKeyTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import com.boxkey.vault.vault.VaultState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 保存页「平台名称不能为空」的行内校验文案（只做等值判断，不额外引入 UiState）。 */
private const val SAVE_ERR_TITLE = "请填写平台名称"

/**
 * 自动填充认证 / 选择 / 保存页（v0.14.0）。
 *
 * 为什么必须是 [FragmentActivity]：`BiometricPrompt` 的构造器强依赖它；锁屏态直接复用
 * [LockScreen]，因此指纹 / 主密码认证、渐进节流、Keystore 失效提示全部由既有实现承担，
 * 本页只负责「认证通过后要填什么」。
 *
 * 三种入口（由 `AutofillContract.EXTRA_MODE` 决定）：
 * 1. 未解锁：`VaultState.Locked` → 原样渲染 [LockScreen]；解锁成功后状态机自动切到选择页。
 * 2. `MODE_PICK`：推荐匹配 + 实时搜索，点击账号 / 2FA 立即构造 `Dataset` 回填并结束。
 * 3. `MODE_SAVE`：新站点登录后的保存确认，支持「更新已有密码」与「保存为新账号」。
 *
 * 安全基线（本页比主界面更严格，设置里的「允许截图」在这里**刻意不生效**）：
 * - 始终 `FLAG_SECURE`：认证 / 选账号 / 保存页会直接呈现密码与 2FA 动态码，
 *   恶意 App 的录屏 / 截屏是最直接的窃密通道；
 * - `isFilterTouchesWhenObscured`：被悬浮窗等其它窗口覆盖时不接收触摸，防点击劫持；
 * - 站点来源以胶囊 + 风险横幅明示（明文 HTTP / App 内嵌 WebView / 伪装应用名），
 *   避免用户在错误的来源上完成填充；「看起来是浏览器」的包名还要过
 *   [BrowserSignatureVerifier] 的运行时真伪核验（是否安装 / 是否系统应用 / 是否能浏览 https），
 *   核验失败一律降级为「应用内嵌网页」；
 * - 保存页只允许与来源**严格匹配**（`matchAccountsForAutoFill`：≥85 精确域名或 100 分原生
 *   包名绑定）的条目作为「更新已有密码」目标，伪装成「GitHub」的假 App 无法诱导用户覆盖真实密码；
 * - 保存草稿只经进程内一次性 [PendingSaveStore] 令牌交接，明文绝不进入 Intent extras，
 *   没有有效令牌时直接展示「已过期」，绝不回退读明文 extras。
 */
class AutofillAuthActivity : FragmentActivity() {

    private var mode: String = AutofillContract.MODE_PICK
    private var usernameId: AutofillId? = null
    private var passwordId: AutofillId? = null
    private var otpId: AutofillId? = null
    private var otpMode: Boolean = false
    private var webDomain: String? = null
    private var webScheme: String? = null
    private var appPackage: String? = null
    private var appLabel: String? = null
    private var saveUsername: String = ""
    private var savePassword: String = ""

    /**
     * [AutofillContract.MODE_SAVE] 的草稿是否已不可用（过期 / 已消费 / 重建丢失）。
     *
     * 为 `true` 时不再渲染保存表单，而是给出一个温和的「请返回应用重新操作」页面：
     * 让用户重新在表单里提交一次，远好过展示一个密码为空的半残表单。
     */
    private var saveDraftExpired: Boolean = false

    /** 左上角关闭 / 系统返回：显式回传取消，避免系统把「用户主动放弃」当成异常中断。 */
    private fun cancelAndFinish() {
        setResult(RESULT_CANCELED)
        finish()
    }

    /** 选择完成：把 `Dataset` 交给系统立即回填。 */
    private fun deliverDataset(dataset: Dataset) {
        setResult(
            RESULT_OK,
            Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset)
        )
        finish()
    }

    private fun saveFinished() {
        setResult(RESULT_OK)
        finish()
    }

    private fun readExtras(savedInstanceState: Bundle?) {
        val i = intent
        val container = (application as BoxKeyApp).container
        mode = i.getStringExtra(AutofillContract.EXTRA_MODE) ?: AutofillContract.MODE_PICK
        usernameId = i.getAutofillIdExtra(AutofillContract.EXTRA_USERNAME_ID)
        passwordId = i.getAutofillIdExtra(AutofillContract.EXTRA_PASSWORD_ID)
        otpId = i.getAutofillIdExtra(AutofillContract.EXTRA_OTP_ID)
        // 主路径是 Boolean；同时兼容旧字符串标记，用 getStringExtra 避免已弃用的 Bundle.get。
        val otpFlag = i.getBooleanExtra(AutofillContract.EXTRA_OTP_MODE, false)
        val otpMarker = i.getStringExtra(AutofillContract.EXTRA_OTP_MODE)
        otpMode = otpFlag ||
            (!otpMarker.isNullOrBlank() && !otpMarker.equals("false", ignoreCase = true))
        webDomain = i.getStringExtra(AutofillContract.EXTRA_WEB_DOMAIN)
        webScheme = i.getStringExtra(AutofillContract.EXTRA_WEB_SCHEME)
        appPackage = i.getStringExtra(AutofillContract.EXTRA_APP_PACKAGE)
        appLabel = i.getStringExtra(AutofillContract.EXTRA_APP_LABEL)

        if (mode == AutofillContract.MODE_SAVE) {
            // 一次性令牌优先：明文密码只在进程内存里由 PendingSaveStore 交接。
            // 只在「首次创建」时消费 —— 配置变更（旋转 / 深浅色切换）会重建本页，
            // 此时令牌早已被取走，再 consume 必然拿到 null，会把用户正要确认的草稿
            // 误判成过期。重建后的正确结果本来就是「草稿已无法恢复」，见下方分支。
            val token = if (savedInstanceState == null) {
                i.getStringExtra(AutofillContract.EXTRA_SAVE_TOKEN)
            } else {
                null
            }
            if (!token.isNullOrBlank()) {
                val draft = container.pendingSaveStore.consume(token)
                if (draft != null) {
                    // 原子取出成功：token 同时被销毁，后续任何 consume 都拿不到明文。
                    saveUsername = draft.username
                    savePassword = draft.password
                    webDomain = draft.webDomain
                    webScheme = draft.webScheme
                    appPackage = draft.appPackage
                    appLabel = draft.appLabel
                    saveDraftExpired = false
                } else {
                    // 已过期 / 已消费 / 金库重锁时已被 clearAll 清空。
                    saveDraftExpired = true
                    saveUsername = ""
                    savePassword = ""
                }
            } else {
                // 没有一次性 token（页面重建 / 旧版链路 / extras 被剥离）：直接判定草稿失效。
                //
                // 明文 extras 的「兼容回退」已在波次 S1C 彻底删除：那条路径会让明文密码
                // 在 system_server 的 Intent 里长期滞留，而且任何能构造这个 PendingIntent
                // 的组件都可能塞进一份假草稿，诱导用户把它存成自己的账号密码。
                saveDraftExpired = true
                saveUsername = ""
                savePassword = ""
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 首帧之前就锁死截屏 / 录屏：本页会呈现明文密码与 2FA 动态码，且**不受**
        // 设置里的「允许截图」影响 —— 那只是主界面的便利开关，不能成为窃密入口。
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // 防 Tapjacking：被悬浮窗 / 遮罩窗口覆盖时丢弃触摸，避免用户在看不见真实
        // 界面的情况下被诱导点中「填充」。
        window.decorView.filterTouchesWhenObscured = true
        readExtras(savedInstanceState)

        val app = application as BoxKeyApp
        val manager = app.container.vaultManager

        setContent {
            val themeMode by app.container.settings.themeMode.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            SideEffect {
                // 兜底重申：本页任何时刻都不允许截屏，主题切换 / 重建也不解除。
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
            BoxKeyTheme(darkTheme = darkTheme) {
                val state by manager.state.collectAsState()
                val lockVm: LockViewModel = viewModel()

                // 冷启动进程场景：Application 的 initialize() 可能尚未完成（甚至尚未开始），
                // 这里只补一次；mutex 串行化保证与 Application 侧并发调用也幂等。
                LaunchedEffect(Unit) {
                    if (manager.state.value == VaultState.Loading) manager.initialize()
                }

                BackHandler { cancelAndFinish() }

                AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                    },
                    contentKey = { it::class },
                    label = "autofillAuthState"
                ) { s ->
                    when (s) {
                        VaultState.Loading -> Box(
                            Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = BkTheme.colors.accent)
                        }

                        VaultState.NeedsSetup -> NeedsSetupContent(onCancel = ::cancelAndFinish)

                        is VaultState.Locked -> LockScreen(
                            vm = lockVm,
                            locked = s,
                            activity = this@AutofillAuthActivity
                        )

                        is VaultState.Unlocked -> {
                            if (mode == AutofillContract.MODE_SAVE) {
                                if (saveDraftExpired) {
                                    // 一次性令牌过期 / 已消费 / 重建丢失：不展示半残表单，
                                    // 让用户回原应用重新提交一次，避免把空密码存进金库。
                                    SaveExpiredContent(onClose = ::cancelAndFinish)
                                } else {
                                    AutofillSaveContent(
                                        vault = s.vault,
                                        webDomain = webDomain,
                                        webScheme = webScheme,
                                        appPackage = appPackage,
                                        appLabel = appLabel,
                                        saveUsername = saveUsername,
                                        savePassword = savePassword,
                                        onCancel = { cancelAndFinish() },
                                        onSaved = { saveFinished() }
                                    )
                                }
                            } else {
                                AutofillPickContent(
                                    vault = s.vault,
                                    otpMode = otpMode,
                                    usernameId = usernameId,
                                    passwordId = passwordId,
                                    otpId = otpId,
                                    webDomain = webDomain,
                                    webScheme = webScheme,
                                    appPackage = appPackage,
                                    appLabel = appLabel,
                                    onCancel = { cancelAndFinish() },
                                    onFilled = { dataset -> deliverDataset(dataset) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * 进程级前台计数 +1（`AppContainer.onActivityStarted()`）。
     *
     * 这一步是「自动填充解锁后永不重锁」漏洞的封堵点：自动填充认证页是独立任务栈里的
     * Activity，若不参与前台计数，进程会被误判为「一直在后台」——
     * 既不会到点重锁，解锁态也会在用户离开后无限期残留。
     */
    override fun onStart() {
        super.onStart()
        (application as BoxKeyApp).container.onActivityStarted()
    }

    /** 进程级前台计数 -1（`AppContainer.onActivityStopped()`），归零时开始后台重锁计时。 */
    override fun onStop() {
        super.onStop()
        (application as BoxKeyApp).container.onActivityStopped()
    }

    /** 明文密码只应随本页存活：销毁即抹掉，避免静态泄漏或内存转储拖出旧值。 */
    override fun onDestroy() {
        savePassword = ""
        super.onDestroy()
    }
}

/* ============================== 空态 ============================== */

/** 金库尚未初始化：自动填充不能凭空工作，给出一个明确、可退出的引导。 */
@Composable
private fun NeedsSetupContent(onCancel: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        BkEmpty(
            icon = Icons.Filled.Lock,
            title = "金库尚未初始化",
            desc = "请先打开密盒完成金库初始化",
            action = {
                Box(Modifier.width(180.dp)) {
                    BkPrimaryButton(text = "关闭", onClick = onCancel)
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
private fun SaveExpiredContent(onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        BkEmpty(
            icon = Icons.Filled.Warning,
            title = "保存请求已过期",
            desc = "保存请求已过期或已处理，请返回应用重新操作",
            action = {
                Box(Modifier.width(180.dp)) {
                    BkPrimaryButton(text = "关闭", onClick = onClose)
                }
            }
        )
    }
}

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

    // 防 WebDomain 伪造 / 明文 HTTP / 恶意 App 伪装的唯一判据，统一来自匹配引擎；
    // 浏览器包名还必须在**运行时**通过真伪核验：未安装 / 侧载的 OEM 包名（如小米机上的
    // `com.vivo.browser`）一律降级为「应用内嵌网页」，自动挂风险横幅并隐藏「顺便关联」。
    val originTrust = remember(webDomain, webScheme, appPackage, extraBrowsers, app) {
        AutofillMatcher.assessOriginTrust(webDomain, webScheme, appPackage, extraBrowsers)
            .verifiedFor(app, appPackage, extraBrowsers)
    }

    if (otpMode) {
        AutofillTotpPick(
            vault = vault,
            otpId = otpId,
            originTrust = originTrust,
            webDomain = webDomain,
            webScheme = webScheme,
            appPackage = appPackage,
            appLabel = appLabel,
            extraBrowsers = extraBrowsers,
            onCancel = onCancel,
            onFilled = onFilled
        )
    } else {
        AutofillAccountPick(
            vault = vault,
            usernameId = usernameId,
            passwordId = passwordId,
            originTrust = originTrust,
            webDomain = webDomain,
            webScheme = webScheme,
            appPackage = appPackage,
            appLabel = appLabel,
            extraBrowsers = extraBrowsers,
            onCancel = onCancel,
            onFilled = onFilled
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
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭",
                            tint = c.textPrimary
                        )
                    }
                },
                title = {
                    Text(
                        text = title,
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
        ) {
            AutofillSourceBar(
                originTrust = originTrust,
                webDomain = webDomain,
                appPackage = appPackage,
                appLabel = appLabel
            )
            // 正常 HTTPS 浏览器场景零噪音：只有明文 HTTP / App 内嵌页才出横幅。
            if (originTrust.isRiskyOrigin()) {
                AutofillOriginRiskBanner(
                    originTrust = originTrust,
                    webDomain = webDomain,
                    appPackage = appPackage,
                    appLabel = appLabel
                )
                Spacer(Modifier.height(8.dp))
            }
            Box(Modifier.padding(horizontal = 16.dp)) {
                BkSearchField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = searchPlaceholder
                )
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 10.dp,
                    bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = listContent
            )
        }
    }
}

/** 需要红色 / 琥珀色风险提示的来源（其余场景保持零噪音）。 */
private fun AutofillMatcher.OriginTrust.isRiskyOrigin(): Boolean =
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
 * 与服务端（`BoxKeyAutofillService.assessVerifiedOriginTrust`）用的是同一判据，
 * 避免两处对同一来源给出不一致的结论。
 */
private fun AutofillMatcher.OriginTrust.verifiedFor(
    context: Context,
    appPackage: String?,
    extraBrowsers: Set<String>
): AutofillMatcher.OriginTrust {
    val isBrowserTrust = this == AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS ||
        this == AutofillMatcher.OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP
    if (!isBrowserTrust) return this

    return if (BrowserSignatureVerifier.isVerifiedBrowser(context, appPackage, extraBrowsers)) {
        this
    } else {
        AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP
    }
}

/**
 * 是否允许「严格匹配」——即把同名条目当成**可覆盖**的既有账号。
 *
 * 白名单与免确认直出完全一致：可信浏览器 HTTPS / 本机内网 HTTP / 原生 App。
 * 公网明文 HTTP、内嵌 WebView（含浏览器签名核验失败被降级的）与非法协议一律拒绝。
 */
private fun AutofillMatcher.OriginTrust.allowsStrictAutoMatch(): Boolean =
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
private fun AutofillSourceBar(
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

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("来源", fontSize = 11.5.sp, color = c.textTertiary)
            Spacer(Modifier.width(8.dp))
            BkPill(
                text = pillText,
                style = pillStyle,
                withDot = false,
                modifier = Modifier.widthIn(max = 260.dp)
            )
        }
        if (realPackage != null) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = realPackage,
                fontSize = 10.5.sp,
                fontFamily = c.monoFamily,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
private fun AutofillOriginRiskBanner(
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
        "不安全的 HTTP 连接"
    } else {
        "应用内嵌网页 · 请核实来源"
    }
    val desc = if (insecureHttp) {
        "当前网页未启用 HTTPS 加密，密码在传输中可能被窃取，请确认安全后再填充。"
    } else {
        val safeLabel = appLabel?.trim()?.takeIf { it.isNotEmpty() } ?: "未知应用"
        val safePkg = appPackage?.trim()?.takeIf { it.isNotEmpty() } ?: "未知包名"
        val safeDomain = webDomain?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
        "该页面由「$safeLabel」（$safePkg）打开而非系统浏览器，" +
            "声称站点 $safeDomain，仅在信任该应用时填充。"
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(0.8.dp, tint.copy(alpha = 0.38f), RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp)
        )
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = tint
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = desc,
                fontSize = 12.sp,
                color = tint.copy(alpha = 0.88f),
                lineHeight = 17.sp
            )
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
            entries,
            webDomain,
            webScheme,
            appPackage,
            appLabel,
            extraBrowsers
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
                e.title.contains(q, ignoreCase = true) ||
                    e.username.contains(q, ignoreCase = true) ||
                    e.email?.contains(q, ignoreCase = true) == true ||
                    e.websiteUrl?.contains(q, ignoreCase = true) == true ||
                    e.notes?.contains(q, ignoreCase = true) == true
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
            context = context,
            title = entry.title,
            username = entry.username,
            password = entry.password,
            usernameId = usernameId,
            passwordId = passwordId
        )
        if (dataset == null) {
            scope.launch { snackbar.showSnackbar("该条目没有可填充的用户名或密码") }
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
                            entry = full.entry,
                            webDomain = webDomain,
                            webScheme = webScheme,
                            appPackage = appPackage,
                            extraBrowsers = extraBrowsers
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
        title = "选择要填充的账号",
        originTrust = originTrust,
        webDomain = webDomain,
        appPackage = appPackage,
        appLabel = appLabel,
        searchPlaceholder = "搜索平台、用户名、邮箱或网址",
        query = query,
        onQueryChange = { query = it },
        onCancel = onCancel,
        snackbar = snackbar
    ) {
        // 置顶一行「顺便关联」：来源不可安全绑定时 bindTargetDisplay 为 null，整块不渲染。
        val bindTarget = bindTargetDisplay
        if (bindTarget != null && entries.isNotEmpty()) {
            item(key = "bind-toggle") {
                AutofillBindToggle(
                    checked = rememberBinding,
                    target = bindTarget,
                    onCheckedChange = { rememberBinding = it }
                )
            }
        }
        if (searching) {
            if (filtered.isNotEmpty()) {
                item(key = "search-header") {
                    BkSectionLabel("搜索结果（${filtered.size}）")
                }
                items(items = filtered, key = { "q-${it.id}" }) { entry ->
                    AutofillAccountCard(
                        entry = entry,
                        highlight = false,
                        onFill = { fill(entry) }
                    )
                }
            }
        } else {
            if (recommended.isNotEmpty()) {
                item(key = "rec-header") {
                    // 来源可疑时先把「请核对来源」写在标题里，把二次确认前置到点击之前。
                    BkSectionLabel(
                        if (originTrust.isRiskyOrigin()) {
                            "可能匹配（请先核对上方来源）"
                        } else {
                            "推荐匹配"
                        }
                    )
                }
                items(items = recommended, key = { "rec-${it.id}" }) { entry ->
                    AutofillAccountCard(
                        entry = entry,
                        highlight = true,
                        onFill = { fill(entry) }
                    )
                }
            }
            if (others.isNotEmpty()) {
                item(key = "all-header") {
                    BkSectionLabel("全部账号")
                }
                items(items = others, key = { "all-${it.id}" }) { entry ->
                    AutofillAccountCard(
                        entry = entry,
                        highlight = false,
                        onFill = { fill(entry) }
                    )
                }
            }
        }
        if (showEmpty) {
            item(key = "empty") {
                AutofillPickEmpty(
                    title = if (searching) "没有找到匹配的账号" else "还没有可填充的账号",
                    desc = if (searching) {
                        "换个关键词试试，或清空搜索查看全部账号。"
                    } else {
                        "先打开密盒添加一个账号，之后就能在这里一键填充。"
                    }
                )
            }
        }
    }
}

/**
 * 「填充时顺便关联此来源」轻量开关。
 *
 * 只在来源**安全可绑定**时由 [AutofillAccountPick] 渲染（见 `bindTargetDisplay`）：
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
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.99f, haptic = true) {
                onCheckedChange(!checked)
            }
    ) {
        Row(
            Modifier.padding(start = 13.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "填充时顺便关联此来源",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "将 $target 关联到选中账号，下次可免确认直接填充",
                    fontSize = 11.5.sp,
                    color = c.textSecondary,
                    lineHeight = 16.sp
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
            totps,
            webDomain,
            webScheme,
            appPackage,
            appLabel,
            extraBrowsers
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
                e.issuer.contains(q, ignoreCase = true) ||
                    e.account.contains(q, ignoreCase = true) ||
                    e.notes?.contains(q, ignoreCase = true) == true
            }
        }
    }

    fun fill(entry: TotpEntry) {
        val targetId = otpId
        if (targetId == null) {
            scope.launch { snackbar.showSnackbar("当前表单没有可填充的验证码字段") }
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
            scope.launch { snackbar.showSnackbar("该 2FA 密钥无效，无法生成验证码") }
            return
        }
        val dataset = AutofillContract.buildOtpDataset(
            context = context,
            title = entry.issuer.ifBlank { "2FA" },
            subtitle = entry.account,
            code = code.code,
            otpId = targetId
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
        title = "选择 2FA 验证码",
        originTrust = originTrust,
        webDomain = webDomain,
        appPackage = appPackage,
        appLabel = appLabel,
        searchPlaceholder = "搜索服务商、账号或备注",
        query = query,
        onQueryChange = { query = it },
        onCancel = onCancel,
        snackbar = snackbar
    ) {
        if (searching) {
            if (filtered.isNotEmpty()) {
                item(key = "search-header") {
                    BkSectionLabel("搜索结果（${filtered.size}）")
                }
                items(items = filtered, key = { "q-${it.id}" }) { entry ->
                    AutofillTotpCard(
                        entry = entry,
                        nowMs = nowMs,
                        highlight = false,
                        onFill = { fill(entry) }
                    )
                }
            }
        } else {
            if (recommended.isNotEmpty()) {
                item(key = "rec-header") {
                    BkSectionLabel("推荐匹配")
                }
                items(items = recommended, key = { "rec-${it.id}" }) { entry ->
                    AutofillTotpCard(
                        entry = entry,
                        nowMs = nowMs,
                        highlight = true,
                        onFill = { fill(entry) }
                    )
                }
            }
            if (others.isNotEmpty()) {
                item(key = "all-header") {
                    BkSectionLabel("全部 2FA")
                }
                items(items = others, key = { "all-${it.id}" }) { entry ->
                    AutofillTotpCard(
                        entry = entry,
                        nowMs = nowMs,
                        highlight = false,
                        onFill = { fill(entry) }
                    )
                }
            }
        }
        if (showEmpty) {
            item(key = "empty") {
                AutofillPickEmpty(
                    title = if (searching) "没有找到匹配的 2FA" else "还没有可填充的 2FA",
                    desc = if (searching) {
                        "换个服务商或账号关键词试试。"
                    } else {
                        "先打开密盒添加一个 2FA 条目，之后就能在这里一键填充。"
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
    ).joinToString(" · ").ifBlank { "未填写用户名" }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(
            width = if (highlight) 0.9.dp else 0.5.dp,
            color = if (highlight) c.accent.copy(alpha = 0.42f) else c.border
        ),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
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
            Text(
                text = "填充",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.accent,
                maxLines = 1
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
        ?: "未填写账号"

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(
            width = if (highlight) 0.9.dp else 0.5.dp,
            color = if (highlight) c.accent.copy(alpha = 0.42f) else c.border
        ),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.985f, haptic = true, onClick = onFill)
    ) {
        Row(
            Modifier.padding(start = 13.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BkAvatar(
                name = entry.issuer.ifBlank { "2FA" },
                size = 42.dp,
                pinned = entry.pinned
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.issuer.ifBlank { "未命名 2FA" },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = code?.formatted ?: "密钥无效",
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
                            text = "${remaining}s",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = c.monoFamily,
                            color = if (urgent) c.danger else c.textTertiary
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "填充",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AutofillPickEmpty(title: String, desc: String) {
    val c = BkTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 56.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(c.surfaceMuted),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = desc,
            fontSize = 13.sp,
            color = c.textSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 19.sp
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

    // 保存页比选择页更需要「真伪」：这里一旦把来源认成可信浏览器，用户就能一键覆盖
    // 该域名下的真实密码。因此浏览器签名核验失败同样降级为「应用内嵌网页」。
    val originTrust = remember(webDomain, webScheme, appPackage, extraBrowsers, app) {
        AutofillMatcher.assessOriginTrust(webDomain, webScheme, appPackage, extraBrowsers)
            .verifiedFor(app, appPackage, extraBrowsers)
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
    var error by remember { mutableStateOf<String?>(null) }

    // 已有条目的分组只在用户尚未手动选组时作为新建表单的默认值。
    LaunchedEffect(existingCandidate?.id) {
        val candidate = existingCandidate
        if (candidate != null && !groupTouched) groupId = candidate.groupId
    }

    fun submit() {
        if (busy) return
        val target = if (updateMode) existingCandidate else null
        if (target == null && title.isBlank()) {
            error = SAVE_ERR_TITLE
            return
        }
        if (target != null && password.isBlank()) {
            error = "新密码不能为空"
            return
        }
        error = null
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
                error = "保存失败：${it.localizedMessage ?: "请稍后重试"}"
            }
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
                            contentDescription = "关闭",
                            tint = c.textPrimary
                        )
                    }
                },
                title = {
                    Text(
                        text = "保存到密盒",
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
                            error = null
                        }
                    )
                    if (updateMode) {
                        Text(
                            text = "将更新「${existingCandidate.title}」的密码，保留原有标签与自定义字段",
                            fontSize = 12.5.sp,
                            color = c.textSecondary,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }

                if (updateMode && existingCandidate != null) {
                    AutofillExistingTargetCard(existingCandidate)

                    BkSectionLabel("新的密码")
                    BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                        AutofillSecretField(
                            value = password,
                            onValueChange = {
                                password = it
                                if (error == "新密码不能为空") error = null
                            },
                            label = "新密码"
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel("分组")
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
                        BkSectionLabel("登录信息")
                        BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = title,
                                    onValueChange = {
                                        title = it
                                        if (error == SAVE_ERR_TITLE) error = null
                                    },
                                    label = { Text("平台名称 *") },
                                    isError = error == SAVE_ERR_TITLE,
                                    supportingText = if (error == SAVE_ERR_TITLE) ({ Text("请填写名称") }) else null,
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("用户名") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                AutofillSecretField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = "密码"
                                )
                                OutlinedTextField(
                                    value = websiteUrl,
                                    onValueChange = { websiteUrl = it },
                                    label = { Text("网址 / 来源") },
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

                error?.let { message ->
                    Text(
                        text = message,
                        fontSize = 12.5.sp,
                        color = c.danger,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                BkPrimaryButton(
                    text = if (updateMode && existingCandidate != null) "更新密码" else "保存到密盒",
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
            text = "更新已有密码",
            selected = updateMode,
            modifier = Modifier.weight(1f)
        ) { onSelect(true) }
        SaveModeSegment(
            text = "保存为新账号",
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
    ).joinToString(" · ").ifBlank { "未填写用户名" }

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
            BkPill(text = "更新", style = PillStyle.BRAND, withDot = false)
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
                    contentDescription = if (visible) "隐藏密码" else "显示密码",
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
