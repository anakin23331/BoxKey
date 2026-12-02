package com.boxkey.vault.quickfill

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.autofill.AutofillMatcher
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.ThemeMode
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AiConfigWithTags
import com.boxkey.vault.data.db.AiKey
import com.boxkey.vault.data.db.TotpEntry
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkFilterPill
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSearchField
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.lock.LockViewModel
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.BoxKeyTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.util.PinyinSearch
import com.boxkey.vault.vault.VaultSession
import com.boxkey.vault.vault.VaultState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
 * 为什么是 [FragmentActivity]：生物识别解锁复用 [LockViewModel]，而 `BiometricPrompt` 的构造器
 * 强依赖 `FragmentActivity`；这同时保证指纹 / 主密码的错误提示、渐进节流与失败计数与锁屏页完全一致。
 */
class QuickFillActivity : FragmentActivity() {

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

/* ============================== 浮层骨架 ============================== */

/** 浮层最大高度：留出上方一条原 App 的可见区域，明确「我只是一层浮层」。 */
private const val SHEET_MAX_HEIGHT = 0.78f

/** 浮层顶部圆角。 */
private val SHEET_CORNER = 28.dp

/** 遮罩：主题本身已有系统 dim，这一层只做轻微加强，保证浅色页面也能看清浮层边界。 */
private val SCRIM_COLOR = Color(0x33000000)

/** 2FA 倒计时心跳：200ms 一次，既驱动秒数也保证跨周期瞬间自动翻到新码。 */
private const val TICK_MS = 200L

private const val SEARCH_PLACEHOLDER = "搜账号 / 2FA / AI Key，支持拼音首字母如 zfb"

private const val CLIP_USERNAME = "密盒 · 用户名"
private const val CLIP_PASSWORD = "密盒 · 密码"
private const val CLIP_TOTP = "密盒 · 2FA 验证码"
private const val CLIP_API_KEY = "密盒 · API Key"

/** 按状态给出浮层高度：解锁态固定 78%，锁定 / 引导态用紧凑卡片。 */
private fun sheetSize(state: VaultState): Modifier = when (state) {
    VaultState.Loading -> Modifier.height(220.dp)
    VaultState.NeedsSetup -> Modifier.height(268.dp)
    is VaultState.Locked -> Modifier.height(if (state.biometricUsable) 400.dp else 356.dp)
    is VaultState.Unlocked -> Modifier.fillMaxHeight(SHEET_MAX_HEIGHT)
}

/** 检索分类：全部 / 账号 / 2FA / AI Key。 */
private enum class QuickFilter(val label: String) {
    ALL("全部"),
    ACCOUNT("账号"),
    TOTP("2FA"),
    AI("AI Key"),
}

@Composable
private fun QuickFillSheet(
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
private fun QuickFillHandle() {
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
private fun QuickFillHeader(title: String, onClose: () -> Unit) {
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
                contentDescription = "关闭",
                tint = c.textSecondary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/* ============================== 空态 / 加载 ============================== */

@Composable
private fun QuickFillLoading(onFinish: () -> Unit) {
    val c = BkTheme.colors
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        QuickFillHandle()
        QuickFillHeader(title = "密盒速填", onClose = onFinish)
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
                text = "正在打开密盒…",
                fontSize = 13.sp,
                color = c.textSecondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "若长时间停留，请先打开密盒完成初始化",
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
private fun QuickFillNeedsSetup(onFinish: () -> Unit) {
    val c = BkTheme.colors
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        QuickFillHandle()
        QuickFillHeader(title = "密盒速填", onClose = onFinish)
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
                text = "请先打开密盒完成初始化",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "初始化后才能在这里一键复制密码与 2FA 动态码。",
                fontSize = 12.5.sp,
                color = c.textSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(16.dp))
            Box(Modifier.width(168.dp)) {
                BkPrimaryButton(text = "关闭", onClick = onFinish, height = 44.dp)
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
private fun QuickFillUnlock(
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
        QuickFillHeader(title = "密盒速填", onClose = onFinish)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "金库已锁定",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "输入主密码，解锁后即可极速复制",
                fontSize = 12.5.sp,
                color = c.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = password,
                onValueChange = vm::setPassword,
                placeholder = { Text("主密码", color = c.textTertiary) },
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
                text = if (throttle > 0) "请等待 ${throttle}s" else "解锁",
                enabled = throttle == 0 && password.isNotEmpty(),
                busy = busy,
                height = 46.dp,
                onClick = vm::unlockWithPassword
            )
            if (locked.biometricUsable) {
                Spacer(Modifier.height(10.dp))
                BkSecondaryButton(
                    text = "再次验证指纹",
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
private fun QuickFillSearch(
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
            toast("该账号没有填写用户名")
            return
        }
        copyToClipboard(context, CLIP_USERNAME, entry.username, sensitive = true)
        touchAccount(entry)
        toast("已复制用户名")
        if (close) onFinish()
    }

    fun copyPassword(entry: AccountEntry, close: Boolean) {
        if (entry.password.isEmpty()) {
            toast("该账号没有保存密码")
            return
        }
        copyToClipboard(context, CLIP_PASSWORD, entry.password, sensitive = true)
        touchAccount(entry)
        toast("已复制密码")
        if (close) onFinish()
    }

    fun copyTotp(entry: TotpEntry?, close: Boolean) {
        if (entry == null) {
            toast("该账号没有关联 2FA")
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
            toast("该 2FA 密钥无效，无法生成验证码")
            return
        }
        copyToClipboard(context, CLIP_TOTP, code.code, sensitive = true)
        touchTotp(entry)
        toast("已复制 2FA 验证码")
        if (close) onFinish()
    }

    fun copyApiKey(config: AiConfigWithTags, key: AiKey) {
        if (key.apiKey.isBlank()) {
            toast("该 Key 内容为空")
            return
        }
        copyToClipboard(context, CLIP_API_KEY, key.apiKey, sensitive = true)
        touchAi(config)
        toast("已复制 API Key")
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
            toast("该账号没有可复制的内容")
            return
        }
        copyToClipboard(
            context,
            if (hasUsername) CLIP_USERNAME else CLIP_PASSWORD,
            primary,
            sensitive = true
        )

        val totp = linkedTotps[entry.id]
        val session = runCatching { startRelaySession(context, entry, totp) }.getOrNull()
        val available = buildList {
            if (entry.password.isNotEmpty()) add("密码")
            if (totp != null) add("2FA")
        }
        val status = if (available.isEmpty()) {
            "已复制账号 · 点「结束」清除通知"
        } else {
            "已复制${if (hasUsername) "用户名" else "密码"} · 可继续复制${available.joinToString("与")}"
        }
        val shown = session?.let { s ->
            runCatching { RelayCopyNotification.show(context, s, status) }.getOrDefault(false)
        } ?: false

        if (shown) {
            touchAccount(entry)
            toast(
                when {
                    hasUsername && entry.password.isNotEmpty() ->
                        "已复制用户名 · 下拉通知栏点「复制密码」"

                    hasUsername -> "已复制用户名 · 下拉通知栏可继续复制"
                    else -> "已复制密码 · 下拉通知栏可继续复制"
                }
            )
            onFinish()
        } else {
            fallbackAccountId = entry.id
            toast(
                if (hasUsername) {
                    "已复制用户名 · 通知不可用，可就地继续复制"
                } else {
                    "已复制密码 · 通知不可用，可就地继续复制"
                }
            )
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
        QuickFillHeader(title = "密盒速填", onClose = onFinish)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .focusRequester(focusRequester)
        ) {
            BkSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = SEARCH_PLACEHOLDER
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
                    label = item.label,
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
                    item(key = "header-account") { BkSectionLabel("账号 · ${rankedAccounts.size}") }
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
                    item(key = "header-totp") { BkSectionLabel("2FA · ${rankedTotps.size}") }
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
                    item(key = "header-ai") { BkSectionLabel("AI Key · ${rankedAi.size}") }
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
                        title = if (trimmedQuery.isNotEmpty()) "没有找到匹配的条目" else "还没有可速填的内容",
                        desc = if (trimmedQuery.isNotEmpty()) {
                            "换个关键词试试，支持拼音首字母（如 zfb）。"
                        } else {
                            "先在密盒里添加账号、2FA 或 AI Key，之后就能在这里一键复制。"
                        }
                    )
                }
            }
        }
    }
}

/** 通知权限提示条：一句解释 + 一个直接请求的按钮，可一键关掉不挡内容。 */
@Composable
private fun QuickNotifyHint(onEnable: () -> Unit, onDismiss: () -> Unit) {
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
            text = "开启通知权限，选账号后可在通知栏一键接力复制密码与 2FA",
            fontSize = 11.5.sp,
            color = c.accent,
            lineHeight = 16.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "去开启",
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
                contentDescription = "关闭提示",
                tint = c.accent.copy(alpha = 0.7f),
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

/* ============================== 列表行 ============================== */

/** 账号行：头像 + 标题 + 用户名 + 关联 2FA 徽标 + 两枚紧凑快捷动作。 */
@Composable
private fun QuickAccountRow(
    entry: AccountEntry,
    hasTotp: Boolean,
    onOpen: () -> Unit,
    onCopyUsername: () -> Unit,
    onCopyPassword: () -> Unit
) {
    val c = BkTheme.colors
    val subtitle = listOfNotNull(
        entry.username.takeIf { it.isNotBlank() },
        entry.email?.takeIf { it.isNotBlank() && it != entry.username }
    ).joinToString(" · ").ifBlank { "未填写用户名" }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(0.5.dp, c.border),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.99f, haptic = true, onClick = onOpen)
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BkAvatar(name = entry.title, size = 40.dp, pinned = entry.pinned)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.title.ifBlank { "未命名账号" },
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (hasTotp) {
                        Spacer(Modifier.width(6.dp))
                        BkPill(text = "2FA", style = PillStyle.BRAND, withDot = false)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(6.dp))
            QuickMiniAction(
                label = "用户",
                enabled = entry.username.isNotBlank(),
                onClick = onCopyUsername
            )
            Spacer(Modifier.width(4.dp))
            QuickMiniAction(
                label = "密码",
                enabled = entry.password.isNotEmpty(),
                onClick = onCopyPassword
            )
        }
    }
}

