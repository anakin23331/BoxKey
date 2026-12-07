package com.boxkey.vault.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import com.boxkey.vault.R
import com.boxkey.vault.data.TrashItem
import com.boxkey.vault.data.TrashItemType
import com.boxkey.vault.data.TrashPolicy
import com.boxkey.vault.data.TrashRepository
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkAdaptiveDialog
import com.boxkey.vault.ui.theme.BkAdaptiveSnackbarHost
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.DotMatrixTone
import com.boxkey.vault.ui.theme.DotMatrixVariant
import com.boxkey.vault.ui.theme.MarathonHatchBar
import com.boxkey.vault.ui.theme.MarathonKeycap
import com.boxkey.vault.ui.theme.MarathonScrambleText
import com.boxkey.vault.ui.theme.MarathonTopCrtEmblem
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 一次性操作反馈。
 *
 * ViewModel 里不持有 Context，也不缓存已本地化的字符串：只记录「发生了什么」，
 * 由 UI 在渲染时用当前界面语言解析成文案，避免语言切换后残留旧语言的 Snackbar。
 */
sealed interface TrashFeedback {
    data class Restored(val title: String) : TrashFeedback
    data class RestoredAll(val count: Int) : TrashFeedback
    data class Deleted(val title: String) : TrashFeedback
    data object Emptied : TrashFeedback
}

/** 回收站：四类软删除条目的统一恢复 / 彻底删除入口。 */
class TrashViewModel(private val trash: TrashRepository) : ViewModel() {

    val items: StateFlow<List<TrashItem>> = trash.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _feedback = MutableStateFlow<TrashFeedback?>(null)
    val feedback: StateFlow<TrashFeedback?> = _feedback.asStateFlow()

    fun clearFeedback() {
        _feedback.value = null
    }

    fun restore(item: TrashItem) {
        viewModelScope.launch {
            trash.restore(item.type, item.id)
            _feedback.value = TrashFeedback.Restored(item.title)
        }
    }

    fun restoreAll() {
        val count = items.value.size
        if (count == 0) return
        viewModelScope.launch {
            trash.restoreAll()
            _feedback.value = TrashFeedback.RestoredAll(count)
        }
    }

    fun hardDelete(item: TrashItem) {
        viewModelScope.launch {
            trash.hardDelete(item.type, item.id)
            _feedback.value = TrashFeedback.Deleted(item.title)
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            trash.emptyTrash()
            _feedback.value = TrashFeedback.Emptied
        }
    }

