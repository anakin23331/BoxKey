package com.boxkey.vault.ui.lan

import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.findMainActivity
import com.boxkey.vault.qr.QrEncoder
import com.boxkey.vault.qr.QrMatrix
import com.boxkey.vault.ui.components.BkCopyButton
import com.boxkey.vault.ui.components.BkDangerBlock
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkQrGlyph
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 局域网「工作台」。
 *
 * 安全与体验约定：
 * - 只在本机私网绑定端口，电脑浏览器输入 6 位配对码后走应用层 ChaCha20 + HMAC-SHA256 密文；
 * - 运行期间保持屏幕常亮，避免熄屏/断网打断配对与传输；
 * - **离开本页立即停服并擦除会话密钥**，绝不让局域网端口在用户遗忘时后台常开。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanTransferScreen(vault: VaultSession, nav: NavController) {
    val context = LocalContext.current
    val app = context.applicationContext as BoxKeyApp
    val server = app.container.lanTransferServer
    val state by server.state.collectAsState()
    val c = BkTheme.colors
    val activity = context.findMainActivity()

    // 传密期间保持屏幕常亮：熄屏会切断浏览器端长连接，配对码也来不及输入。
    DisposableEffect(state.running) {
        val window = activity?.window
        if (state.running) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            // 停服、离开页面或配置变更时都要撤销，绝不让常亮标志泄漏到其他页面。
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // 离开本页（返回键 / 导航 / 页面销毁）立即停服并清零会话密钥。
    DisposableEffect(Unit) {
        onDispose { server.stop() }
    }

    // 未运行态的推送开关：先本地记住用户选择，点「开启」时一并传给 start。
    var allowPush by remember { mutableStateOf(true) }
    var remainingMs by remember { mutableLongStateOf(0L) }
    val logTimeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.CHINA) }

    // 每秒刷新剩余有效期；续期或重新生成配对码会改变 expiresAt，从而自动重启本效应。
    LaunchedEffect(state.running, state.expiresAtElapsedMs) {
        if (!state.running) {
            remainingMs = 0L
            return@LaunchedEffect
        }
        while (true) {
            val left = (state.expiresAtElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            remainingMs = left
            if (left <= 0L) break
            delay(1_000L)
        }
    }

    // 二维码编码涉及矩阵搜索，放到 Default 线程，主线程零阻塞。
    val qrMatrix by produceState<QrMatrix?>(initialValue = null, key1 = state.qrUrl) {
        value = if (state.qrUrl.isEmpty()) {
            null
        } else {
            withContext(Dispatchers.Default) { QrEncoder.encode(state.qrUrl) }
        }
    }

    Scaffold(
        containerColor = c.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.background),
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = c.textPrimary
                        )
                    }
                },
                title = {
                    Text(
                        "局域网工作台",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp,
                        color = c.textPrimary
                    )
                },
                actions = {
                    BkPill(
                        text = if (state.running) "加密运行中" else "未开启",
                        style = if (state.running) PillStyle.OK else PillStyle.MUT
                    )
                    Spacer(Modifier.width(12.dp))
                }
            )
        }
    ) { inner ->
        Column(
            Modifier
                .padding(inner)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (state.running) {
                /* ---------- 访问地址与二维码 ---------- */
                BkGroupCard {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "电脑访问地址",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textTertiary,
                                modifier = Modifier.weight(1f)
                            )
                            BkPill("端到端加密", PillStyle.OK)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = state.url,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = c.monoFamily,
                                color = c.accent,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            BkCopyButton(
                                onCopy = {
                                    copyToClipboard(
                                        context,
                                        "局域网工作台地址",
                                        state.url,
                                        sensitive = false
                                    )
                                },
                                contentDescription = "复制访问地址"
                            )
                        }
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White)
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                val matrix = qrMatrix
                                if (matrix == null) {
                                    Box(
                                        Modifier.size(200.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            Modifier.size(26.dp),
                                            strokeWidth = 2.dp,
                                            color = c.accent
                                        )
                                    }
                                } else {
                                    Canvas(Modifier.size(200.dp)) {
                                        val count = matrix.size
                                        if (count <= 0) return@Canvas
                                        val cell = size.width / count
                                        for (y in 0 until count) {
                                            val top = y * cell
                                            for (x in 0 until count) {
                                                if (matrix.get(x, y)) {
                                                    drawRect(
                                                        color = Color.Black,
                                                        topLeft = Offset(x * cell, top),
                                                        // 宽高各加 0.5px，盖住相邻模块之间的抗锯齿白缝
                                                        size = Size(cell + 0.5f, cell + 0.5f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            "电脑端若支持扫码可直接带入配对码，或手动在浏览器输入上方地址",
                            fontSize = 11.5.sp,
                            color = c.textSecondary,
                            textAlign = TextAlign.Center,
                            lineHeight = 17.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                /* ---------- 6 位配对码与有效期 ---------- */
                BkGroupCard {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "6 位配对码",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textTertiary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "剩余 ${formatCountdown(remainingMs)}",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = c.monoFamily,
                                color = if (remainingMs <= 60_000L) c.warn else c.textSecondary
                            )
                        }
                        Text(
                            text = formatPin(state.pin),
                            fontSize = 38.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = c.monoFamily,
                            letterSpacing = 6.sp,
                            color = c.textPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (state.lockedByBruteForce) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.dangerSoft)
                                    .border(
                                        0.75.dp,
                                        c.danger.copy(alpha = 0.35f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .padding(12.dp)
                            ) {
                                Text(
                                    "配对码错误已达 5 次，已自动锁定，请点击刷新配对码解锁",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.danger,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BkSecondaryButton(
                                text = "刷新配对码",
                                onClick = { server.regeneratePin() },
                                leadingIcon = Icons.Filled.Refresh,
                                modifier = Modifier.weight(1f)
                            )
                            BkSecondaryButton(
                                text = "+5 分钟",
                                onClick = { server.extendMinutes(5) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            "配对码只在本机屏幕显示；刷新后已配对的电脑会立即失效",
                            fontSize = 11.5.sp,
                            color = c.textTertiary,
                            lineHeight = 16.5.sp
                        )
                    }
                }

                /* ---------- 安全与连接状态 ---------- */
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BkSectionLabel("安全与连接")
                    BkGroupCard {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "允许电脑推送新条目到手机",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textPrimary
                                )
                                Spacer(Modifier.height(2.5.dp))
                                Text(
                                    "关闭后电脑端只能查看与复制，不能写入新条目",
                                    fontSize = 12.sp,
                                    color = c.textSecondary,
                                    lineHeight = 16.5.sp
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = state.allowPush,
                                onCheckedChange = { server.setAllowPush(it) }
                            )
                        }
                        BkGroupDivider(startIndent = 16.dp)
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (state.connectedClientIp != null) c.ok else c.textTertiary
                                    )
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = state.connectedClientIp?.let { "已连接：$it" }
                                    ?: "等待电脑浏览器连接…",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (state.connectedClientIp != null) {
                                    c.textPrimary
                                } else {
                                    c.textSecondary
                                }
                            )
                        }
                    }
                }

                /* ---------- 实时操作审计 ---------- */
                if (state.logs.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BkSectionLabel("实时操作审计")
                        BkGroupCard {
                            val recent = state.logs.takeLast(10)
                            recent.forEachIndexed { index, log ->
                                if (index > 0) BkGroupDivider(startIndent = 16.dp)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = logTimeFormat.format(Date(log.timeMs)),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = c.monoFamily,
                                        color = c.textTertiary
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = log.message,
                                            fontSize = 12.5.sp,
                                            color = c.textPrimary,
                                            lineHeight = 17.sp
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = log.clientIp,
                                            fontSize = 11.sp,
                                            color = c.textTertiary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                /* ---------- 立即停止 ---------- */
                BkDangerBlock(
                    title = "停止后将立即销毁密钥",
                    desc = "关闭局域网端口、断开已配对的电脑并清零内存中的会话密钥，需重新开启才能继续传密。",
                    buttonText = "立即停止服务并销毁密钥",
                    onButton = { server.stop() }
                )
            } else {
                /* ---------- 未运行：介绍 ---------- */
                BkGroupCard {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(c.accentSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                BkQrGlyph(tint = c.accent, modifier = Modifier.size(21.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    "手机 ↔ 电脑，同一 Wi-Fi 直连",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textPrimary
                                )
                                Text(
                                    "不经过任何公网服务器",
                                    fontSize = 11.5.sp,
                                    color = c.textTertiary
                                )
                            }
                        }
                        Text(
                            "手机与电脑连接同一 Wi-Fi，电脑浏览器打开地址并输入配对码，全程应用层 " +
                                "ChaCha20 + HMAC-SHA256 端到端加密，不经任何公网云端。",
                            fontSize = 13.sp,
                            color = c.textSecondary,
                            lineHeight = 20.sp
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(c.okSoft)
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                "抓包只能看到密文；配对码错误 5 次即自动锁定",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.ok
                            )
                        }
                    }
                }

                /* ---------- 未运行：推送权限 ---------- */
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BkSectionLabel("推送权限")
                    BkGroupCard {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "允许电脑推送新条目到手机",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textPrimary
                                )
                                Spacer(Modifier.height(2.5.dp))
                                Text(
                                    "电脑浏览器可直接把账号、AI 配置与提示词写入手机密盒",
                                    fontSize = 12.sp,
                                    color = c.textSecondary,
                                    lineHeight = 16.5.sp
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = allowPush,
                                onCheckedChange = { allowPush = it }
                            )
                        }
                    }
                }

                BkPrimaryButton(
                    text = "开启局域网工作台",
                    onClick = { server.start(vault, allowPush) }
                )

                state.error?.let { error ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.dangerSoft)
                            .border(
                                0.75.dp,
                                c.danger.copy(alpha = 0.35f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = error,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.danger,
                            lineHeight = 18.sp
                        )
                    }
                }

                Text(
                    "离开本页将立即停服并销毁会话密钥",
                    fontSize = 11.5.sp,
                    color = c.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 6 位配对码分两段展示（如 `482 913`），便于对照浏览器输入。 */
private fun formatPin(pin: String): String =
    if (pin.length == 6) "${pin.substring(0, 3)} ${pin.substring(3)}" else pin

/** 剩余毫秒 → `mm:ss`（到期后固定显示 `00:00`）。 */
private fun formatCountdown(remainingMs: Long): String {
    val totalSeconds = (remainingMs / 1000L).coerceAtLeast(0L)
    return String.format(Locale.CHINA, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L)
}