/** 行内紧凑动作：只承载「复制并关闭」这类一击即走的语义。 */
@Composable
private fun QuickMiniAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = BkTheme.colors
    Box(
        Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (enabled) c.accentSoft else c.surfaceMuted)
            .tactileClickable(enabled = enabled, pressedScale = 0.92f) { onClick() }
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.accent else c.textTertiary,
            maxLines = 1
        )
    }
}

/**
 * 行内接力条：通知发不出去时的降级路径。
 *
 * 刻意保留「复制用户名 / 复制密码 / 复制 2FA / 完成」四件事，让拒绝通知权限的用户
 * 依旧能一次停留内拿齐所需内容，而不是被逼回主界面。
 */
@Composable
private fun QuickInlineRelay(
    hasUsername: Boolean,
    hasPassword: Boolean,
    hasTotp: Boolean,
    onCopyUsername: () -> Unit,
    onCopyPassword: () -> Unit,
    onCopyTotp: () -> Unit,
    onDone: () -> Unit
) {
    val c = BkTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(c.accentSoft)
            .padding(10.dp)
    ) {
        Text(
            text = "通知栏不可用 · 就在这里接力复制",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.accent
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QuickInlineAction(
                label = "用户名",
                enabled = hasUsername,
                modifier = Modifier.weight(1f),
                onClick = onCopyUsername
            )
            QuickInlineAction(
                label = "密码",
                enabled = hasPassword,
                modifier = Modifier.weight(1f),
                onClick = onCopyPassword
            )
            if (hasTotp) {
                QuickInlineAction(
                    label = "2FA",
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    onClick = onCopyTotp
                )
            }
            QuickInlineAction(
                label = "完成",
                enabled = true,
                modifier = Modifier.weight(1f),
                onClick = onDone
            )
        }
    }
}

