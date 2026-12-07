package com.boxkey.vault.ui.edit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupSelector
import com.boxkey.vault.ui.components.TagChipsEditor
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.delay

/** AI 配置编辑（v3）：顶栏常驻保存、Key 卡片分组与一键拉取 /models。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiConfigEditScreen(vault: VaultSession, aiConfigId: Long?, nav: NavController) {
    val vm: AiConfigEditViewModel = viewModel(factory = AiConfigEditViewModel.factory(vault))
    val ui by vm.ui.collectAsState()
    val c = BkTheme.colors

    var showDiscardDialog by remember { mutableStateOf(false) }

    fun requestBack() {
        if (ui.hasUnsavedChanges && !ui.saved) showDiscardDialog = true else nav.popBackStack()
    }

    BackHandler(enabled = ui.hasUnsavedChanges && !ui.saved) { showDiscardDialog = true }

    LaunchedEffect(aiConfigId) { vm.load(aiConfigId) }
    LaunchedEffect(ui.saved) { if (ui.saved) nav.popBackStack() }
    LaunchedEffect(ui.fetchMessage) {
        if (ui.fetchMessage != null) {
            delay(4000)
            vm.clearFetchMessage()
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

    val scaffoldBg = if (BkTheme.isMarathon) androidx.compose.ui.graphics.Color.Transparent else c.background
    Scaffold(
        containerColor = scaffoldBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scaffoldBg),
                title = {
                    Text(
                        if (aiConfigId == null) "新建 AI 配置" else "编辑 AI 配置",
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

            // 基础配置
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BkSectionLabel("平台信息")
                BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = ui.title,
                            onValueChange = vm::setTitle,
                            label = { Text("平台名称 *") },
                            isError = ui.titleError,
                            supportingText = if (ui.titleError) ({ Text("请填写平台名称") }) else null,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ui.baseUrl,
                            onValueChange = vm::setBaseUrl,
                            label = { Text("BaseURL *") },
                            isError = ui.baseUrlError,
                            supportingText = {
                                Text(
                                    if (ui.baseUrlError) "必填：连通性测试与拉取模型都依赖它"
                                    else "如 https://api.openai.com，保存时自动去除末尾斜杠"
                                )
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = c.monoFamily),
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // API Keys 卡片组
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BkSectionLabel("API Keys（每个 Key 独立捆绑模型）")

                AnimatedVisibility(
                    visible = ui.fetchMessage != null,
                    enter = expandVertically(BkMotion.snappy()) + fadeIn(tween(150)),
                    exit = shrinkVertically(BkMotion.snappy()) + fadeOut(tween(120))
                ) {
                    ui.fetchMessage?.let { msg ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(c.accentSoft)
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(msg, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = c.accent)
                        }
                    }
                }

                ui.keys.forEachIndexed { index, key ->
                    BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "API Key ${index + 1}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { vm.removeKey(index) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Filled.Delete, contentDescription = "删除 Key", tint = c.textTertiary, modifier = Modifier.size(18.dp))
                                }
                            }
                            OutlinedTextField(
                                value = key.name,
                                onValueChange = { vm.updateKey(index, key.copy(name = it)) },
                                label = { Text("用途备注（如 主力 / 写代码）") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = key.apiKey,
                                onValueChange = { vm.updateKey(index, key.copy(apiKey = it)) },
                                label = { Text("API Key") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = c.monoFamily),
                                shape = RoundedCornerShape(12.dp),
                                colors = fieldColors,
                                // 保持明文可编辑，同时显式声明密码类键盘语义，让输入法关闭联想 / 纠错 / 词库学习
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            BkGroupDivider(startIndent = 0.dp)

                            Text(
                                "捆绑模型（${key.models.count { it.isNotBlank() }}）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textSecondary
                            )
                            key.models.forEachIndexed { mi, m ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = m,
                                        onValueChange = { vm.updateKeyModel(index, mi, it) },
                                        placeholder = { Text("例如 gpt-4o / claude-3.7-sonnet", fontSize = 13.sp, color = c.textTertiary) },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = c.monoFamily),
                                        shape = RoundedCornerShape(11.dp),
                                        colors = fieldColors,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    IconButton(onClick = { vm.removeKeyModel(index, mi) }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Filled.Delete, contentDescription = "删除模型", tint = c.textTertiary, modifier = Modifier.size(17.dp))
                                    }
                                }
                            }

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BkSecondaryButton(
                                    text = "添加模型",
                                    leadingIcon = Icons.Filled.Add,
                                    height = 40.dp,
                                    modifier = Modifier.weight(1f),
                                    onClick = { vm.addKeyModel(index) }
                                )
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(c.accentSoft)
                                        .tactileClickable(enabled = ui.fetchingKeyIndex == -1, pressedScale = 0.97f, haptic = true) {
                                            vm.fetchModelsForKey(index)
                                        }
                                        .padding(horizontal = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (ui.fetchingKeyIndex == index) {
                                        CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = c.accent)
                                    } else {
                                        Icon(Icons.Filled.Search, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(5.dp))
                                    Text("从 /models 拉取", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.accent)
                                }
                            }
                        }
                    }
                }

                if (ui.keysError) {
                    Text(
                        "每个 Key 需填写 Key 值（用途与 Key 不能只填一半）",
                        color = c.danger,
                        fontSize = 12.5.sp
                    )
                }

                BkSecondaryButton(text = "添加 API Key", leadingIcon = Icons.Filled.Add, onClick = { vm.addKey() })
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

            BkPrimaryButton(text = "保存配置", onClick = vm::save)
            Spacer(Modifier.height(24.dp))
        }
    }
}
