package com.boxkey.vault.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import com.boxkey.vault.data.TrashItem
import com.boxkey.vault.data.TrashItemType
import com.boxkey.vault.data.TrashPolicy
import com.boxkey.vault.data.TrashRepository
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 回收站：四类软删除条目的统一恢复 / 彻底删除入口。 */
class TrashViewModel(private val trash: TrashRepository) : ViewModel() {

    val items: StateFlow<List<TrashItem>> = trash.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    fun clearFeedback() {
        _feedback.value = null
    }

    fun restore(item: TrashItem) {
        viewModelScope.launch {
            trash.restore(item.type, item.id)
            _feedback.value = "已恢复「${item.title}」"
        }
    }

    fun restoreAll() {
        val count = items.value.size
        if (count == 0) return
        viewModelScope.launch {
            trash.restoreAll()
            _feedback.value = "已恢复全部 $count 项"
        }
    }

    fun hardDelete(item: TrashItem) {
        viewModelScope.launch {
            trash.hardDelete(item.type, item.id)
            _feedback.value = "已彻底删除「${item.title}」"
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            trash.emptyTrash()
            _feedback.value = "已清空回收站"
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

    LaunchedEffect(feedback) {
        feedback?.let {
            snackbar.showSnackbar(it)
            vm.clearFeedback()
        }
    }

    Scaffold(
        containerColor = c.background,
        snackbarHost = { SnackbarHost(snackbar) },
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "回收站",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                            color = c.textPrimary
                        )
                        if (trashItems.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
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
                },
                actions = {
                    if (trashItems.isNotEmpty()) {
                        Text(
                            "全部恢复",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .tactileClickable(pressedScale = 0.92f, haptic = true) { vm.restoreAll() }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                        Text(
                            "清空",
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
                    title = "回收站为空",
                    desc = "删除的账号、AI 配置、提示词与 2FA 会在此保留 ${TrashPolicy.RETENTION_DAYS} 天，期间随时可一键恢复。"
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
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
                                "已删除的条目保留 ${TrashPolicy.RETENTION_DAYS} 天，到期将自动彻底清除。",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.warn
                            )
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
                                            item.type.label,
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
                                        if (days <= 0) "即将自动清除" else "剩余 $days 天自动清除",
                                        fontSize = 11.5.sp,
                                        color = if (days <= 5) c.danger else c.textTertiary
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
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
                                        "恢复",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.accent
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(c.dangerSoft)
                                        .tactileClickable(pressedScale = 0.9f, haptic = true) {
                                            pendingHardDelete = item
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "彻底删除",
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
        AlertDialog(
            onDismissRequest = { pendingHardDelete = null },
            containerColor = c.surface,
            title = {
                Text("彻底删除？", fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            },
            text = {
                Text(
                    "「${target.title}」将从本机永久移除，无法恢复。",
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton({
                    vm.hardDelete(target)
                    pendingHardDelete = null
                }) {
                    Text("彻底删除", color = c.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton({ pendingHardDelete = null }) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }

    if (showEmptyConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyConfirm = false },
            containerColor = c.surface,
            title = {
                Text("清空回收站？", fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            },
            text = {
                Text(
                    "将永久清除回收站内的全部 ${trashItems.size} 项数据，此操作无法撤销。",
                    color = c.textSecondary
                )
            },
            confirmButton = {
                TextButton({
                    vm.emptyTrash()
                    showEmptyConfirm = false
                }) {
                    Text("全部彻底删除", color = c.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton({ showEmptyConfirm = false }) {
                    Text("取消", color = c.textSecondary)
                }
            }
        )
    }
}
