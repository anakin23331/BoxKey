package com.boxkey.vault.ui.prompt

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.findMainActivity
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.GroupSelector
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.components.TagChipsEditor
import com.boxkey.vault.ui.edit.DiscardChangesDialog
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 提示词编辑（ADR-007）：顶栏常驻保存、平滑三型表单切换与画廊式图片管理。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptEditScreen(
    vault: VaultSession,
    promptId: Long?,
    typeArg: String?,
    nav: NavController
) {
    val vm: PromptEditViewModel = viewModel(factory = PromptEditViewModel.factory(vault))
    val ui by vm.ui.collectAsState()
    val c = BkTheme.colors
    val context = LocalContext.current
    val activity = remember(context) { context.findMainActivity() }

    var showDiscardDialog by remember { mutableStateOf(false) }

    fun requestBack() {
        if (ui.hasUnsavedChanges && !ui.saved) showDiscardDialog = true else nav.popBackStack()
    }

    BackHandler(enabled = ui.hasUnsavedChanges && !ui.saved) { showDiscardDialog = true }

    LaunchedEffect(promptId) { vm.load(promptId, typeArg?.let { PromptType.from(it) }) }
    LaunchedEffect(ui.saved) { if (ui.saved) nav.popBackStack() }

    // 统一走 MainActivity 的 16 位安全通道选图（含多级 ROM 降级与重锁豁免），
    // 彻底避开 fragment:1.2.5 与 activity-compose:1.10 的 requestCode 16 位冲突。
    val launchPicker: () -> Unit = {
        val remaining = (PromptEditViewModel.MAX_IMAGES - ui.images.size).coerceAtLeast(0)
        when {
            ui.imageLoading -> Unit
            remaining <= 0 -> Unit
            activity == null -> {
                Toast.makeText(context, "无法打开系统相册", Toast.LENGTH_SHORT).show()
            }
            else -> {
                activity.launchPickImages(maxItems = remaining) { uris ->
                    if (uris.isNotEmpty()) vm.onImagesPicked(uris)
                }
            }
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
                        if (promptId == null) "新建提示词" else "编辑提示词",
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

            // 类型与名称
            BkGroupCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("类型", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.textSecondary, modifier = Modifier.weight(1f))
                        if (ui.typeLocked) {
                            BkPill("创建后不可改", PillStyle.MUT, withDot = false)
                        }
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surfaceMuted)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        PromptType.entries.forEach { t ->
                            val selected = ui.type == t
                            val label = when (t) {
                                PromptType.IMAGEGEN -> "生图"
                                PromptType.CUSTOM -> "自定义"
                                PromptType.REGULAR -> "常规"
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) c.surface else Color.Transparent)
                                    .tactileClickable(enabled = !ui.typeLocked, pressedScale = 0.96f, haptic = true) {
                                        vm.setType(t)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) c.textPrimary else c.textSecondary
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = ui.title,
                        onValueChange = vm::setTitle,
                        label = { Text("名称 *") },
                        isError = ui.titleError,
                        supportingText = if (ui.titleError) ({ Text("请填写名称") }) else null,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            AnimatedContent(
                targetState = ui.type,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "promptTypeForm"
            ) { type ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (type) {
                        PromptType.REGULAR -> RegularForm(ui, vm, fieldColors)
                        PromptType.IMAGEGEN -> ImageGenForm(ui, vm, launchPicker, fieldColors)
                        PromptType.CUSTOM -> CustomForm(ui, vm, launchPicker, fieldColors)
                    }
                }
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
                            minLines = 2,
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        TagChipsEditor(ui.allTags, ui.tags, vm::toggleTag, vm::addTag)
                    }
                }
            }

            BkPrimaryButton(text = "保存提示词", onClick = vm::save)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RegularForm(
    ui: PromptEditViewModel.Ui,
    vm: PromptEditViewModel,
    fieldColors: androidx.compose.material3.TextFieldColors
) {
    val c = BkTheme.colors
    BkSectionLabel("提示词条目（${ui.items.count { it.content.isNotBlank() }}）")
    ui.items.forEachIndexed { index, row ->
        BkGroupCard(contentPadding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "条目 ${index + 1}",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { vm.removeItem(index) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "删除提示词", tint = c.textTertiary, modifier = Modifier.size(18.dp))
                    }
                }
                OutlinedTextField(
                    value = row.name,
                    onValueChange = { vm.updateItem(index, row.copy(name = it)) },
                    label = { Text("名称（如 代码审查 / 翻译）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = row.content,
                    onValueChange = { vm.updateItem(index, row.copy(content = it)) },
                    label = { Text("提示词内容") },
                    minLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
    if (ui.itemsError) {
        Text("名称与内容需成对填写", color = c.danger, fontSize = 12.5.sp)
    }
    BkSecondaryButton(text = "添加提示词条目", leadingIcon = Icons.Filled.Add, onClick = { vm.addItem() })
}

@Composable
private fun ImageGenForm(
    ui: PromptEditViewModel.Ui,
    vm: PromptEditViewModel,
    onPickImages: () -> Unit,
    fieldColors: androidx.compose.material3.TextFieldColors
) {
    BkSectionLabel("生图咒语")
    BkGroupCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = ui.positive,
                onValueChange = vm::setPositive,
                label = { Text("正面提示词 *") },
                isError = ui.positiveError,
                supportingText = {
                    Text(if (ui.positiveError) "请填写正面提示词" else "想要出现的主体、光影与风格")
                },
                minLines = 4,
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = ui.negative,
                onValueChange = vm::setNegative,
                label = { Text("负面提示词（可选）") },
                supportingText = { Text("需要排除的元素或瑕疵") },
                minLines = 3,
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    ImageSection(ui, vm, onPickImages)
}

@Composable
private fun CustomForm(
    ui: PromptEditViewModel.Ui,
    vm: PromptEditViewModel,
    onPickImages: () -> Unit,
    fieldColors: androidx.compose.material3.TextFieldColors
) {
    val c = BkTheme.colors
    BkSectionLabel("自定义字段（如系统提示词 / 风格 / 参数）")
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
                OutlinedTextField(
                    value = row.value,
                    onValueChange = { vm.updateField(index, row.copy(value = it)) },
                    label = { Text("内容") },
                    minLines = 2,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
    if (ui.fieldsError) {
        Text("字段名称与内容需成对填写", color = c.danger, fontSize = 12.5.sp)
    }
    BkSecondaryButton(text = "添加字段", leadingIcon = Icons.Filled.Add, onClick = { vm.addField() })
    ImageSection(ui, vm, onPickImages)
}

/** 图片示例管理：空态触控卡片 + 双列缩略图画廊 + 处理中状态与清晰失败提示。 */
@Composable
private fun ImageSection(
    ui: PromptEditViewModel.Ui,
    vm: PromptEditViewModel,
    onPickImages: () -> Unit
) {
    val c = BkTheme.colors
    val remaining = (PromptEditViewModel.MAX_IMAGES - ui.images.size).coerceAtLeast(0)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BkSectionLabel("图片示例（${ui.images.size}/${PromptEditViewModel.MAX_IMAGES}）")
        if (ui.images.isEmpty()) {
            // 空态：整张舒展触控上传卡片，比孤立按钮更直观好点
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(16.dp))
                    .tactileClickable(enabled = !ui.imageLoading, pressedScale = 0.985f, haptic = true, onClick = onPickImages)
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    if (ui.imageLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = c.accent
                        )
                    } else {
                        GalleryImageGlyph(tint = c.accent, modifier = Modifier.size(22.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (ui.imageLoading) "正在导入参考图…" else "从相册选择参考图",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "最多 ${PromptEditViewModel.MAX_IMAGES} 张 · 自动压缩并加密存入本地金库",
                        fontSize = 12.sp,
                        color = c.textSecondary
                    )
                }
            }
        } else {
            val rows = ui.images.withIndex().toList().chunked(2)
            rows.forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (idx, bytes) ->
                        // 解码放到 IO 线程，避免大图在主线程同步 decode 造成掉帧
                        val bmp by produceState<ImageBitmap?>(initialValue = null, key1 = bytes) {
                            value = withContext(Dispatchers.IO) {
                                android.graphics.BitmapFactory
                                    .decodeByteArray(bytes, 0, bytes.size)
                                    ?.asImageBitmap()
                            }
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .height(130.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(c.surfaceMuted)
                                .border(0.75.dp, c.border, RoundedCornerShape(14.dp))
                        ) {
                            bmp?.let { image ->
                                Image(
                                    bitmap = image,
                                    contentDescription = "示例 ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(7.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0x99000000))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = c.monoFamily,
                                    color = Color.White
                                )
                            }
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xB3000000))
                                    .tactileClickable(pressedScale = 0.88f, haptic = true) { vm.removeImage(idx) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "删除图片", tint = Color.White, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (remaining > 0) {
                BkSecondaryButton(
                    text = if (ui.imageLoading) "正在导入参考图…" else "继续添加参考图（还可添加 $remaining 张）",
                    leadingIcon = Icons.Filled.Add,
                    enabled = !ui.imageLoading,
                    onClick = onPickImages
                )
            }
        }
        AnimatedVisibility(
            visible = ui.imageError != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120))
        ) {
            ui.imageError?.let { err ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.dangerSoft)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(err, color = c.danger, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (ui.imageLimit && remaining == 0) {
            Text(
                "已达到 ${PromptEditViewModel.MAX_IMAGES} 张上限，可删除已有图片后重新选择",
                color = c.textTertiary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

/** 极简画廊图标（纯 Canvas，零额外图标库依赖）。 */
@Composable
private fun GalleryImageGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val sw = 1.7.dp.toPx()
        val inset = sw / 2f
        val w = size.width - sw
        val h = size.height - sw
        drawRoundRect(
            color = tint,
            topLeft = Offset(inset, inset),
            size = Size(w, h),
            cornerRadius = CornerRadius(3.5.dp.toPx()),
            style = Stroke(width = sw)
        )
        drawCircle(
            color = tint,
            radius = size.minDimension * 0.09f,
            center = Offset(size.width * 0.34f, size.height * 0.35f)
        )
        val mountain = Path().apply {
            moveTo(size.width * 0.16f, size.height * 0.78f)
            lineTo(size.width * 0.42f, size.height * 0.50f)
            lineTo(size.width * 0.60f, size.height * 0.67f)
            lineTo(size.width * 0.73f, size.height * 0.54f)
            lineTo(size.width * 0.85f, size.height * 0.78f)
        }
        drawPath(
            path = mountain,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