    companion object {
        fun factory(vault: VaultSession) = viewModelFactory {
            initializer { TrashViewModel(vault.trash) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(vault: VaultSession, nav: NavController) {
    val vm: TrashViewModel = viewModel(factory = TrashViewModel.factory(vault))
    val trashItems by vm.items.collectAsState()
    val feedback by vm.feedback.collectAsState()
    val c = BkTheme.colors

    val snackbar = remember { SnackbarHostState() }
    var pendingHardDelete by remember { mutableStateOf<TrashItem?>(null) }
    var showEmptyConfirm by remember { mutableStateOf(false) }

    // 保留天数随停留时间缓慢走字，避免跨过午夜后仍显示旧天数。
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMs = System.currentTimeMillis()
        }
    }

    // 文案在组合期解析（stringResource 不可在 LaunchedEffect 的挂起块里调用），
    // 语言切换后下一条反馈自动使用新语言。
    val feedbackMessage: String? = when (val pending = feedback) {
        null -> null
        is TrashFeedback.Restored -> stringResource(R.string.trash_feedback_restored, pending.title)
        is TrashFeedback.RestoredAll -> stringResource(R.string.trash_feedback_restored_all, pending.count)
        is TrashFeedback.Deleted -> stringResource(R.string.trash_feedback_deleted, pending.title)
        TrashFeedback.Emptied -> stringResource(R.string.trash_feedback_emptied)
    }

    LaunchedEffect(feedback, feedbackMessage) {
        val message = feedbackMessage ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        vm.clearFeedback()
    }

    val isMarathon = BkTheme.isMarathon
    val scaffoldBg = if (isMarathon) androidx.compose.ui.graphics.Color.Transparent else c.background
    Scaffold(
        containerColor = scaffoldBg,
        snackbarHost = { BkAdaptiveSnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scaffoldBg),
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                            tint = c.textPrimary
                        )
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isMarathon) {
                            MarathonTopCrtEmblem(
                                variant = DotMatrixVariant.COLUMN,
                                tone = DotMatrixTone.PRIMARY,
                                size = 28.dp
                            )
                            MarathonScrambleText(
                                text = stringResource(R.string.trash_title),
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = c.textPrimary
                            )
                        } else {
                            Text(
                                stringResource(R.string.trash_title),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                color = c.textPrimary
                            )
                        }
                        if (trashItems.isNotEmpty()) {
                            if (isMarathon) {
                                MarathonKeycap(label = "%02d".format(trashItems.size))
                            } else {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(c.surfaceMuted)
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    AnimatedContent(
                                        targetState = trashItems.size,
                                        transitionSpec = {
                                            fadeIn(BkMotion.snappy()) togetherWith fadeOut(BkMotion.snappy())
                                        },
                                        label = "trashCount"
                                    ) { count ->
                                        Text(
                                            "$count",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = c.monoFamily,
                                            color = c.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                actions = {
                    if (trashItems.isNotEmpty()) {
                        if (isMarathon) {
                            MarathonKeycap(
                                label = stringResource(R.string.trash_restore_all),
                                highlighted = true,
                                accentColor = c.accent,
                                onClick = { vm.restoreAll() }
                            )
                            Spacer(Modifier.width(6.dp))
                            Box(Modifier.padding(end = 12.dp)) {
                                MarathonKeycap(
                                    label = stringResource(R.string.trash_clear),
                                    highlighted = true,
                                    accentColor = c.danger,
                                    onClick = { showEmptyConfirm = true }
                                )
                            }
                        } else {
                            Text(
                                stringResource(R.string.trash_restore_all),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tactileClickable(pressedScale = 0.92f, haptic = true) { vm.restoreAll() }
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                            )
                            Text(
                                stringResource(R.string.trash_clear),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tactileClickable(pressedScale = 0.92f, haptic = true) {
                                        showEmptyConfirm = true
                                    }
                                    .padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
                            )
                        }
                    }
                }
            )
        }
    ) { inner ->
        Box(
            Modifier
                .padding(inner)
                .fillMaxSize()
        ) {
            if (trashItems.isEmpty()) {
                BkEmpty(
                    icon = Icons.Filled.Delete,
                    title = stringResource(R.string.trash_empty_title),
                    desc = stringResource(R.string.trash_empty_desc, TrashPolicy.RETENTION_DAYS)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        if (isMarathon) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(c.surface)
                                    .border(1.dp, c.warn.copy(alpha = 0.55f))
                            ) {
                                MarathonHatchBar(color = c.warn, height = 3.dp)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = null,
                                        tint = c.warn,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        stringResource(R.string.trash_retention_notice, TrashPolicy.RETENTION_DAYS),
                                        fontSize = 12.sp,
                                        fontFamily = c.monoFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = c.warn
                                    )
                                }
                            }
                        } else {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(c.warnSoft)
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = c.warn,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    stringResource(R.string.trash_retention_notice, TrashPolicy.RETENTION_DAYS),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.warn
                                )
                            }
                        }
                    }

                    items(trashItems, key = { "${it.type.name}_${it.id}" }) { item ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(),
                            shape = RoundedCornerShape(16.dp),
                            color = c.surface,
                            border = BorderStroke(0.5.dp, c.border),
                            shadowElevation = if (c.isDark) 0.dp else 1.dp
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BkAvatar(name = item.title, size = 42.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            item.title,
                                            fontSize = 15.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = c.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        BkPill(
                                            stringResource(item.type.labelRes()),
                                            style = when (item.type) {
                                                TrashItemType.ACCOUNT -> PillStyle.BRAND
                                                TrashItemType.AI -> PillStyle.OK
                                                TrashItemType.PROMPT -> PillStyle.WARN
                                                TrashItemType.TOTP -> PillStyle.MUT
                                            },
                                            withDot = false
                                        )
                                    }
                                    if (item.subtitle.isNotBlank()) {
                                        Text(
                                            item.subtitle,
                                            fontSize = 12.5.sp,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    val days = TrashPolicy.remainingDays(item.deletedAt, nowMs)
                                    Text(
                                        if (days <= 0) {
                                            stringResource(R.string.trash_expiring_soon)
                                        } else {
                                            stringResource(R.string.trash_remaining_days, days)
                                        },
                                        fontSize = 11.5.sp,
                                        color = if (days <= 5) c.danger else c.textTertiary
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                if (isMarathon) {
                                    MarathonKeycap(
                                        label = stringResource(R.string.trash_restore),
                                        highlighted = true,
                                        onClick = { vm.restore(item) }
                                    )
                                } else {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(c.accentSoft)
                                            .tactileClickable(pressedScale = 0.92f, haptic = true) {
                                                vm.restore(item)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            stringResource(R.string.trash_restore),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = c.accent
                                        )
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                                val delShape = RoundedCornerShape(if (isMarathon) 0.dp else 10.dp)
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(delShape)
                                        .background(c.dangerSoft)
                                        .then(if (isMarathon) Modifier.border(1.dp, c.danger.copy(alpha = 0.6f)) else Modifier)
                                        .tactileClickable(pressedScale = 0.9f, haptic = true) {
                                            pendingHardDelete = item
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.trash_hard_delete),
                                        tint = c.danger,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingHardDelete?.let { target ->
        BkAdaptiveDialog(
            onDismissRequest = { pendingHardDelete = null },
            title = stringResource(R.string.trash_delete_title),
            code = "TRASH // PURGE",
            danger = true,
            confirmText = stringResource(R.string.trash_hard_delete),
            onConfirm = {
                vm.hardDelete(target)
                pendingHardDelete = null
            },
            dismissText = stringResource(R.string.common_cancel)
        ) {
            Text(
                stringResource(R.string.trash_delete_message, target.title),
                color = c.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp
            )
        }
    }

    if (showEmptyConfirm) {
        BkAdaptiveDialog(
            onDismissRequest = { showEmptyConfirm = false },
            title = stringResource(R.string.trash_clear_title),
            code = "TRASH // PURGE_ALL",
            danger = true,
            confirmText = stringResource(R.string.trash_clear_confirm),
            onConfirm = {
                vm.emptyTrash()
                showEmptyConfirm = false
            },
            dismissText = stringResource(R.string.common_cancel)
        ) {
            Text(
                stringResource(R.string.trash_clear_message, trashItems.size),
                color = c.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp
            )
        }
    }
}

/** 回收站条目类型的资源映射：枚举保持纯 JVM，不持有任何本地化文案。 */
private fun TrashItemType.labelRes(): Int = when (this) {
    TrashItemType.ACCOUNT -> R.string.trash_type_account
    TrashItemType.AI -> R.string.trash_type_ai
    TrashItemType.PROMPT -> R.string.trash_type_prompt
    TrashItemType.TOTP -> R.string.trash_type_totp
}
