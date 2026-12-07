package com.boxkey.vault.ui.totp

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.ui.components.BkDangerBlock
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkPinButton
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkQrGlyph
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupSelector
import com.boxkey.vault.ui.edit.DiscardChangesDialog
import com.boxkey.vault.ui.theme.BkAdaptiveDialog
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TotpEditScreen(
    vault: VaultSession,
    totpId: Long?,
    nav: NavController
) {
    val vm: TotpEditViewModel = viewModel(factory = TotpEditViewModel.factory(vault))
    val ui by vm.ui.collectAsState()
    val c = BkTheme.colors
    val context = LocalContext.current
    val app = context.applicationContext as BoxKeyApp
    val scope = rememberCoroutineScope()

    var uriInput by remember { mutableStateOf("") }
    var pasteBarOpen by remember { mutableStateOf(false) }
    var advancedOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showQrExport by remember { mutableStateOf(false) }

    fun requestBack() {
        if (ui.hasUnsavedChanges && !ui.saved) showDiscardDialog = true else nav.popBackStack()
    }

    BackHandler(enabled = ui.hasUnsavedChanges && !ui.saved) { showDiscardDialog = true }

    /**
     * 消费扫码页经 [com.boxkey.vault.di.AppContainer] 进程内通道留下的一次性明文。
     *
     * - 只从内存取（`getAndSet(null)`），绝不读 `SavedStateHandle` / 路由参数，Bundle 里没有 secret；
     * - 先等 `load()` 落库完成再套用：编辑态从扫码页返回时，若解析结果早于数据库回填，
     *   就会被 `load()` 覆盖成旧值（新建态 `loaded` 立刻为 true，不会阻塞）。
     */
    fun consumePendingScan() {
        scope.launch {
            vm.ui.first { it.loaded }
            app.container.consumeScannedTotpUri()?.let { vm.parseAndApplyUri(it) }
        }
    }

    LaunchedEffect(totpId) {
        vm.load(totpId)
        consumePendingScan()
    }
    // 从扫码页 popBackStack 回来时本页只触发 ON_RESUME，不会再重跑 LaunchedEffect(totpId)，
    // 因此这里必须再取一次；通道本身只交付一次，两处都调用也不会重复套用。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { consumePendingScan() }
    LaunchedEffect(ui.saved) { if (ui.saved) nav.popBackStack() }
    LaunchedEffect(ui.deleted) { if (ui.deleted) nav.popBackStack() }

    fun importFromClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            .orEmpty()
        uriInput = text
        vm.parseAndApplyUri(text)
    }

    if (confirmDelete) {
        BkAdaptiveDialog(
            onDismissRequest = { confirmDelete = false },
            title = "移入回收站？",
            code = "2FA // TRASH",
            danger = true,
            confirmText = "移入回收站",
            onConfirm = { confirmDelete = false; vm.delete() },
            dismissText = "取消"
        ) {
            Text(
                "「${ui.issuer.ifBlank { "该条目" }}」将移入回收站保留 30 天，期间可随时恢复；平台上的两步验证不受影响。",
                color = c.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp
            )
        }
    }

    if (showDiscardDialog) {
        DiscardChangesDialog(
            onDiscard = {
                showDiscardDialog = false
                nav.popBackStack()
            },
            onKeepEditing = { showDiscardDialog = false }
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.borderStrong,
        errorBorderColor = c.danger
    )
    val secretError = ui.secretError
    val secretValid = TotpGenerator.isValidSecret(ui.secret)
    val isCreate = totpId == null

    // 顶栏「导出二维码」：编辑态直接把当前参数编码成 otpauth:// 供另一台设备扫码迁移
    if (showQrExport && secretValid) {
        TotpQrDialog(
            issuer = ui.issuer,
            account = ui.account,
            secret = ui.secret,
            algorithm = ui.algorithm,
            digits = ui.digits,
            period = ui.period,
            onDismiss = { showQrExport = false }
        )
    }

    val scaffoldBg = if (BkTheme.isMarathon) androidx.compose.ui.graphics.Color.Transparent else c.background
    Scaffold(
        containerColor = scaffoldBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scaffoldBg),
                title = {
                    Text(
                        if (isCreate) "添加 2FA" else "编辑 2FA",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { requestBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = c.textPrimary)
                    }
                },
                actions = {
                    // 导出二维码：仅编辑态且密钥合法时可点，紧挨置顶星标左侧，克制无文字
                    if (!isCreate && secretValid) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .semantics { contentDescription = "导出二维码" }
                                .tactileClickable(pressedScale = 0.88f, haptic = true) { showQrExport = true },
                            contentAlignment = Alignment.Center
                        ) {
                            BkQrGlyph(tint = c.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (!isCreate) {
                        BkPinButton(pinned = ui.pinned, onClick = vm::togglePin)
                    }
                    if (BkTheme.isMarathon) {
                        Box(Modifier.padding(end = 12.dp)) {
                            MarathonKeycap(
                                label = "保存",
                                highlighted = true,
                                onClick = { vm.save() }
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.accent,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .tactileClickable(pressedScale = 0.94f, haptic = true) { vm.save() }
                        ) {
                            Text(
                                "保存",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.onAccent,
                                modifier = Modifier.padding(horizontal = 15.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            )
        }
    ) { inner ->
        Column(
            Modifier
                .padding(inner)
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 新建态：顶部紧凑双快捷入口（扫码 + 剪贴板），可按需展开链接粘贴框
            if (isCreate) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1.1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.accent)
                                .tactileClickable(pressedScale = 0.96f, haptic = true) {
                                    nav.navigate("totp/scan?fromHome=false")
                                }
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BkQrGlyph(tint = c.onAccent, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = if (secretValid) "重新扫码" else "扫描二维码",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.onAccent,
                                maxLines = 1
                            )
                        }
                        Row(
                            Modifier
                                .weight(0.9f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.surface)
                                .border(0.75.dp, c.borderStrong, RoundedCornerShape(12.dp))
                                .tactileClickable(pressedScale = 0.96f, haptic = true) { importFromClipboard() }
                                .padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "剪贴板导入",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary,
                                maxLines = 1
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = ui.uriFeedback != null,
                        enter = fadeIn(tween(160)) + expandVertically(BkMotion.smooth()),
                        exit = fadeOut(tween(120)) + shrinkVertically(BkMotion.smooth())
                    ) {
                        val fb = ui.uriFeedback.orEmpty()
                        val ok = fb.startsWith("已")
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (ok) c.okSoft else c.dangerSoft)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(fb, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (ok) c.ok else c.danger)
                        }
                    }
                }
            }

            // 实时验证码预览：密钥有效立即置顶可见，保存前核对零滚动
            AnimatedVisibility(
                visible = secretValid,
                enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(180)),
                exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
            ) {
                LiveCodePreview(
                    secret = ui.secret,
                    digits = ui.digits,
                    period = ui.period,
                    algorithm = ui.algorithm
                )
            }

            // 单行分组选择器：紧贴顶部，绝不把表单挤到屏外
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("分组")
                BkGroupCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                    GroupSelector(
                        groups = ui.allGroups,
                        selectedGroupId = ui.groupId,
                        onSelect = vm::setGroupId,
                        onCreateGroup = vm::createGroup
                    )
                }
            }

            // 账户与密钥核心表单
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel(
                    text = "账户信息",
                    trailing = {
                        Text(
                            text = if (pasteBarOpen) "收起链接解析" else "粘贴 otpauth://",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .tactileClickable(pressedScale = 0.94f) { pasteBarOpen = !pasteBarOpen }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                )
                BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AnimatedVisibility(
                            visible = pasteBarOpen,
                            enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(150)),
                            exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(110))
                        ) {
                            OutlinedTextField(
                                value = uriInput,
                                onValueChange = { uriInput = it },
                                label = { Text("粘贴 otpauth:// 链接或纯密钥") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = fieldColors,
                                // 密钥类输入：使用 Password 键盘语义并关闭自动纠错，
                                // 避免 Base32 密钥或 otpauth URI 被输入法历史记录或候选词缓存。
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Next
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = { vm.parseAndApplyUri(uriInput) },
                                    onDone = { vm.parseAndApplyUri(uriInput) }
                                ),
                                trailingIcon = {
                                    Text(
                                        "解析",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.accent,
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(c.accentSoft)
                                            .tactileClickable(pressedScale = 0.92f) { vm.parseAndApplyUri(uriInput) }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        OutlinedTextField(
                            value = ui.issuer,
                            onValueChange = vm::setIssuer,
                            label = { Text("服务商名称 *") },
                            placeholder = { Text("如 GitHub / Cloudflare / Google") },
                            isError = ui.issuerError,
                            supportingText = if (ui.issuerError) {
                                { Text("请填写服务商名称") }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.account,
                            onValueChange = vm::setAccount,
                            label = { Text("账号 / 邮箱（可选）") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.secret,
                            onValueChange = vm::setSecret,
                            label = { Text("Base32 密钥 *") },
                            placeholder = { Text("JBSWY3DPEHPK3PXP") },
                            isError = secretError != null,
                            supportingText = secretError?.let { err -> { Text(err) } },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = c.monoFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textPrimary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            // Base32 密钥必须阻止输入法记录：Password 键盘语义配合 autoCorrectEnabled = false
                            // 关闭联想 / 自动纠错 / 候选学习，让密钥不进输入法词库与历史。
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 高级参数（默认收起）
            BkGroupCard {
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .tactileClickable(pressedScale = 0.99f) { advancedOpen = !advancedOpen }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("高级参数", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                            Text(
                                "${ui.algorithm.label} · ${ui.digits} 位 · ${ui.period} 秒",
                                fontSize = 12.sp,
                                color = c.textTertiary
                            )
                        }
                        val arrow by animateFloatAsState(
                            targetValue = if (advancedOpen) 180f else 0f,
                            animationSpec = BkMotion.smooth(),
                            label = "advancedArrow"
                        )
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (advancedOpen) "收起" else "展开",
                            tint = c.textTertiary,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = arrow }
                        )
                    }
                    AnimatedVisibility(
                        visible = advancedOpen,
                        enter = expandVertically(BkMotion.smooth()) + fadeIn(tween(160)),
                        exit = shrinkVertically(BkMotion.smooth()) + fadeOut(tween(120))
                    ) {
                        Column(
                            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ParamPicker(
                                label = "验证码位数",
                                options = listOf("6 位", "8 位"),
                                selectedIndex = if (ui.digits == 8) 1 else 0,
                                onSelect = { vm.setDigits(if (it == 1) 8 else 6) }
                            )
                            ParamPicker(
                                label = "刷新周期",
                                options = listOf("30 秒", "60 秒"),
                                selectedIndex = if (ui.period == 60) 1 else 0,
                                onSelect = { vm.setPeriod(if (it == 1) 60 else 30) }
                            )
                            ParamPicker(
                                label = "哈希算法",
                                options = listOf("SHA-1", "SHA-256", "SHA-512"),
                                selectedIndex = when (ui.algorithm) {
                                    TotpAlgorithm.SHA1 -> 0
                                    TotpAlgorithm.SHA256 -> 1
                                    TotpAlgorithm.SHA512 -> 2
                                },
                                onSelect = { vm.setAlgorithm(TotpAlgorithm.entries[it]) }
                            )
                        }
                    }
                }
            }

            // 备用恢复码（v10）：高级参数之下、备注之上，属于「用了才需要」的能力
            RecoveryCodesSection(
                codes = ui.recoveryCodes,
                feedback = ui.recoveryFeedback,
                onToggleUsed = vm::toggleRecoveryCodeUsed,
                onRemove = vm::removeRecoveryCode,
                onClear = vm::clearRecoveryCodes,
                onImport = vm::importRecoveryCodes
            )

            // 备注
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("备注")
                BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                    OutlinedTextField(
                        value = ui.notes,
                        onValueChange = vm::setNotes,
                        placeholder = { Text("备用恢复说明、绑定时间等（可选）", fontSize = 14.sp, color = c.textTertiary) },
                        minLines = 2,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            BkPrimaryButton(text = "保存 2FA", onClick = vm::save)

            if (!isCreate) {
                BkDangerBlock(
                    title = "移入回收站",
                    desc = "移入回收站后本机将暂停生成这组验证码，30 天内可在首页顶栏或设置中的「回收站」恢复；平台侧绑定不受影响。",
                    buttonText = "移入回收站",
                    onButton = { confirmDelete = true }
                )
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}