@Composable
private fun QuickInlineAction(
    label: String,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    Box(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (enabled) c.accent else c.surfaceMuted)
            .tactileClickable(enabled = enabled, pressedScale = 0.94f) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.onAccent else c.textTertiary,
            maxLines = 1
        )
    }
}

/** 2FA 行：200ms 心跳驱动的 6/8 位动态码 + 剩余秒数细进度条。 */
@Composable
private fun QuickTotpRow(entry: TotpEntry, nowMs: Long, onCopy: () -> Unit) {
    val c = BkTheme.colors
    // 任何密钥异常（非法 Base32 / 空密钥）都只降级成占位文案，绝不把整页拖崩。
    val code = remember(entry.id, entry.secret, entry.period, entry.digits, entry.algorithm, nowMs) {
        runCatching {
            TotpGenerator.generateCode(
                secret = entry.secret,
                nowMs = nowMs,
                period = entry.period.coerceAtLeast(1),
                digits = entry.digits,
                algorithm = TotpAlgorithm.from(entry.algorithm)
            )
        }.getOrNull()
    }
    val urgent = code != null && code.remainingSeconds <= 5
    val codeColor = when {
        code == null -> c.textTertiary
        urgent -> c.danger
        else -> c.accent
    }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(0.5.dp, c.border),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.99f, haptic = true, onClick = onCopy)
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BkAvatar(name = entry.issuer.ifBlank { "2FA" }, size = 40.dp, pinned = entry.pinned)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.issuer.ifBlank { "2FA" },
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = entry.account.ifBlank { "动态验证码" },
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = code?.formatted ?: "——— ———",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = c.monoFamily,
                    color = codeColor,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .width(62.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(c.border)
                ) {
                    if (code != null) {
                        Box(
                            Modifier
                                .fillMaxWidth(code.progress)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(codeColor)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (code != null) "${code.remainingSeconds}s" else "密钥异常",
                    fontSize = 10.sp,
                    color = c.textTertiary,
                    maxLines = 1
                )
            }
        }
    }
}

