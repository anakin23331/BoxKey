package com.boxkey.vault.quickfill

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.autofill.AutofillMatcher
import com.boxkey.vault.data.ThemeMode
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ui.theme.BoxKeyTheme
import com.boxkey.vault.util.LocaleHelper
import com.boxkey.vault.vault.VaultState

/**
 * 下拉状态栏「密盒速填」的半透明浮层检索页。
 *
 * 解决的场景：国产 App 普遍屏蔽系统自动填充，用户只能「切到密盒 → 找到账号 → 复制 → 切回去粘贴」。
 * 本页把这段链路压缩成「状态栏点一下 → 选条目 → 回原 App 粘贴」，且**全程不遮断原页面上下文**。
 *
 * 三条必须守住的安全线：
 * 1. **绝不绕过锁屏**：状态直接订阅 [com.boxkey.vault.vault.VaultManager.state]，锁定态只渲染
 *    紧凑的解锁面板（指纹 / 主密码），任何检索能力都只在 `Unlocked` 分支存在；
 * 2. **明文不过通知**：接力复制只把一次性随机 token 交给通知，密码 / 2FA 密钥留在进程内存的
 *    [RelayCopyStore] 里，见 [RelayCopyNotification] 的零明文约定；
 * 3. **防截屏 + 防点击劫持**：默认 `FLAG_SECURE`（随后按设置里的「允许截图」同步），并开启
 *    `filterTouchesWhenObscured`，避免悬浮窗覆盖层诱导点击。
 *
 * 为什么是 [FragmentActivity]：生物识别解锁复用 [com.boxkey.vault.ui.lock.LockViewModel]，而 `BiometricPrompt` 的构造器
 * 强依赖 `FragmentActivity`；这同时保证指纹 / 主密码的错误提示、渐进节流与失败计数与锁屏页完全一致。
 */
class QuickFillActivity : FragmentActivity() {

    /** 快捷浮层同样跟随界面语言：解锁面板与检索结果都用当前 Locale 渲染。 */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    /**
     * 通知权限弹窗期间持有的后台重锁豁免。
     *
     * 权限弹窗属于系统外部界面，停留时间不可控；不豁免的话「去开启」回来可能已经落锁。
     * 必须与 [releasePermissionExemption] 严格成对，否则计数泄漏会导致后台重锁整体失效。
     */
    private var permissionExemptionHeld = false

    /** 通知能力（权限 + 系统总开关）：随 `onResume` 与授权回调刷新，驱动提示条与降级路径。 */
    private var canPostNotifications by mutableStateOf(false)

    /** 幂等释放豁免：只在确实持有过的时候减一次计数。 */
    private fun releasePermissionExemption() {
        if (!permissionExemptionHeld) return
        permissionExemptionHeld = false
        (application as BoxKeyApp).container.endRelockExemption()
    }

