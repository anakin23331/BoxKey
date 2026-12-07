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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.data.ThemeMode
import com.boxkey.vault.data.UiStyle
import com.boxkey.vault.ui.lock.LockScreen
import com.boxkey.vault.ui.lock.LockViewModel
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BoxKeyTheme
import com.boxkey.vault.util.LocaleHelper
import com.boxkey.vault.vault.VaultState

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

    /** 与主界面共用同一套界面语言：认证页也必须跟随用户显式选择。 */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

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
            val uiStyle by app.container.settings.uiStyle.collectAsState()
            val marathonTheme by app.container.settings.marathonTheme.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val effectiveDark = if (uiStyle == UiStyle.MARATHON) marathonTheme.isDark else darkTheme
            SideEffect {
                // 兜底重申：本页任何时刻都不允许截屏，主题切换 / 重建也不解除。
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !effectiveDark
                    isAppearanceLightNavigationBars = !effectiveDark
                }
            }
            BoxKeyTheme(
                darkTheme = darkTheme,
                uiStyle = uiStyle,
                marathonTheme = marathonTheme
            ) {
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
