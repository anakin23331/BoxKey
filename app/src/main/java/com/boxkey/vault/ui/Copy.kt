package com.boxkey.vault.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import com.boxkey.vault.BoxKeyApp

/**
 * 手动复制到系统剪贴板（ADR-006 基线：不强制自动清除，由用户设置决定）。
 *
 * 两条安全线必须同时成立，缺一不可：
 * 1. **不让系统预览泄露**：`sensitive = true` 时在 Android 13+ 标记
 *    [ClipDescription.EXTRA_IS_SENSITIVE]，剪贴板悬浮预览只显示「敏感内容」而不显示明文；
 * 2. **不让明文长期滞留**：若用户在设置页开启了「剪贴板自动清空」
 *    （[com.boxkey.vault.data.SettingsStore.clipboardClearSec] > 0），敏感内容复制后立刻
 *    调度一次「比对后清空」——到点只在系统剪贴板仍是本次写入的那一条时才清除，
 *    用户中途复制了别的内容绝不会被误清。实现在
 *    [com.boxkey.vault.di.AppContainer.scheduleClipboardClear]：
 *    明文只在入口处折成 SHA-256 摘要，定时协程里不持有明文，Android 10+ 后台
 *    读不到剪贴板时也会尽力清空并在回到前台后复核。
 *
 * 视觉确认由页面内复制按钮的态变微交互与触觉反馈承载，不再弹出原生 Toast 遮挡界面。
 */
fun copyToClipboard(context: Context, label: String, value: String, sensitive: Boolean = true) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, value)
    if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)

    // 非敏感内容（如说明文字）不调度清空：用户可能正要粘贴到别处，误清反而是打扰。
    if (!sensitive || value.isEmpty()) return
    val appContext = context.applicationContext
    if (appContext !is BoxKeyApp) return
    val clearSec = appContext.container.settings.clipboardClearSec.value
    if (clearSec > 0) {
        appContext.container.scheduleClipboardClear(value, clearSec)
    }
}
