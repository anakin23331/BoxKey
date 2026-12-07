package com.boxkey.vault.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.di.AppContainer
import com.boxkey.vault.ui.detail.AccountDetailScreen
import com.boxkey.vault.ui.detail.AiConfigDetailScreen
import com.boxkey.vault.ui.edit.AccountEditScreen
import com.boxkey.vault.ui.edit.AiConfigEditScreen
import com.boxkey.vault.ui.home.HomeScreen
import com.boxkey.vault.ui.lan.LanTransferScreen
import com.boxkey.vault.ui.lock.LockScreen
import com.boxkey.vault.ui.lock.LockViewModel
import com.boxkey.vault.ui.lock.SetupScreen
import com.boxkey.vault.ui.prompt.PromptDetailScreen
import com.boxkey.vault.ui.prompt.PromptEditScreen
import com.boxkey.vault.ui.settings.PasswordAuditScreen
import com.boxkey.vault.ui.settings.SettingsScreen
import com.boxkey.vault.ui.settings.TrashScreen
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.DotMatrixTone
import com.boxkey.vault.ui.theme.DotMatrixVariant
import com.boxkey.vault.ui.theme.MarathonCrtViewport
import com.boxkey.vault.ui.theme.MarathonDotMatrix
import com.boxkey.vault.ui.theme.MarathonSnapEasing
import com.boxkey.vault.ui.totp.QrScanScreen
import com.boxkey.vault.ui.totp.TotpEditScreen
import com.boxkey.vault.vault.VaultSession
import com.boxkey.vault.vault.VaultState

/** 根据金库状态平滑过渡：首次设置 / 锁屏 / 主导航。 */
@Composable
fun BoxKeyRoot(activity: FragmentActivity) {
    val app = LocalContext.current.applicationContext as BoxKeyApp
    val manager = app.container.vaultManager
    val state by manager.state.collectAsState()
    val lockVm: LockViewModel = viewModel()

    AnimatedContent(
        targetState = state,
        transitionSpec = {
            (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.97f, animationSpec = tween(260, easing = FastOutSlowInEasing)))
                .togetherWith(fadeOut(tween(180)))
        },
        contentKey = { it::class },
        label = "vaultRootState"
    ) { s ->
        when (s) {
            VaultState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (BkTheme.isMarathon) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MarathonCrtViewport(
                            modifier = Modifier.size(104.dp),
                            borderColor = BkTheme.colors.borderStrong
                        ) {
                            MarathonDotMatrix(
                                variant = DotMatrixVariant.MEMORY,
                                size = 84.dp,
                                tone = DotMatrixTone.PRIMARY,
                                speed = 1.15f
                            )
                        }
                        Text(
                            text = "LOADING MEMORY // AES-256",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = BkTheme.colors.monoFamily,
                            letterSpacing = 1.sp,
                            color = BkTheme.colors.accent
                        )
                    }
                } else {
                    CircularProgressIndicator(color = BkTheme.colors.accent)
                }
            }

            VaultState.NeedsSetup -> SetupScreen(lockVm)

            is VaultState.Locked -> LockScreen(lockVm, s, activity)

            is VaultState.Unlocked -> {
                val pendingWrap by lockVm.pendingWrap.collectAsState()
                if (pendingWrap) {
                    LaunchedEffect(Unit) {
                        lockVm.startKeystoreWrap(activity) { lockVm.pendingWrap.value = false }
                    }
                }
                MainNavHost(vault = s.vault)
            }
        }
    }
}

