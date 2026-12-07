package com.boxkey.vault.ui.edit

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.R
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupSelector
import com.boxkey.vault.ui.components.PasswordGeneratorSheet
import com.boxkey.vault.ui.components.TagChipsEditor
import com.boxkey.vault.ui.theme.BkAdaptiveDialog
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditScreen(vault: VaultSession, accountId: Long?, nav: NavController) {
    val vm: AccountEditViewModel = viewModel(factory = AccountEditViewModel.factory(vault))
    val ui by vm.ui.collectAsState()
    val c = BkTheme.colors

    var showPw by remember { mutableStateOf(false) }
    var showGenerator by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    fun requestBack() {
        if (ui.hasUnsavedChanges && !ui.saved) showDiscardDialog = true else nav.popBackStack()
    }

    BackHandler(enabled = ui.hasUnsavedChanges && !ui.saved) { showDiscardDialog = true }

    LaunchedEffect(accountId) { vm.load(accountId) }
    LaunchedEffect(ui.saved) { if (ui.saved) nav.popBackStack() }

    if (showDiscardDialog) {
        DiscardChangesDialog(
            onDiscard = {
                showDiscardDialog = false
                nav.popBackStack()
            },
            onKeepEditing = { showDiscardDialog = false }
        )
    }

    if (showGenerator) {
        PasswordGeneratorSheet(
            onDismiss = { showGenerator = false },
            onUse = { pw ->
                vm.setPassword(pw)
                showPw = true
                showGenerator = false
            }
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.borderStrong,
        errorBorderColor = c.danger
    )

    val scaffoldBg = if (BkTheme.isMarathon) androidx.compose.ui.graphics.Color.Transparent else c.background
    Scaffold(
        containerColor = scaffoldBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scaffoldBg),
                title = {
                    Text(
                        if (accountId == null) "新建账号" else "编辑账号",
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
            // 分组（单行置顶：首屏直接可见，不挤压表单）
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

            // 核心凭据
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("核心凭据")
                BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = ui.title,
                            onValueChange = vm::setTitle,
                            label = { Text("平台名称 *") },
                            isError = ui.titleError,
                            supportingText = if (ui.titleError) ({ Text("请填写名称") }) else null,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.username,
                            onValueChange = vm::setUsername,
                            label = { Text("用户名") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.password,
                            onValueChange = vm::setPassword,
                            label = { Text("密码") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            // 密码字段禁用输入法联想 / 自动纠错 / 云词库学习，避免凭据被第三方 IME 记忆
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Next
                            ),
                            visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
                                    Text(
                                        "生成",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(c.accentSoft)
                                            .tactileClickable(pressedScale = 0.92f) { showGenerator = true }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                    IconButton(onClick = { showPw = !showPw }) {
                                        Icon(
                                            painter = painterResource(if (showPw) R.drawable.ic_eye_off else R.drawable.ic_eye),
                                            contentDescription = if (showPw) "隐藏" else "显示",
                                            tint = if (showPw) c.accent else c.textTertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 联系与网址
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("联系与站点（可选）")
                BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = ui.email,
                            onValueChange = vm::setEmail,
                            label = { Text("邮箱") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.phone,
                            onValueChange = vm::setPhone,
                            label = { Text("手机号") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.website,
                            onValueChange = vm::setWebsite,
                            label = { Text("网址") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 自定义字段
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BkSectionLabel("自定义字段（如安全问题 / 恢复码）")
                ui.fields.forEachIndexed { index, row ->
                    BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "字段 ${index + 1}",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                // 敏感遮罩开关：与删除按钮同处标题行，默认关（明文体验完全不变）
                                SensitiveMaskPill(
                                    selected = row.sensitive,
                                    onClick = { vm.updateField(index, row.copy(sensitive = !row.sensitive)) }
                                )
                                Spacer(Modifier.width(2.dp))
                                IconButton(onClick = { vm.removeField(index) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Filled.Delete, contentDescription = "删除字段", tint = c.textTertiary, modifier = Modifier.size(18.dp))
                                }
                            }
                            OutlinedTextField(
                                value = row.name,
                                onValueChange = { vm.updateField(index, row.copy(name = it)) },
                                label = { Text("字段名称") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                modifier = Modifier.fillMaxWidth()
                            )
                            // 显隐状态只属于本行：切换敏感标记时重置为默认遮挡
                            var valueRevealed by remember(index, row.sensitive) { mutableStateOf(false) }
                            OutlinedTextField(
                                value = row.value,
                                onValueChange = { vm.updateField(index, row.copy(value = it)) },
                                label = { Text("字段值") },
                                shape = RoundedCornerShape(12.dp),
                                colors = fieldColors,
                                // 敏感字段按密码语义输入：Password 键盘 + 关闭自动纠错，避免被输入法记忆
                                keyboardOptions = if (row.sensitive) {
                                    KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        autoCorrectEnabled = false
                                    )
                                } else {
                                    KeyboardOptions.Default
                                },
                                visualTransformation = if (row.sensitive && !valueRevealed) {
                                    PasswordVisualTransformation()
                                } else {
                                    VisualTransformation.None
                                },
                                trailingIcon = if (row.sensitive) {
                                    {
                                        IconButton(onClick = { valueRevealed = !valueRevealed }) {
                                            Icon(
                                                painter = painterResource(
                                                    if (valueRevealed) R.drawable.ic_eye_off else R.drawable.ic_eye
                                                ),
                                                contentDescription = if (valueRevealed) "隐藏字段值" else "显示字段值",
                                                tint = if (valueRevealed) c.accent else c.textTertiary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                if (ui.fieldError) {
                    Text("自定义字段名称和值需成对填写", color = c.danger, fontSize = 12.5.sp)
                }
                BkSecondaryButton(text = "添加自定义字段", leadingIcon = Icons.Filled.Add, onClick = vm::addField)
            }

            // 备注与标签
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("备注与标签")
                BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        OutlinedTextField(
                            value = ui.notes,
                            onValueChange = vm::setNotes,
                            label = { Text("备注（可选）") },
                            minLines = 3,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        TagChipsEditor(ui.allTags, ui.tags, vm::toggleTag, vm::addTag)
                    }
                }
            }

            BkPrimaryButton(text = "保存账号", onClick = vm::save)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * 自定义字段的「敏感遮罩」切换胶囊：与标题行同高、同色系，克制地点一下即翻转。
 * 选中态用品牌色软底 + 实心小圆点，未选中态保持中性灰，不抢字段本身的注意力。
 */
@Composable
private fun SensitiveMaskPill(
    selected: Boolean,
    onClick: () -> Unit
) {
    val c = BkTheme.colors
    val bg by animateColorAsState(
        targetValue = if (selected) c.accentSoft else c.surfaceMuted,
        animationSpec = tween(160),
        label = "sensitiveMaskBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) c.accent else c.textTertiary,
        animationSpec = tween(160),
        label = "sensitiveMaskFg"
    )
    val stroke by animateColorAsState(
        targetValue = if (selected) c.accent.copy(alpha = 0.5f) else c.borderStrong.copy(alpha = 0.55f),
        animationSpec = tween(160),
        label = "sensitiveMaskStroke"
    )
    Row(
        Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(0.75.dp, stroke, RoundedCornerShape(999.dp))
            .tactileClickable(pressedScale = 0.93f, haptic = true, onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(fg)
        )
        Text(
            text = "敏感遮罩",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1
        )
    }
}

/** 4 个编辑页共用的「未保存离开」确认弹窗：克制的危险操作 + 明确的继续编辑。 */
@Composable
internal fun DiscardChangesDialog(
    onDiscard: () -> Unit,
    onKeepEditing: () -> Unit
) {
    val c = BkTheme.colors
    BkAdaptiveDialog(
        onDismissRequest = onKeepEditing,
        title = "放弃未保存的更改？",
        code = "EDIT // UNSAVED",
        danger = true,
        confirmText = "放弃",
        onConfirm = onDiscard,
        dismissText = "继续编辑",
        onDismissClick = onKeepEditing
    ) {
        Text(
            "当前编辑的内容尚未保存，离开后将丢失。",
            color = c.textSecondary,
            fontSize = 13.5.sp,
            lineHeight = 20.sp
        )
    }
}