/** AI Key 行：平台名 + 每个 Key 一枚芯片，点芯片直接复制。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAiRow(config: AiConfigWithTags, onCopyKey: (AiKey) -> Unit) {
    val c = BkTheme.colors
    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface,
        border = BorderStroke(0.5.dp, c.border),
        shadowElevation = if (c.isDark) 0.dp else 0.5.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BkAvatar(name = config.entry.title, size = 38.dp, pinned = config.entry.pinned)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = config.entry.title.ifBlank { "未命名配置" },
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (config.keys.isEmpty()) {
                            "暂无 Key"
                        } else {
                            "${config.keys.size} 个 Key · 点选即复制"
                        },
                        fontSize = 11.5.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (config.keys.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    config.keys.forEach { key ->
                        Box(
                            Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(c.surfaceMuted)
                                .tactileClickable(pressedScale = 0.93f, haptic = true) {
                                    onCopyKey(key)
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = key.name.ifBlank { "默认" },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ============================== 纯逻辑 ============================== */

/**
 * 找出与该账号关联的**首条**活跃 2FA。
 *
 * 两段式，与详情页 `matchLinkedTotps` 同源：
 * 1. 复用 [AutofillMatcher.matchTotps]（按网址域名 / `androidapp://` 包名匹配，防跨站猜测）；
 * 2. 账号只填了标题（如「GitHub」）没填网址时，兜底用 `issuer` 与标题做忽略大小写的双向包含。
 */
private fun matchLinkedTotp(entry: AccountEntry, totps: List<TotpEntry>): TotpEntry? {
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
private fun startRelaySession(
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