@Composable
private fun MainNavHost(vault: VaultSession) {
    val nav = rememberNavController()
    val app = LocalContext.current.applicationContext as BoxKeyApp
    val pendingShortcut by app.container.pendingShortcut.collectAsState()
    val pendingExternalImport by app.container.pendingExternalImport.collectAsState()
    val isMarathon = BkTheme.isMarathon
    val enterTween = if (isMarathon) {
        tween<androidx.compose.ui.unit.IntOffset>(190, easing = MarathonSnapEasing)
    } else {
        tween<androidx.compose.ui.unit.IntOffset>(260, easing = FastOutSlowInEasing)
    }
    val fadeTween = if (isMarathon) {
        tween<Float>(150, easing = MarathonSnapEasing)
    } else {
        tween<Float>(220, easing = FastOutSlowInEasing)
    }

    // 外部文件管理器打开 .boxkey / .csv：仅在解锁后的 MainNavHost 内自动跳转设置页承接导入
    LaunchedEffect(pendingExternalImport) {
        if (pendingExternalImport != null) {
            nav.navigate("settings") {
                popUpTo("home") { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    // 桌面长按快捷方式：只在 Unlocked（MainNavHost 内部）消费，绝不绕过锁屏。
    LaunchedEffect(pendingShortcut) {
        when (pendingShortcut) {
            AppContainer.SHORTCUT_SCAN_TOTP -> {
                app.container.pendingShortcut.value = null
                nav.navigate("totp/scan?fromHome=true") {
                    popUpTo("home") { inclusive = false }
                    launchSingleTop = true
                }
            }
            AppContainer.SHORTCUT_NEW_ACCOUNT -> {
                app.container.pendingShortcut.value = null
                nav.navigate("account/edit") {
                    popUpTo("home") { inclusive = false }
                    launchSingleTop = true
                }
            }
            AppContainer.SHORTCUT_PW_GENERATOR -> {
                // 密码生成器弹窗挂在 HomeScreen 上：若当前停在子页，先回到首页，由 HomeScreen 消费并弹出面板
                nav.popBackStack("home", inclusive = false)
            }
        }
    }

    NavHost(
        navController = nav,
        startDestination = "home",
        enterTransition = {
            slideInHorizontally(enterTween) { it / 5 } + fadeIn(fadeTween)
        },
        exitTransition = {
            slideOutHorizontally(enterTween) { -it / 10 } + fadeOut(tween(180))
        },
        popEnterTransition = {
            slideInHorizontally(enterTween) { -it / 10 } + fadeIn(fadeTween)
        },
        popExitTransition = {
            slideOutHorizontally(enterTween) { it / 5 } + fadeOut(tween(180))
        }
    ) {
        composable("home") {
            HomeScreen(vault, nav)
        }
        composable(
            "account/edit?accountId={accountId}",
            arguments = listOf(navArgument("accountId") { type = NavType.LongType; defaultValue = -1L })
        ) { entry ->
            AccountEditScreen(
                vault = vault,
                accountId = entry.arguments?.getLong("accountId")?.takeIf { it > 0 },
                nav = nav
            )
        }
        composable(
            "account/detail/{accountId}",
            arguments = listOf(navArgument("accountId") { type = NavType.LongType })
        ) { entry ->
            AccountDetailScreen(vault, entry.arguments!!.getLong("accountId"), nav)
        }
        composable(
            "ai/edit?aiConfigId={aiConfigId}",
            arguments = listOf(navArgument("aiConfigId") { type = NavType.LongType; defaultValue = -1L })
        ) { entry ->
            AiConfigEditScreen(
                vault = vault,
                aiConfigId = entry.arguments?.getLong("aiConfigId")?.takeIf { it > 0 },
                nav = nav
            )
        }
        composable(
            "ai/detail/{aiConfigId}",
            arguments = listOf(navArgument("aiConfigId") { type = NavType.LongType })
        ) { entry ->
            AiConfigDetailScreen(vault, entry.arguments!!.getLong("aiConfigId"), nav)
        }
        composable(
            "prompt/edit?type={type}&promptId={promptId}",
            arguments = listOf(
                navArgument("type") { type = NavType.StringType; nullable = true },
                navArgument("promptId") { type = NavType.LongType; defaultValue = -1L }
            )
        ) { entry ->
            PromptEditScreen(
                vault = vault,
                promptId = entry.arguments?.getLong("promptId")?.takeIf { it > 0 },
                typeArg = entry.arguments?.getString("type"),
                nav = nav
            )
        }
        composable(
            "prompt/detail/{promptId}",
            arguments = listOf(navArgument("promptId") { type = NavType.LongType })
        ) { entry ->
            PromptDetailScreen(vault, entry.arguments!!.getLong("promptId"), nav)
        }
        composable("settings") {
            SettingsScreen(nav)
        }
        composable("lan/transfer") {
            LanTransferScreen(vault, nav)
        }
        composable("trash") {
            TrashScreen(vault, nav)
        }
        composable("security/audit") {
            PasswordAuditScreen(vault, nav)
        }
        // 编辑页只接受 totpId：扫码得到的明文 otpauth:// 绝不进路由参数/arguments/Bundle，
        // 而是走 AppContainer 的进程内一次性通道（见 totp/scan 的 onScanned）。
        composable(
            "totp/edit?totpId={totpId}",
            arguments = listOf(
                navArgument("totpId") { type = NavType.LongType; defaultValue = -1L }
            )
        ) { entry ->
            TotpEditScreen(
                vault = vault,
                totpId = entry.arguments?.getLong("totpId")?.takeIf { it > 0 },
                nav = nav
            )
        }
        composable(
            "totp/scan?fromHome={fromHome}",
            arguments = listOf(
                navArgument("fromHome") { type = NavType.BoolType; defaultValue = false }
            )
        ) { entry ->
            val fromHome = entry.arguments?.getBoolean("fromHome") == true
            QrScanScreen(
                onScanned = { uri ->
                    // 明文只经内存交接一次；导航参数里不带任何 secret 片段。
                    app.container.putScannedTotpUri(uri)
                    if (fromHome) {
                        nav.navigate("totp/edit") {
                            popUpTo("home") { inclusive = false }
                        }
                    } else {
                        nav.popBackStack()
                    }
                },
                onManualInput = if (fromHome) {
                    {
                        nav.navigate("totp/edit") {
                            popUpTo("home") { inclusive = false }
                        }
                    }
                } else null,
                onBack = { nav.popBackStack() }
            )
        }
    }
}