    /**
     * 按需申请 `POST_NOTIFICATIONS`（Android 13+）。
     *
     * 只由提示条上的「去开启」触发，不在进页面时打扰用户：没有通知权限时还有行内接力条兜底。
     */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (granted || permissionExemptionHeld) return
        permissionExemptionHeld = true
        (application as BoxKeyApp).container.beginRelockExemption()
        try {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQ_POST_NOTIFICATIONS
            )
        } catch (_: Exception) {
            // 弹窗都没起来就不会有回调：必须就地释放，否则豁免永远挂住。
            releasePermissionExemption()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 首帧之前就锁死截屏 / 录屏：本页会呈现 2FA 动态码与账号资料。
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // 防 Tapjacking：被悬浮窗 / 遮罩窗口覆盖时丢弃触摸。
        window.decorView.filterTouchesWhenObscured = true
        canPostNotifications = RelayCopyNotification.hasPermission(this)

        val app = application as BoxKeyApp
        val manager = app.container.vaultManager

        setContent {
            val themeMode by app.container.settings.themeMode.collectAsState()
            val allowScreenshot by app.container.settings.allowScreenshot.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            SideEffect {
                // 与主界面同一开关：默认禁用截屏，只有用户显式允许时才解除。
                if (allowScreenshot) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }

            val state by manager.state.collectAsState()

            // 冷启动进程场景：Application 的 initialize() 可能尚未完成，这里补一次（幂等）。
            LaunchedEffect(Unit) {
                if (manager.state.value == VaultState.Loading) manager.initialize()
            }
            // 返回键 / 手势返回：立刻回到原 App。
            BackHandler { finish() }

            Box(Modifier.fillMaxSize()) {
                // 半透明遮罩：点击空白处直接关闭，用户立刻回到原来的国产 App。
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(SCRIM_COLOR)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { finish() }
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(sheetSize(state))
                        .clip(RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER))
                        // 吞掉卡片内部的空白点击，避免穿透到下方「点击遮罩关闭」。
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    // 只在浮层区域内套主题：BoxKeyTheme 会铺满它拿到的约束，套在全屏上会
                    // 把半透明窗口刷成不透明底，原 App 就看不见了。
                    BoxKeyTheme(darkTheme = darkTheme) {
                        QuickFillSheet(
                            state = state,
                            activity = this@QuickFillActivity,
                            canPostNotifications = canPostNotifications,
                            onRequestNotification = ::requestNotificationPermission,
                            onFinish = ::finish
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 从系统权限弹窗 / 设置页回来时刷新一次，提示条与降级路径据此即时收敛。
        canPostNotifications = RelayCopyNotification.hasPermission(this)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_POST_NOTIFICATIONS) return
        releasePermissionExemption()
        canPostNotifications = RelayCopyNotification.hasPermission(this)
    }

    /**
     * 进程级前台计数 +1：本页是独立任务栈里的 Activity，不登记就会被误判成「一直在后台」，
     * 既不会到点重锁，解锁态也会在用户离开后无限期残留。
     */
    override fun onStart() {
        super.onStart()
        (application as BoxKeyApp).container.onActivityStarted()
    }

    /** 进程级前台计数 -1：归零且仍解锁时才开始后台重锁计时。 */
    override fun onStop() {
        super.onStop()
        (application as BoxKeyApp).container.onActivityStopped()
    }

    override fun onDestroy() {
        releasePermissionExemption()
        super.onDestroy()
    }

    private companion object {
        /** 16 位安全 requestCode：避开 FragmentActivity 的 requestCode 高位校验。 */
        const val REQ_POST_NOTIFICATIONS = 0x6201
    }
}

/**
 * 找出与该账号关联的**首条**活跃 2FA。
 *
 * 两段式，与详情页 `matchLinkedTotps` 同源：
 * 1. 复用 [AutofillMatcher.matchTotps]（按网址域名 / `androidapp://` 包名匹配，防跨站猜测）；
 * 2. 账号只填了标题（如「GitHub」）没填网址时，兜底用 `issuer` 与标题做忽略大小写的双向包含。
 */
internal fun matchLinkedTotp(entry: AccountEntry, totps: List<TotpEntry>): TotpEntry? {
    if (totps.isEmpty()) return null

    val rawUrl = entry.websiteUrl?.trim().orEmpty()
    val isAndroidApp = rawUrl.startsWith("androidapp://", ignoreCase = true)
    val pkg = if (isAndroidApp) {
        rawUrl.substringAfter("://").trim().takeIf { it.isNotEmpty() }
    } else {
        null
    }
    val domain = if (isAndroidApp) null else AutofillMatcher.extractHost(rawUrl)

    val matched = AutofillMatcher.matchTotps(
        entries = totps,
        webDomain = domain,
        webScheme = if (domain != null) "https" else null,
        appPackage = pkg,
        appLabel = entry.title
    ).firstOrNull { it.deletedAt == null }
    if (matched != null) return matched

    val title = entry.title.trim()
    if (title.isEmpty()) return null
    return totps.firstOrNull { candidate ->
        val issuer = candidate.issuer.trim()
        candidate.deletedAt == null && issuer.isNotEmpty() && (
            issuer.equals(title, ignoreCase = true) ||
                (issuer.length >= 2 && title.contains(issuer, ignoreCase = true)) ||
                (title.length >= 2 && issuer.contains(title, ignoreCase = true))
            )
    }
}

/**
 * 起一条通知栏接力会话：明文只进 [RelayCopyStore] 的进程内存，通知里只有一次性 token。
 *
 * 返回 `null` 表示进程容器不可用（理论上不会发生），调用方据此走行内接力降级。
 */
internal fun startRelaySession(
    context: Context,
    entry: AccountEntry,
    totp: TotpEntry?
): RelaySession? {
    val app = context.applicationContext as? BoxKeyApp ?: return null
    return app.container.relayCopyStore.start(
        accountId = entry.id,
        title = entry.title,
        username = entry.username,
        password = entry.password,
        totpId = totp?.id,
        totpIssuer = totp?.issuer,
        totpSecret = totp?.secret,
        totpAlgorithm = totp?.algorithm ?: "SHA1",
        totpDigits = totp?.digits ?: 6,
        totpPeriod = totp?.period ?: 30
    )
}
